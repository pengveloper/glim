package com.glim.cue

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 발표하는 동안 말을 계속 받아 적습니다.
 *
 * 보고 묻기의 받아 적기와 다른 점은 **중간 결과**를 쓴다는 것입니다. 한 마디가 끝나기를
 * 기다리면 대본이 한 박자씩 늦게 올라갑니다. 말하는 도중에 들어오는 중간 결과로 자리를
 * 옮겨야 글이 입보다 앞서 있습니다.
 *
 * 안드로이드 받아 적기는 한 마디가 끝나면 스스로 멈춥니다. 발표는 이어지므로 부르는
 * 쪽에서 바로 다시 켭니다.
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

    fun start(ears: Ears) {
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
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
