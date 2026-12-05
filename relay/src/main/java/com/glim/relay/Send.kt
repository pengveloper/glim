package com.glim.relay

import android.content.Context
import com.glim.hud.Note
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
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
        /** 몰려 오는 알림을 모으는 시간(ms). */
        const val GATHER_MS = 400L
        /** 보낼 것이 없을 때 들르는 사이(ms). */
        const val IDLE_MS = 4000L
    }

    private val box = ConcurrentLinkedQueue<Note.Item>()
    private val store by lazy { Peer(ctx) }
    @Volatile private var alive = false
    @Volatile private var worker: Thread? = null

    /** 마지막으로 안경에 닿은 때. 짝짓기 화면에서 보여 줍니다. */
    @Volatile var seen = 0L
        private set

    @Volatile var lastError: String = ""
        private set

    fun push(n: Note.Item) {
        while (box.size > 64) box.poll()
        box.add(n)
    }

    fun start(run: (List<Note.Do>) -> Unit) {
        if (alive) return
        alive = true
        worker = thread(name = "glim-relay") {
            while (alive) {
                try {
                    val batch = ArrayList<Note.Item>()
                    // 몰려 오는 것을 잠깐 모읍니다.
                    val first = box.poll()
                    if (first != null) {
                        batch.add(first)
                        Thread.sleep(GATHER_MS)
                        while (true) batch.add(box.poll() ?: break)
                    }
                    val dos = if (batch.isEmpty()) pull() else post(batch)
                    if (dos != null && dos.isNotEmpty()) run(dos)
                    if (batch.isEmpty()) Thread.sleep(IDLE_MS)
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
        worker?.interrupt()
        worker = null
    }

    private fun post(ns: List<Note.Item>): List<Note.Do>? {
        val base = store.url() ?: return null
        return call(base, "/n", Note.writeAll(ns))
    }

    private fun pull(): List<Note.Do>? {
        val base = store.url() ?: return null
        return call(base, "/pull", null)
    }

    private fun call(base: String, path: String, body: String?): List<Note.Do>? {
        var conn: HttpURLConnection? = null
        try {
            val url = base.trimEnd('/') + path + "?k=" + store.key()
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = if (body == null) "GET" else "POST"
                connectTimeout = 4000
                readTimeout = 8000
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

/** 짝지은 안경의 주소와 열쇠. 이 앱이 적어 두는 것은 이 둘뿐입니다. */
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
