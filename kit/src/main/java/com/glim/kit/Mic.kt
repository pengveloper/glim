package com.glim.kit

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * 마이크의 날소리. 받아 적기가 아니라 소리 자체를 보는 앱(조율, 소리 알림)이 씁니다.
 * 소리는 어디에도 적지 않고, 넘겨받은 쪽이 그 자리에서 셈만 하고 버립니다.
 */
class Mic(private val rate: Int = 16000, private val frame: Int = 2048) {

    @Volatile private var on = false
    private var thread: Thread? = null

    /**
     * @param raw 소리 다듬기(잡음 제거·자동 음량)를 끈 소리를 달라고 합니다. 음높이를 잴 때.
     * @param got 한 토막씩. 마이크 스레드에서 불립니다. 배열은 다음 토막에 다시 쓰이니 들고 있지 마세요.
     * @return 마이크를 열었으면 true. 권한이 없으면 false.
     */
    fun start(raw: Boolean = false, got: (ShortArray, Int) -> Unit): Boolean =
        startFrom(if (raw) listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            else listOf(MediaRecorder.AudioSource.MIC), got)

    /** 말 받아 적기용으로 고른 마이크 자리들. 앞에서부터 열어 봅니다. 기기에 따라 어느 자리는 소리가 0 만 옵니다. */
    val speechSources = listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION,
        MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.CAMCORDER)

    /**
     * 마이크를 여는 방법 하나. @param src 마이크 자리(MediaRecorder.AudioSource), @param stereo 두 채널로 받아 더함,
     * @param fx 기기의 잡음 제거·자동 음량을 붙임. 안경마다 어느 조합이 말소리를 크고 또렷하게 주는지 다릅니다([MicTune]).
     */
    data class Way(val src: Int, val stereo: Boolean = false, val fx: Boolean = false) {
        val name: String get() = srcName(src) + (if (fx) "+잡음제거" else "") + (if (stereo) "+두채널" else "")
        fun code() = "$src,${if (stereo) 1 else 0},${if (fx) 1 else 0}"
        companion object {
            fun parse(s: String?): Way? {
                val p = s?.split(',') ?: return null
                if (p.size != 3) return null
                return Way(p[0].toIntOrNull() ?: return null, p[1] == "1", p[2] == "1")
            }
            fun srcName(src: Int) = when (src) {
                MediaRecorder.AudioSource.MIC -> "기본"
                MediaRecorder.AudioSource.VOICE_RECOGNITION -> "받아적기용"
                MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "통화용"
                MediaRecorder.AudioSource.CAMCORDER -> "영상용"
                MediaRecorder.AudioSource.UNPROCESSED -> "날소리"
                MediaRecorder.AudioSource.DEFAULT -> "기기 기본"
                else -> "자리 $src"
            }
        }
    }

    private val effects = ArrayList<android.media.audiofx.AudioEffect>()

    /** 정한 방법으로 엽니다. 두 채널이면 한 채널로 더해서 넘깁니다. */
    @Suppress("MissingPermission")
    fun startWay(way: Way, got: (ShortArray, Int) -> Unit): Boolean {
        stop()
        val ch = if (way.stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val min = AudioRecord.getMinBufferSize(rate, ch, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val r = try { AudioRecord(way.src, rate, ch, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, frame * 8)) } catch (e: Exception) { null }
        if (r == null || r.state != AudioRecord.STATE_INITIALIZED) { try { r?.release() } catch (_: Exception) {}; return false }
        if (way.fx) attach(r.audioSessionId)
        try { r.startRecording() } catch (e: Exception) { r.release(); release(); return false }
        on = true
        val n2 = if (way.stereo) frame * 2 else frame
        thread = Thread({
            val raw = ShortArray(n2)
            val mono = ShortArray(frame)
            try {
                while (on) {
                    var n = 0
                    while (on && n < n2) { val k = r.read(raw, n, n2 - n); if (k <= 0) break; n += k }
                    if (!on || n != n2) continue
                    if (way.stereo) {
                        for (i in 0 until frame) mono[i] = (raw[2 * i] + raw[2 * i + 1]).coerceIn(-32767, 32767).toShort()
                        got(mono, rate)
                    } else got(raw, rate)
                }
            } catch (e: Exception) {
            } finally {
                try { r.stop() } catch (e: Exception) {}
                try { r.release() } catch (e: Exception) {}
                release()
            }
        }, "glim-mic").apply { isDaemon = true; start() }
        return true
    }

    private fun attach(session: Int) {
        try { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(session)?.let { it.enabled = true; effects.add(it) } } catch (_: Throwable) {}
        try { if (android.media.audiofx.AutomaticGainControl.isAvailable()) android.media.audiofx.AutomaticGainControl.create(session)?.let { it.enabled = true; effects.add(it) } } catch (_: Throwable) {}
        try { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(session)?.let { it.enabled = true; effects.add(it) } } catch (_: Throwable) {}
    }

    private fun release() { for (e in effects) try { e.release() } catch (_: Throwable) {}; effects.clear() }

    /** 정해 준 자리들에서 처음 열리는 것으로. */
    @Suppress("MissingPermission")
    fun startFrom(sources: List<Int>, got: (ShortArray, Int) -> Unit): Boolean {
        stop()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        var rec: AudioRecord? = null
        for (src in sources) {
            val r = try {
                AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, frame * 4))
            } catch (e: Exception) { null }
            if (r != null && r.state == AudioRecord.STATE_INITIALIZED) { rec = r; break }
            try { r?.release() } catch (e: Exception) {}
        }
        val r = rec ?: return false
        try { r.startRecording() } catch (e: Exception) { r.release(); return false }
        on = true
        thread = Thread({
            val buf = ShortArray(frame)
            try {
                while (on) {
                    var n = 0
                    while (on && n < frame) {
                        val k = r.read(buf, n, frame - n)
                        if (k <= 0) break
                        n += k
                    }
                    if (on && n == frame) got(buf, rate)
                }
            } catch (e: Exception) {
            } finally {
                try { r.stop() } catch (e: Exception) {}
                try { r.release() } catch (e: Exception) {}
            }
        }, "glim-mic").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        on = false
        thread = null
    }
}
