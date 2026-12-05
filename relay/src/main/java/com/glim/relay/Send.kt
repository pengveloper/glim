package com.glim.relay

import android.content.Context
import com.glim.hud.Note
import java.net.HttpURLConnection
import java.net.URL
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 안경으로 보내고, 안경이 시킨 일을 받아 옵니다.
 *
 * 알림은 한꺼번에 몰려 옵니다. 하나씩 연결을 열면 배터리가 녹으므로 잠깐 모았다가
 * 한 번에 보냅니다. 보낼 것이 없을 때도 가끔 들러서 안경이 시킨 답장을 가져옵니다 —
 * 안 그러면 안경에서 말한 답장이 다음 알림이 올 때까지 안 나갑니다.
 */
class Send(private val ctx: Context) {

    companion object {
        const val GATHER_MS = 400L
        const val IDLE_MS = 4000L
        /** 안경에 "시킬 일이 생기면 알려 달라" 며 기다리는 시간(초). */
        const val WAIT_S = 25
    }

    private val box = LinkedBlockingQueue<Note.Item>()
    private val store by lazy { Peer(ctx) }
    @Volatile private var alive = false
    private var poster: Thread? = null
    private var puller: Thread? = null

    @Volatile var seen = 0L
        private set

    @Volatile var lastError: String = ""
        private set

    fun push(n: Note.Item) {
        while (box.size > 64) box.poll()
        box.add(n)
    }

    /**
     * 두 갈래로 돕니다. 하나는 알림이 생기면 모아서 보내고, 하나는 안경이 시킬 일을 기다립니다.
     * 기다리는 쪽은 안경이 답을 쥐고 있다가 일이 생기는 순간 내주므로, 끄덕임에서 휴대폰까지 일 초가 안 걸립니다.
     */
    fun start(run: (List<Note.Do>) -> Unit) {
        if (alive) return
        alive = true
        poster = thread(name = "glim-relay-post") {
            while (alive) {
                try {
                    val first = box.poll(30, TimeUnit.SECONDS) ?: continue
                    val batch = arrayListOf(first)
                    Thread.sleep(GATHER_MS)   // 몰려 오는 것을 잠깐 모읍니다.
                    box.drainTo(batch)
                    val dos = store.url()?.let { call(it, "/n", Note.writeAll(batch), 8000) }
                    if (!dos.isNullOrEmpty()) run(dos)
                } catch (e: InterruptedException) {
                    return@thread
                } catch (e: Throwable) {
                    try { Thread.sleep(IDLE_MS) } catch (x: InterruptedException) { return@thread }
                }
            }
        }
        puller = thread(name = "glim-relay-pull") {
            while (alive) {
                try {
                    val t0 = SystemClock.elapsedRealtime()
                    val dos = store.url()?.let { call(it, "/pull?wait=$WAIT_S", null, (WAIT_S + 10) * 1000) }
                    if (!dos.isNullOrEmpty()) run(dos)
                    // 못 닿았거나, 기다려 주지 않는 옛 안경 쪽이면 쉬었다 다시 묻습니다.
                    if (dos == null || (dos.isEmpty() && SystemClock.elapsedRealtime() - t0 < 1500)) Thread.sleep(IDLE_MS)
                } catch (e: InterruptedException) {
                    return@thread
                } catch (e: Throwable) {
                    try { Thread.sleep(IDLE_MS) } catch (x: InterruptedException) { return@thread }
                }
            }
        }
    }

    fun stop() {
        alive = false
        poster?.interrupt(); puller?.interrupt()
        poster = null; puller = null
    }

    /** 시킨 일이 어떻게 됐는지 안경에 알립니다. */
    fun done(id: String, ok: Boolean, msg: String) {
        val base = store.url() ?: return
        thread(name = "glim-relay-done") { call(base, "/done?id=$id&ok=${if (ok) 1 else 0}", msg.ifEmpty { " " }, 8000) }
    }

    private fun call(base: String, path: String, body: String?, read: Int): List<Note.Do>? {
        var conn: HttpURLConnection? = null
        try {
            val url = base.trimEnd('/') + path + (if (path.contains('?')) "&k=" else "?k=") + store.key()
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = if (body == null) "GET" else "POST"
                connectTimeout = 4000
                readTimeout = read
                setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                if (body != null) doOutput = true
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                lastError = if (code == 401) "열쇠가 맞지 않습니다. 다시 짝지으세요" else "안경이 $code 로 답했습니다"
                return null
            }
            seen = System.currentTimeMillis()
            lastError = ""
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return Note.readDos(text)
        } catch (e: Exception) {
            lastError = "안경에 닿지 않습니다. 같은 Wi-Fi 인지 보세요"
            return null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }
}

class Peer(ctx: Context) {

    private val sp = ctx.getSharedPreferences("glim-relay", Context.MODE_PRIVATE)

    fun url(): String? = sp.getString("url", null)?.takeIf { it.isNotBlank() }
    fun key(): String = sp.getString("key", "").orEmpty()

    fun set(url: String, key: String) {
        sp.edit().putString("url", url).putString("key", key).apply()
    }

    fun clear() = sp.edit().remove("url").remove("key").apply()

    /**
     * 안경이 렌즈에 띄운 QR 의 글은 `http://192.168.0.5:8724/?k=ABCD2345` 입니다.
     * 거기서 주소와 열쇠를 갈라냅니다.
     */
    fun take(scanned: String): Boolean {
        val s = scanned.trim()
        if (!s.startsWith("http://") && !s.startsWith("https://")) return false
        val q = s.indexOf("?k=")
        if (q < 0) return false
        val base = s.substring(0, q).trimEnd('/')
        val k = s.substring(q + 3).substringBefore('&').trim()
        if (k.isBlank()) return false
        set(base, k)
        return true
    }
}
