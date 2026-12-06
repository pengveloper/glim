package com.glim.kit

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** 안경 스피커로 한마디. 처음 쓸 때 켜지고, 켜지기 전에 온 말은 켜지자마자 합니다. */
class Voice(private val ctx: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var waiting: Pair<String, Locale>? = null
    private var after: (() -> Unit)? = null
    private var seq = 0
    @Volatile private var lastId = ""

    /** 말소리의 크기(0..1). 귓속말처럼 작게 말할 때 낮춥니다. */
    var volume: Float = 1f

    /** @param done 다 말했을 때(또는 말할 수 없을 때) 한 번. 다른 스레드에서 부를 수 있습니다. */
    fun say(text: String, lang: Locale = Locale.KOREAN, cut: Boolean = true, done: (() -> Unit)? = null) {
        if (text.isBlank()) { done?.invoke(); return }
        after = done
        val t = tts
        if (t == null) {
            waiting = text to lang
            tts = TextToSpeech(ctx.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) listen() else { val a = after; after = null; a?.invoke() }
                val w = waiting; waiting = null
                if (ready && w != null) speak(w.first, w.second, true)
            }
            return
        }
        if (!ready) { waiting = text to lang; return }
        speak(text, lang, cut)
    }

    private fun listen() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { finish(id) }
            @Deprecated("old") override fun onError(id: String?) { finish(id) }
            override fun onError(id: String?, code: Int) { finish(id) }
            override fun onStop(id: String?, interrupted: Boolean) { finish(id) }
        })
    }

    private fun finish(id: String?) {
        if (id != lastId) return
        val a = after; after = null; a?.invoke()
    }

    private fun speak(text: String, lang: Locale, cut: Boolean) {
        val t = tts ?: run { val a = after; after = null; a?.invoke(); return }
        try {
            t.language = lang
            val p = if (volume >= 0.99f) null else android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.05f, 1f)) }
            val id = "glim" + (++seq)
            lastId = id
            if (t.speak(text, if (cut) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, p, id) != TextToSpeech.SUCCESS) finish(id)
        } catch (e: Exception) { val a = after; after = null; a?.invoke() }
    }

    /** 지금 하는 말(줄 서 있는 말까지)이 다 끝나면 [done]. 말하고 있지 않으면 바로. */
    fun then(done: () -> Unit) {
        val t = tts
        val busy = try { t != null && (t.isSpeaking || waiting != null) } catch (e: Exception) { false }
        if (!busy || lastId.isEmpty()) { done(); return }
        after = done
    }

    /** 말을 멈춥니다. 기다리던 [say] 의 done 은 부르지 않습니다. */
    fun hush() { after = null; try { tts?.stop() } catch (e: Exception) {} }

    fun shut() {
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        tts = null; ready = false; waiting = null; after = null
    }
}
