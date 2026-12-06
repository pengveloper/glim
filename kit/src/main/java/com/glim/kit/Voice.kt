package com.glim.kit

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** 안경 스피커로 한마디. 처음 쓸 때 켜지고, 켜지기 전에 온 말은 켜지자마자 합니다. */
class Voice(private val ctx: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var waiting: Pair<String, Locale>? = null

    /** 말소리의 크기(0..1). 귓속말처럼 작게 말할 때 낮춥니다. */
    var volume: Float = 1f

    fun say(text: String, lang: Locale = Locale.KOREAN, cut: Boolean = true) {
        if (text.isBlank()) return
        val t = tts
        if (t == null) {
            waiting = text to lang
            tts = TextToSpeech(ctx.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                val w = waiting; waiting = null
                if (ready && w != null) speak(w.first, w.second, true)
            }
            return
        }
        if (!ready) { waiting = text to lang; return }
        speak(text, lang, cut)
    }

    private fun speak(text: String, lang: Locale, cut: Boolean) {
        val t = tts ?: return
        try {
            t.language = lang
            val p = if (volume >= 0.99f) null else android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.05f, 1f)) }
            t.speak(text, if (cut) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, p, "glim")
        } catch (e: Exception) {}
    }

    fun hush() { try { tts?.stop() } catch (e: Exception) {} }

    fun shut() {
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        tts = null; ready = false; waiting = null
    }
}
