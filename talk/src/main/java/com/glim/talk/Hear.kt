package com.glim.talk

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 한 사람이 한 마디 하는 것을 받아 적습니다.
 *
 * 쓰는 말이 두 가지라 부를 때마다 어느 말인지 알려 줘야 합니다. 상대가 영어를 쓰면
 * en-US 로, 내가 한국어로 말하면 ko-KR 로 켭니다. 같은 마이크를 번갈아 씁니다.
 *
 * 중간 결과도 받습니다. 옮기기 전에 "듣고 있다" 는 것이 보여야 상대가 기다려 줍니다.
 */
class Hear(private val ctx: Context) {

    interface Ears {
        /** 말하는 중간 결과. 대본을 따라가는 데 이걸 씁니다. */
        fun hearing(said: String)
        /** 한 마디가 끝났습니다. */
        fun heard(said: String)
        fun failed(reason: String)
    }

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private var sr: SpeechRecognizer? = null

    fun start(lang: String, ears: Ears) {
        if (!available) { ears.failed("이 안경에는 받아 적기가 없습니다"); return }
        stop()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.let { ears.hearing(it) }
            }
            override fun onResults(b: Bundle) {
                ears.heard(
                    b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                )
            }
            override fun onError(code: Int) {
                when (code) {
                    // 조용한 것은 잘못이 아닙니다. 발표자가 숨을 고르는 중입니다.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ears.heard("")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ears.failed("마이크 권한이 없습니다")
                    else -> ears.failed("받아 적지 못했습니다 ($code)")
                }
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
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
        try { r.startListening(i) } catch (e: Exception) { ears.failed("마이크를 열지 못했습니다") }
    }

    fun stop() {
        try { sr?.stopListening() } catch (e: Exception) {}
        try { sr?.destroy() } catch (e: Exception) {}
        sr = null
    }
}
