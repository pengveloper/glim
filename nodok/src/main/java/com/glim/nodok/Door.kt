package com.glim.nodok

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 물음을 받는 문. 물은 쪽의 연결을 답이 날 때까지 잡고 있습니다. */
class Door(private val key: String, private val onAsk: (Pending) -> Unit, private val onGone: (Pending) -> Unit) {

    class Pending(val text: String, val from: String) {
        private val latch = CountDownLatch(1)
        @Volatile var answer: Boolean? = null
            private set
        fun answer(yes: Boolean) { answer = yes; latch.countDown() }
        internal fun await(secs: Int): Boolean? { latch.await(secs.toLong(), TimeUnit.SECONDS); return answer }
    }

    @Volatile private var alive = false
    private var sock: ServerSocket? = null

    fun start(): Boolean = try {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(Ask.PORT), 8)
        sock = s; alive = true
        thread(name = "glim-nodok", isDaemon = true) {
            while (alive) {
                val c = try { s.accept() } catch (e: Exception) { if (alive) continue else break }
                thread(name = "glim-nodok-ask", isDaemon = true) { serve(c) }
            }
        }
        true
    } catch (e: Exception) { false }

    fun stop() { alive = false; try { sock?.close() } catch (e: Exception) {}; sock = null }

    private fun serve(c: Socket) {
        try {
            c.soTimeout = 10_000
            val input = BufferedInputStream(c.getInputStream())
            val lines = ArrayList<String>()
            while (lines.size < 40) { val l = line(input) ?: break; if (l.isEmpty()) break; lines.add(l) }
            val req = Ask.head(lines)
            val out = c.getOutputStream()
            if (req == null) { out.write(Ask.response(400, "bad request")); return }
            if (req.path == "/" || req.path == "/favicon.ico") { out.write(Ask.response(200, "glim nodok")); return }
            if (req.path != "/ask") { out.write(Ask.response(404, "not found")); return }
            if (!Ask.matches(key, req.query["k"])) { out.write(Ask.response(403, "wrong key")); return }
            val buf = ByteArray(req.length); var n = 0
            while (n < buf.size) { val k = input.read(buf, n, buf.size - n); if (k < 0) break; n += k }
            val text = Ask.question(req, String(buf, 0, n, Charsets.UTF_8))
            if (text == null) { out.write(Ask.response(400, "empty question")); return }
            val p = Pending(text, c.inetAddress?.hostAddress.orEmpty())
            onAsk(p)
            val answer = p.await(Ask.wait(req))
            onGone(p)
            out.write(Ask.response(if (answer == null) 408 else 200, Ask.word(answer)))
            out.flush()
        } catch (e: Exception) {
        } finally {
            try { c.close() } catch (e: Exception) {}
        }
    }

    private fun line(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) return out.toString("ISO-8859-1").trimEnd('\r')
            if (out.size() >= 4096) return null
            out.write(b)
        }
    }

    companion object {
        /** 같은 Wi-Fi 에서 보이는 내 주소. */
        fun ip(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it.isSiteLocalAddress && it.hostAddress?.contains(':') == false }?.hostAddress
        } catch (e: Exception) { null }
    }
}
