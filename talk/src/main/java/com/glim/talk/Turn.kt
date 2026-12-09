package com.glim.talk

import android.os.Handler
import android.os.Looper
import com.glim.ask.Setup
import com.glim.ask.Sse
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * 말 한 마디를 다른 말로 옮깁니다.
 *
 * 보고 묻기와 **같은 모델 주소**를 씁니다. 설정 QR 도 같은 것이라 안경에 설정을 두 번
 * 넣지 않아도 됩니다. 집·밖 두 주소도 그대로 따릅니다 — 밖에서 쓰는 일이 더 많은데
 * 통역은 특히 밖에서 쓰니까요.
 *
 * 사진을 보내는 보고 묻기와 달리 여기는 글만 보냅니다. 그래서 [com.glim.ask.Vision] 을
 * 쓰지 않고 같은 끝점에 글만 보냅니다. 받는 모양(스트리밍)은 같아서 [Sse] 를 그대로 씁니다.
 */
class Turn(private val conf: Setup.Conf) {

    interface Watcher {
        /** 글자가 올 때마다. 짧은 말은 한 번에 끝나기도 합니다. */
        fun piece(whole: String)
        fun done(whole: String)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
    }

    @Volatile private var dropped = false
    private val ui = Handler(Looper.getMainLooper())

    fun cancel() { dropped = true }

    fun go(text: String, from: Talk.Tongue, to: Talk.Tongue, w: Watcher) {
        dropped = false
        thread(name = "glim-turn") { com.glim.kit.Hud.Work.job {
            val roads = conf.order()
            for ((i, road) in roads.withIndex()) {
                if (dropped) return@thread
                val last = i == roads.size - 1
                if (one(text, from, to, road, !last, w)) return@thread
            }
        }}
    }

    /** @return 답을 하나라도 받았으면 true. false 면 다음 길로 넘어갑니다. */
    private fun one(
        text: String, from: Talk.Tongue, to: Talk.Tongue,
        road: Setup.Conf.Road, quick: Boolean, w: Watcher,
    ): Boolean {
        var conn: HttpURLConnection? = null
        var started = false
        try {
            conn = (URL(conf.chatUrl(road)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                // 통역은 늦으면 쓸모가 없습니다. 보고 묻기보다 짧게 끊습니다.
                connectTimeout = if (quick) 2000 else 6000
                readTimeout = if (quick) 8000 else 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
                for ((k, v) in conf.headers(road)) setRequestProperty(k, v)
            }
            conn.outputStream.use {
                it.write(body(text, from, to).toString().toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                say(w) { w.failed("모델 서버가 거절했습니다 ($code)") }
                return true
            }

            val sse = Sse()
            var stop = false
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                while (!stop) {
                    if (dropped) return true
                    val line = r.readLine() ?: break
                    val piece = sse.line(line)
                    val bad = sse.error
                    if (bad != null) { say(w) { w.failed(Sse.tidy(bad, 90)) }; stop = true; break }
                    if (piece.isNotEmpty()) {
                        started = true
                        val now = Talk.tidy(Sse.tidy(sse.text()))
                        say(w) { w.piece(now) }
                    }
                    if (sse.done) break
                }
            }
            if (stop || dropped) return true
            val whole = Talk.tidy(Sse.tidy(sse.text()))
            if (whole.isBlank()) { say(w) { w.failed("옮기지 못했습니다") }; return true }
            say(w) { w.done(whole) }
            return true
        } catch (e: Exception) {
            if (dropped) return true
            if (started) { say(w) { w.failed("중간에 끊겼습니다") }; return true }
            if (quick) return false        // 조용히 다음 길로
            say(w) { w.failed(why(e)) }
            return true
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    private fun say(w: Watcher, run: () -> Unit) = ui.post { if (!dropped) run() }

    internal fun body(text: String, from: Talk.Tongue, to: Talk.Tongue): JSONObject {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", Talk.orders(from, to)))
            .put(JSONObject().put("role", "user").put("content", text))
        return JSONObject()
            .put("model", conf.model)
            .put("messages", messages)
            .put("stream", true)
            // 한 마디는 짧습니다. 길게 받으면 모델이 설명을 붙이기 시작합니다.
            .put("max_tokens", 220)
            .put("temperature", 0.1)
    }

    private fun why(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "모델 주소를 찾지 못했습니다"
        is java.net.SocketTimeoutException -> "모델이 제때 답하지 않습니다"
        else -> "옮기지 못했습니다"
    }
}
