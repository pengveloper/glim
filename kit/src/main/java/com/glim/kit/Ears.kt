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

    interface To {
        /** 말하는 도중의 임시 글. */
        fun hearing(said: String) {}
        /** 한 마디가 끝났을 때. 조용했으면 빈 글. */
        fun heard(said: String)
        fun failed(reason: String)
        /** 소리 크기(0..1쯤). */
        fun level(v: Float) {}
    }

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private val ui = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var going = false
    private var lang = "ko-KR"
    private var to: To? = null
    private var fails = 0
    private val again = Runnable { if (going) listen() }

    fun once(lang: String = "ko-KR", to: To) = begin(lang, to, false)
    fun keep(lang: String = "ko-KR", to: To) = begin(lang, to, true)

    private fun begin(lang: String, to: To, keep: Boolean) {
        stop()
        if (!available) { to.failed("이 안경에는 받아 적기가 없습니다"); return }
        this.lang = lang; this.to = to; going = keep; fails = 0
        listen()
    }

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

    val listening: Boolean get() = sr != null

    fun stop() {
        going = false
        ui.removeCallbacks(again)
        try { sr?.stopListening() } catch (e: Exception) {}
        try { sr?.destroy() } catch (e: Exception) {}
        sr = null; to = null
    }
}
