package com.glim.ask

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 안경 마이크로 질문을 받아 적습니다.
 *
 * 중국 내수판 안경에는 구글 음성 서비스가 없을 수 있습니다. 그때는 [available]이 false 이고,
 * 앱은 기본 질문("앞에 뭐가 보여?")으로 그냥 보냅니다. 말을 못 받는다고 앱이 멈추지 않습니다.
 */
class Hear(private val ctx: Context) {

    interface Ears {
        /** 말하는 중간 결과. 렌즈에 바로 보여 줍니다. */
        fun hearing(partial: String)
        /** 다 들었습니다. 비었으면 기본 질문으로 갑니다. */
        fun heard(text: String)
        fun failed(reason: String)
    }

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private var sr: SpeechRecognizer? = null

    fun start(lang: String, ears: Ears) {
        if (!available) { ears.failed("이 안경에는 음성 인식이 없습니다"); return }
        stop()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.let { ears.hearing(it) }
            }
            override fun onResults(b: Bundle) {
                val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                ears.heard(t)
            }
            override fun onError(code: Int) {
                when (code) {
                    // 아무 말도 안 했으면 잘못된 게 아니라 기본 질문으로 갑니다.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ears.heard("")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ears.failed("마이크 권한이 없습니다")
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        ears.failed("음성 인식이 네트워크를 쓰지 못했습니다")
                    else -> ears.failed("말을 받아 적지 못했습니다 ($code)")
                }
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(intent(lang))
    }

    fun stop() {
        try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}
        sr = null
    }

    private fun intent(lang: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "en") "en-US" else "ko-KR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
    }
}
