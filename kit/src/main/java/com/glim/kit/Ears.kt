package com.glim.kit

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 말 받아 적기. 한 마디만 받거나([once]), 끊기지 않게 계속 받습니다([keep]).
 * 안드로이드의 받아 적기는 한 마디가 끝나면 스스로 꺼지므로, 계속 받을 때는 곧바로 다시 켭니다.
 */
class Ears(private val ctx: Context) {

    private companion object {
        /** 이보다 작은 소리(VAD 가장 큰 값)면 마이크 자리가 먼 것으로 봅니다. */
        const val QUIET_PEAK = 400.0
        const val TARGET_PEAK = 14000
        const val MAX_GAIN = 20f
    }

    interface To {
        /** 말하는 도중의 임시 글. */
        fun hearing(said: String) {}
        /** 한 마디가 끝났을 때. 조용했으면 빈 글. */
        fun heard(said: String)
        fun failed(reason: String)
        /** 소리 크기(0..1쯤). */
        fun level(v: Float) {}
        /** 안 들릴 때 까닭을 찾는 데 쓸 짧은 기록(마이크 크기 등). */
        fun note(s: String) {}
    }

    /**
     * 받아 적기를 맡길 곳. 안경에 받아 적기가 없을 때, 녹음해서 이곳에 보냅니다.
     * 따로 정하지 않으면 보고 묻기에 넣어 둔 모델(OpenAI 꼴)의 받아 적기를 씁니다.
     */
    interface Cloud { fun hear(wav: ByteArray, lang: String, done: (text: String?, error: String?) -> Unit) }
    var cloud: Cloud? = null

    private val native: Boolean get() = try { SpeechRecognizer.isRecognitionAvailable(ctx) } catch (e: Exception) { false }
    private fun fallback(): Cloud? = cloud ?: Mind(ctx).let { m -> if (m.conf() != null) m.hearer() else null }

    val available: Boolean get() = native || fallback() != null

    private val ui = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var going = false
    private var lang = "ko-KR"
    private var to: To? = null
    private var fails = 0
    private val again = Runnable { if (going) listen() }

    fun once(lang: String = "ko-KR", to: To) = begin(lang, to, false)
    fun keep(lang: String = "ko-KR", to: To) = begin(lang, to, true)

    private fun begin(lang: String, to0: To, keep: Boolean) {
        stop()
        // 화면의 표지 고리가 소리에 맞춰 커지게, 소리 크기를 함께 알립니다.
        val to = object : To by to0 {
            override fun level(v: Float) { Hud.Work.hear(v); to0.level(v) }
            override fun heard(said: String) { Hud.Work.quiet(); to0.heard(said) }
            override fun failed(reason: String) { Hud.Work.quiet(); to0.failed(reason) }
        }
        Hud.Work.hear(0f)
        this.lang = lang; this.to = to; going = keep; fails = 0
        if (native) { listen(); return }
        val c = fallback()
        if (c == null) { this.to = null; to.failed("이 안경에는 받아 적기가 없습니다. glim.oddunit.co.kr/setup 에서 OpenAI 모델로 설정 QR 을 만들어 보고 묻기로 읽으면 녹음해서 받아 적습니다"); return }
        record(c)
    }

    // ---- 받아 적기가 없을 때: 녹음해서 맡기기 ----

    private var mic: Mic? = null
    @Volatile private var take = 0

    @Volatile private var finishNow = false
    private var srcAt = try { ctx.getSharedPreferences("glim.mic", Context.MODE_PRIVATE).getInt("src", 0) } catch (_: Exception) { 0 }

    /** "다 말했어요": 지금까지 들은 것을 바로 보냅니다. */
    fun finish() {
        finishNow = true
        try { sr?.stopListening() } catch (e: Exception) {}
    }

    private fun record(c: Cloud, src: Int = srcAt) {
        val to = this.to ?: return
        val mine = ++take
        finishNow = false
        val vad = Clip.Vad()
        val pcm = ShortArray(16000 * 21)
        var n = 0
        var over = false
        val m = Mic()
        mic = m
        val sources = m.speechSources
        // 마이크 맞추기로 골라 둔 방법이 있으면 그것으로만 듣습니다.
        val tuned = MicTune.saved(ctx)
        val cb = cb@{ buf: ShortArray, rate: Int ->
            if (mine != take || over) return@cb
            val lv = Clip.rms(buf)
            var st = vad.feed(lv, buf.size * 1000L / rate)
            if (n + buf.size <= pcm.size) { System.arraycopy(buf, 0, pcm, n, buf.size); n += buf.size }
            // 1.5초가 지나도록 0 만 오면 이 마이크 자리는 막힌 것입니다. 다음 자리로 다시 엽니다.
            if (tuned == null && vad.frames * buf.size >= rate * 3 / 2 && vad.zeros == vad.frames && src + 1 < sources.size) {
                over = true; m.stop()
                ui.post { if (mine == take) { to.note("마이크 자리 ${src} 소리 없음 → ${src + 1}"); srcAt = src + 1; record(c, src + 1) } }
                return@cb
            }
            if (finishNow) st = if (n > rate / 4) Clip.Vad.State.DONE else Clip.Vad.State.EMPTY
            val l01 = vad.level01(lv)
            ui.post { if (mine == take) { to.level(l01); if (st == Clip.Vad.State.SPEECH) to.hearing("…") } }
            if (st == Clip.Vad.State.DONE || st == Clip.Vad.State.EMPTY) {
                over = true; m.stop()
                // 말로 치지 못했어도 무언가 소리가 있었으면 받아 적기에 한 번 맡겨 봅니다(마이크가 작은 기기).
                val send = st == Clip.Vad.State.DONE || vad.hadSound()
                // 소리가 작게 들어오는 마이크(안경의 먼 마이크 같은)는 받아 적기 전에 키웁니다. 작은 소리는 빈 글로 돌아옵니다.
                val gain = if (send && n > 0) boost(pcm, n) else 1f
                val wav = if (send && n > 0) Clip.wav(pcm, n, rate) else null
                val quiet = tuned == null && vad.peak < QUIET_PEAK
                val why = vad.stats() + (if (tuned != null) " 맞춤=${tuned.name}" else " src=$src") + (if (gain > 1.01f) " 키움×${"%.1f".format(gain)}" else "") + if (finishNow) " 톡으로 끝냄" else ""
                ui.post {
                    if (mine != take) return@post
                    if (wav == null) { to.note("들린 말 없음 · $why"); if (quiet) nextSource(src, sources.size, to); to.heard(""); again(c); return@post }
                    to.hearing("받아 적는 중…")
                    c.hear(wav, lang) { text, err ->
                        ui.post {
                            if (mine != take) return@post
                            if (text != null) {
                                if (text.isBlank()) { to.note("받아 적은 글이 빔 · $why"); if (quiet) nextSource(src, sources.size, to) }
                                to.heard(text.trim()); again(c)
                            }
                            else { going = false; to.failed(err ?: "받아 적지 못했습니다") }
                        }
                    }
                }
            }
        }
        val ok = if (tuned != null) m.startWay(tuned, cb) else m.startFrom(sources.drop(src.coerceIn(0, sources.size - 1)), cb)
        if (!ok) { going = false; to.failed("마이크를 열지 못했습니다") }
    }

    /** 소리가 작은데 빈 글이었으면 다음 번엔 다른 마이크 자리로 듣고, 그 자리를 기억해 둡니다. */
    private fun nextSource(src: Int, count: Int, to: To) {
        val nx = (src + 1) % count
        to.note("마이크 자리 $src 소리가 작음 → 다음엔 $nx")
        srcAt = nx
        try { ctx.getSharedPreferences("glim.mic", Context.MODE_PRIVATE).edit().putInt("src", nx).apply() } catch (_: Exception) {}
    }

    /** 가장 큰 소리가 목표에 오도록 키웁니다(최대 [MAX_GAIN] 배). 돌려준 값은 키운 배수. */
    private fun boost(pcm: ShortArray, n: Int): Float {
        var peak = 0
        for (i in 0 until n) { val a = kotlin.math.abs(pcm[i].toInt()); if (a > peak) peak = a }
        if (peak <= 0 || peak >= TARGET_PEAK) return 1f
        val g = (TARGET_PEAK.toFloat() / peak).coerceAtMost(MAX_GAIN)
        for (i in 0 until n) pcm[i] = (pcm[i] * g).toInt().coerceIn(-32767, 32767).toShort()
        return g
    }

    private fun again(c: Cloud) { if (going) ui.postDelayed({ if (going) record(c) }, 150) }

    private fun listen() {
        val to = this.to ?: return
        try { sr?.destroy() } catch (e: Exception) {}
        val r = try { SpeechRecognizer.createSpeechRecognizer(ctx) } catch (e: Exception) { null }
        if (r == null) { to.failed("받아 적기를 켜지 못했습니다"); return }
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { to.hearing(it) }
            }
            override fun onResults(b: Bundle) {
                fails = 0
                to.heard(b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                more(120)
            }
            override fun onError(code: Int) {
                when (code) {
                    // 조용한 것은 잘못이 아닙니다.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> { to.heard(""); more(120) }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { going = false; to.failed("마이크 권한이 없습니다") }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> more(400)
                    else -> {
                        // 통신이 잠깐 끊긴 것일 수 있습니다. 몇 번은 조용히 다시 해 봅니다.
                        if (going && ++fails <= 4) more(600L * fails)
                        else { going = false; to.failed("받아 적지 못했습니다 ($code)") }
                    }
                }
            }
            override fun onRmsChanged(v: Float) { to.level(((v + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try { r.startListening(i) } catch (e: Exception) { going = false; to.failed("마이크를 열지 못했습니다") }
    }

    private fun more(ms: Long) { if (going) { ui.removeCallbacks(again); ui.postDelayed(again, ms) } }

    val listening: Boolean get() = sr != null || mic != null

    fun stop() {
        if (to != null) Hud.Work.quiet()
        going = false
        take++
        try { mic?.stop() } catch (e: Exception) {}
        mic = null
        ui.removeCallbacks(again)
        try { sr?.stopListening() } catch (e: Exception) {}
        try { sr?.destroy() } catch (e: Exception) {}
        sr = null; to = null
    }
}
