package com.glim.kit

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 내 모델에게 묻기. 글만, 또는 사진과 함께.
 *
 * 설정은 '보고 묻기' 앱이 들고 있고, 같은 서명으로 묶인 Glim 앱에만 내어 줍니다.
 * 답은 흘러오는 대로 화면 스레드에서 알려 줍니다.
 */
class Mind(private val ctx: Context) {

    interface To {
        /** 지금까지 온 답 전부. */
        fun piece(whole: String) {}
        fun done(whole: String)
        fun failed(reason: String)
    }

    companion object {
        val CONF: Uri = Uri.parse("content://com.glim.ask.conf/now")
        const val NEED = "AI 설정이 아직 없습니다. 휴대폰으로 glim.oddunit.co.kr/setup 을 열어 모델 주소·열쇠를 넣고 QR 을 만든 뒤, '보고 묻기' 앱을 열어 그 QR 을 바라보세요. 한 번 넣으면 모든 Glim 앱이 같이 씁니다."
    }

    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var live: AtomicBoolean? = null
    @Volatile private var raw = false

    private fun shape(s: String, max: Int): String = if (raw) s.trim().take(max) else Model.tidy(s, max)

    /** 보고 묻기에 넣어 둔 설정. 없으면 null. */
    fun conf(): Model.Conf? = try {
        ctx.contentResolver.query(CONF, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) Model.parse(c.getString(0)) else null
        }
    } catch (e: Exception) { null }

    /**
     * 보고 묻기에 넣어 둔 모델의 받아 적기(OpenAI 꼴 audio/transcriptions). 안경에 받아 적기가 없을 때 [Ears] 가 씁니다.
     * @param model 받아 적기 모델.
     */
    fun hearer(model: String = "gpt-4o-mini-transcribe"): Ears.Cloud = object : Ears.Cloud {
        override fun hear(wav: ByteArray, lang: String, done: (String?, String?) -> Unit) {
            val conf = conf() ?: return done(null, "AI 설정이 없습니다. glim.oddunit.co.kr/setup 에서 QR 을 만들어 '보고 묻기'로 읽어 주세요")
            Thread({
                var err: String? = null
                for (road in conf.order()) {
                    try {
                        val (b, body) = Clip.multipart(wav, model, lang)
                        val c = java.net.URL(Clip.transcribeUrl(conf.chatUrl(road))).openConnection() as java.net.HttpURLConnection
                        c.requestMethod = "POST"; c.connectTimeout = 8000; c.readTimeout = 30000; c.doOutput = true
                        conf.headers(road).forEach { (k, v) -> c.setRequestProperty(k, v) }
                        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
                        c.outputStream.use { it.write(body) }
                        val st = c.responseCode
                        if (st in 200..299) {
                            val text = Json.str(Json.obj(c.inputStream.bufferedReader().readText()), "text")
                            c.disconnect(); return@Thread done(text, null)
                        }
                        err = if (st == 404) "이 모델 서버는 받아 적기를 하지 않습니다" else if (st == 401) "모델 열쇠가 맞지 않습니다" else "받아 적기를 받지 못했습니다 ($st)"
                        c.disconnect()
                    } catch (e: Exception) { err = "받아 적기 서버에 닿지 못했습니다" }
                }
                done(null, err)
            }, "glim-hear").start()
        }
    }

    fun cancel() { live?.set(true); live = null }

    val busy: Boolean get() = live != null

    /**
     * @param jpeg 사진이 있으면 같이 보냅니다.
     * @param tokens 답의 길이 한도.
     * @param raw 답을 다듬지 않고 그대로 받습니다. JSON 처럼 글자 하나가 뜻을 바꾸는 답에 씁니다.
     */
    fun ask(system: String, user: String, jpeg: ByteArray? = null, tokens: Int = 200, max: Int = 400, raw: Boolean = false, to: To) {
        this.raw = raw
        cancel()
        val stop = AtomicBoolean(false)
        live = stop
        Hud.Work.begin()
        Thread({
          try {
            val conf = conf()
            if (conf == null) { tell(stop) { to.failed(NEED) }; return@Thread }
            val b64 = jpeg?.let { java.util.Base64.getEncoder().encodeToString(it) }
            val body = Model.body(conf.model, system, user, b64, tokens).toByteArray(Charsets.UTF_8)
            val roads = conf.order()
            for ((i, road) in roads.withIndex()) {
                if (stop.get()) return@Thread
                if (one(conf, road, body, i < roads.size - 1, max, stop, to)) break
            }
            if (live === stop) live = null
          } catch (e: Throwable) {
            tell(stop) { to.failed("답을 받다가 문제가 생겼습니다") }
          } finally { Hud.Work.end() }
        }, "glim-mind").apply { isDaemon = true; start() }
    }

    private fun tell(stop: AtomicBoolean, run: () -> Unit) { ui.post { if (!stop.get()) run() } }

    /** @return 이 길에서 끝났으면(답이든 거절이든) true. 다음 길로 가야 하면 false. */
    private fun one(conf: Model.Conf, road: Model.Road, body: ByteArray, more: Boolean, max: Int,
                    stop: AtomicBoolean, to: To): Boolean {
        var conn: HttpURLConnection? = null
        var started = false
        try {
            conn = (URL(conf.chatUrl(road)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                // 다음 길이 남아 있으면 짧게 기다립니다. 집 안 주소는 밖에서 곧바로 막힙니다.
                connectTimeout = if (more) 2500 else 8000
                readTimeout = if (more) 12000 else 60000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
                for ((k, v) in conf.headers(road)) setRequestProperty(k, v)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val detail = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                tell(stop) { to.failed(Model.httpReason(code, detail)) }
                return true
            }
            val s = Model.Stream()
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                while (!stop.get()) {
                    val line = r.readLine() ?: break
                    val piece = s.line(line)
                    val bad = s.error
                    if (bad != null) { tell(stop) { to.failed(Model.tidy(bad, 90)) }; return true }
                    if (piece.isNotEmpty()) { started = true; val whole = shape(s.text(), max); tell(stop) { to.piece(whole) } }
                    if (s.done) break
                }
            }
            val whole = shape(s.text(), max)
            tell(stop) { to.done(whole) }
            return true
        } catch (e: Exception) {
            if (stop.get()) return true
            // 글자가 이미 오기 시작했으면 다른 길로 다시 보내지 않습니다. 답이 둘로 갈립니다.
            if (!started && more) return false
            val why = Model.reason(e.javaClass.simpleName, e.message.orEmpty())
            tell(stop) { to.failed(why) }
            return true
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }
}
