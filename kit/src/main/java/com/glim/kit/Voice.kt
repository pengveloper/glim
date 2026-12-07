package com.glim.kit

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

/**
 * 안경 스피커로 한마디. 처음 쓸 때 켜지고, 켜지기 전에 온 말은 켜지자마자 합니다.
 *
 * 안경에 그 말(한국어)의 목소리가 없으면 [cloud] 에 맡겨 소리(mp3)를 받아 틉니다.
 * 받는 동안 다음 문장도 미리 받아 두어, 문장 사이가 끊기지 않게 합니다.
 */
class Voice(private val ctx: Context) {

    /** 글을 소리로 바꿔 주는 곳. done 은 아무 스레드에서 불러도 됩니다(실패면 null). */
    interface Cloud { fun speak(text: String, done: (ByteArray?) -> Unit) }

    var cloud: Cloud? = null
    /** 한 토막을 말하기 시작할 때(그 글과 함께). 화면을 읽는 곳에 맞춰 넘길 때 씁니다. 늘 화면 스레드에서 부릅니다. */
    var onPiece: ((String) -> Unit)? = null
    private val texts = HashMap<String, String>()
    /** 안경에 목소리가 있어도 [cloud] 의 목소리를 씁니다. */
    var preferCloud = false

    private val ui = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var starting = false
    private var waiting: Triple<String, Locale, Boolean>? = null
    private var after: (() -> Unit)? = null
    private var seq = 0
    @Volatile private var lastId = ""
    /** 안경 목소리로 그 말을 할 수 있는지(켜 본 뒤에 압니다). */
    private var nativeOk: Boolean? = null

    /** 말소리의 크기(0..1). 귓속말처럼 작게 말할 때 낮춥니다. */
    var volume: Float = 1f

    /** 지금 어느 목소리로 말하는지: "안경", "서버", "없음", "확인 전". */
    val where: String get() = when {
        useCloud() -> "서버"
        nativeOk == true -> "안경"
        nativeOk == false -> "없음"
        else -> "확인 전"
    }

    private fun useCloud() = cloud != null && (preferCloud || nativeOk == false)

    /** @param done 다 말했을 때(또는 말할 수 없을 때) 한 번. 다른 스레드에서 부를 수 있습니다. */
    fun say(text: String, lang: Locale = Locale.KOREAN, cut: Boolean = true, done: (() -> Unit)? = null) {
        if (text.isBlank()) { done?.invoke(); return }
        after = done
        if (useCloud()) { cloudSay(text, cut); return }
        // 목소리를 켜지 못했고 맡길 곳도 없으면 말하지 못합니다.
        if (!ready && tts != null && !starting) { val a = after; after = null; a?.invoke(); return }
        if (!ready) {
            waiting = Triple(if (cut || waiting == null) text else waiting!!.first + " " + text, lang, true)
            boot(lang)
            return
        }
        speak(text, lang, cut)
    }

    /** 안경 목소리를 켜 봅니다. 켜지면 그 말을 할 수 있는지 보고, 못 하면 [cloud] 로 돌립니다. */
    private fun boot(lang: Locale) {
        if (starting || tts != null) return
        starting = true
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ui.post {
                starting = false
                ready = status == TextToSpeech.SUCCESS
                nativeOk = ready && try { (tts?.isLanguageAvailable(lang) ?: -2) >= TextToSpeech.LANG_AVAILABLE } catch (e: Exception) { false }
                if (ready) listen()
                val w = waiting; waiting = null
                when {
                    w == null -> {}
                    useCloud() -> cloudSay(w.first, true)
                    ready -> speak(w.first, w.second, true)  // 그 말의 목소리가 없다고 해도 한 번은 해 봅니다(맡길 곳이 없을 때)
                    else -> { val a = after; after = null; a?.invoke() }
                }
            }
        }
    }

    /** 미리 켜 둡니다(첫 답이 늦지 않게, 그리고 연결 점검에서 [where] 를 알 수 있게). */
    fun warm(lang: Locale = Locale.KOREAN) { if (tts == null) boot(lang) }

    private fun listen() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { val t = synchronized(texts) { texts[id] } ?: return; ui.post { onPiece?.invoke(t) } }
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
            synchronized(texts) { if (texts.size > 40) texts.clear(); texts[id] = text }
            if (t.speak(text, if (cut) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, p, id) != TextToSpeech.SUCCESS) finish(id)
        } catch (e: Exception) { val a = after; after = null; a?.invoke() }
    }

    // ---- 서버 목소리 ----

    private class Piece(val gen: Int, val text: String) { var mp3: ByteArray? = null; var back = false }
    private val queue = ArrayDeque<Piece>()
    private var player: MediaPlayer? = null
    private var gen = 0
    private var file = 0

    private fun cloudSay(text: String, cut: Boolean) {
        val c = cloud ?: run { val a = after; after = null; a?.invoke(); return }
        if (cut) cloudStop()
        val p = Piece(gen, text)
        queue.addLast(p)
        c.speak(text) { mp3 -> ui.post { if (p.gen == gen) { p.mp3 = mp3; p.back = true; pump() } } }
    }

    /** 앞에서부터 받아 둔 소리를 틉니다. 다 틀었으면 [after]. */
    private fun pump() {
        if (player != null) return
        while (queue.isNotEmpty() && queue.first().back && queue.first().mp3 == null) queue.removeFirst()
        if (queue.isEmpty()) { val a = after; after = null; a?.invoke(); return }
        val p = queue.first()
        if (!p.back) return
        queue.removeFirst()
        onPiece?.invoke(p.text)
        play(p.mp3!!)
    }

    private fun play(mp3: ByteArray) {
        try {
            val f = File(ctx.cacheDir, "say${(file++) % 2}.mp3").apply { writeBytes(mp3) }
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.path)
            mp.setVolume(volume.coerceIn(0.05f, 1f), volume.coerceIn(0.05f, 1f))
            mp.setOnCompletionListener { done(it) }
            mp.setOnErrorListener { m, _, _ -> done(m); true }
            mp.prepare()
            player = mp
            mp.start()
        } catch (e: Exception) { player?.let { try { it.release() } catch (x: Exception) {} }; player = null; ui.post { pump() } }
    }

    private fun done(mp: MediaPlayer) {
        if (player !== mp) { try { mp.release() } catch (e: Exception) {}; return }
        try { mp.release() } catch (e: Exception) {}
        player = null
        pump()
    }

    private fun cloudStop() {
        gen++
        queue.clear()
        player?.let { try { it.stop() } catch (e: Exception) {}; try { it.release() } catch (e: Exception) {} }
        player = null
    }

    /** 지금 말하고 있거나 할 말이 줄 서 있는지. */
    val speaking: Boolean get() = player != null || queue.isNotEmpty() || waiting != null || try { tts?.isSpeaking == true } catch (e: Exception) { false }

    /** 지금 하는 말(줄 서 있는 말까지)이 다 끝나면 [done]. 말하고 있지 않으면 바로. */
    fun then(done: () -> Unit) {
        if (player != null || queue.isNotEmpty()) { after = done; return }
        val t = tts
        val busy = try { (t != null && t.isSpeaking) || waiting != null } catch (e: Exception) { false }
        if (!busy || (lastId.isEmpty() && waiting == null)) { done(); return }
        after = done
    }

    /** 말을 멈춥니다. 기다리던 [say] 의 done 은 부르지 않습니다. */
    fun hush() { after = null; waiting = null; cloudStop(); try { tts?.stop() } catch (e: Exception) {} }

    fun shut() {
        cloudStop()
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        tts = null; ready = false; waiting = null; after = null
    }
}
