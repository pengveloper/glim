package com.glim.hud

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 휴대폰이 알림을 보내 주는 자리.
 *
 * 안경이 서버가 되고 휴대폰이 보냅니다. 거꾸로 두면 안경의 주소가 바뀔 때마다 휴대폰
 * 설정을 고쳐야 하는데, 어차피 짝짓기 QR 을 렌즈에 띄워 휴대폰 카메라로 읽게 할 것이라
 * 이쪽이 자연스럽습니다. 안경 조작(Glim Pad)과 같은 방식이라 쓰는 사람도 한 번만 배웁니다.
 *
 * 길은 셋뿐입니다.
 *
 *   POST /n     알림 꾸러미를 받습니다. 답으로 **밀린 시킬 일**(답장·버리기)을 함께 내보냅니다
 *   GET  /pull  시킬 일만 가져갑니다. 알림이 뜸할 때 답장이 늦지 않게 하는 길입니다
 *   GET  /      붙었는지 보는 한 줄
 *
 * 모든 길에 짝짓기 열쇠가 있어야 합니다. 같은 Wi-Fi 안의 다른 기기가 내 알림을 보거나
 * 내 이름으로 답장을 보내면 안 됩니다.
 */
class Link(val key: String) {

    companion object {
        const val PORT = 8724
        /** 밀어 둘 수 있는 시킬 일의 수. 휴대폰이 꺼져 있을 때 끝없이 쌓이지 않게 합니다. */
        const val QUEUE_MAX = 32
    }

    interface Watcher {
        fun came(notes: List<Note.Item>)
        /** 휴대폰이 붙었는지 바뀔 때. */
        fun linked(on: Boolean)
    }

    private var sock: ServerSocket? = null
    private var alive = false
    private var watcher: Watcher? = null
    private val todo = LinkedBlockingQueue<Note.Do>()

    @Volatile var phoneSeen = 0L
        private set

    val port: Int get() = sock?.localPort ?: PORT

    /** 휴대폰이 찾아올 수 있는 주소. 고르는 규칙은 [Net] 에 떼어 두었습니다. */
    fun ip(): String? = try {
        val all = ArrayList<Net.Addr>()
        for (ni in java.net.NetworkInterface.getNetworkInterfaces()) {
            val up = try { ni.isUp } catch (e: Exception) { false }
            val lo = try { ni.isLoopback } catch (e: Exception) { false }
            for (a in ni.inetAddresses) {
                a.hostAddress?.let { all.add(Net.Addr(ni.name, it.substringBefore('%'), up, lo)) }
            }
        }
        Net.pick(all)
    } catch (e: Exception) { null }

    /** 휴대폰 쪽에서 열 주소. 렌즈에 QR 로 띄웁니다. */
    fun url(): String? = ip()?.let { "http://$it:$port/?k=$key" }

    fun start(w: Watcher): Boolean {
        watcher = w
        return try {
            val s = ServerSocket(PORT)
            s.reuseAddress = true
            sock = s
            alive = true
            thread(name = "glim-hud-link") { loop(s) }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        alive = false
        try { sock?.close() } catch (e: Exception) {}
        sock = null
        watcher = null
    }

    /** 휴대폰에 시킬 일을 밀어 둡니다. 다음에 붙을 때 가져갑니다. */
    fun push(d: Note.Do) {
        while (todo.size >= QUEUE_MAX) todo.poll()
        todo.add(d)
    }

    private fun loop(s: ServerSocket) {
        while (alive) {
            val c = try { s.accept() } catch (e: Exception) { if (alive) continue else return }
            thread(name = "glim-hud-conn") { serve(c) }
        }
    }

    private fun serve(c: Socket) {
        try {
            c.soTimeout = 20000
            val reader = BufferedReader(InputStreamReader(c.getInputStream(), Charsets.UTF_8))
            val head = ArrayList<String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                head.add(line)
                if (head.size > 60) break
            }
            val req = Http.parse(head) ?: return
            if (!Pairing.matches(key, req.key())) {
                send(c, Http.text(401, "열쇠가 맞지 않습니다")); return
            }

            phoneSeen = System.currentTimeMillis()
            watcher?.let { w -> post { w.linked(true) } }

            when {
                req.method == "POST" && req.path == "/n" -> {
                    val notes = Note.read(body(reader, req.contentLength))
                    if (notes.isNotEmpty()) watcher?.let { w -> post { w.came(notes) } }
                    send(c, Http.text(200, drain()))
                }
                // 휴대폰이 "시킬 일이 생기면 알려 달라" 며 기다리는 길. 일이 생기는 순간 답이 갑니다.
                // 몇 초마다 묻는 것보다 빠르고, 오가는 것도 적습니다.
                req.path == "/pull" -> {
                    val wait = req.query["wait"]?.toIntOrNull()?.coerceIn(0, 30) ?: 0
                    val first = if (wait > 0 && todo.isEmpty()) try { todo.poll(wait.toLong(), TimeUnit.SECONDS) } catch (e: InterruptedException) { null } else null
                    send(c, Http.text(200, drain(first)))
                }
                // 시킨 일이 어떻게 됐는지.
                req.method == "POST" && req.path == "/done" -> {
                    Hub.done(req.query["id"].orEmpty(), req.query["ok"] == "1", body(reader, req.contentLength).trim())
                    send(c, Http.text(200, ""))
                }
                // 휴대폰의 자리. 안경에 GPS 가 없어서 빌려 씁니다.
                req.method == "POST" && req.path == "/loc" -> {
                    Note.readLoc(body(reader, req.contentLength), System.currentTimeMillis())?.let { Hub.spot = it }
                    send(c, Http.text(200, signals()))
                }
                // 명령은 건드리지 않고, 자리가 필요한지만 묻는 길.
                req.path == "/want" -> send(c, Http.text(200, signals()))
                req.path == "/" -> send(c, Http.text(200, "glim-hud ok"))
                else -> send(c, Http.text(404, "없는 길입니다"))
            }
        } catch (e: Exception) {
            // 끊긴 연결은 그냥 닫습니다.
        } finally {
            try { c.close() } catch (e: Exception) {}
        }
    }

    /** 밀린 시킬 일을 모두 꺼내 한 글로. */
    private fun body(reader: BufferedReader, length: Int): String {
        val n = length.coerceIn(0, Http.BODY_MAX)
        val buf = CharArray(n)
        var read = 0
        while (read < n) {
            val got = reader.read(buf, read, n - read)
            if (got < 0) break
            read += got
        }
        return String(buf, 0, read)
    }

    /** 누군가 자리를 묻고 있으면 휴대폰에 알립니다. 묻는 동안에만 휴대폰이 GPS 를 켭니다. */
    private fun signals(): String = if (Hub.wanted) Note.WANT_LOC + "\n" else ""

    private fun drain(first: Note.Do? = null): String {
        val out = StringBuilder(signals())
        if (first != null) out.append(Note.writeDo(first)).append('\n')
        while (true) {
            val d = todo.poll() ?: break
            out.append(Note.writeDo(d)).append('\n')
        }
        return out.toString()
    }

    private fun send(c: Socket, bytes: ByteArray) {
        try { c.getOutputStream().apply { write(bytes); flush() } } catch (e: Exception) {}
    }

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private fun post(run: () -> Unit) = ui.post { run() }
}
