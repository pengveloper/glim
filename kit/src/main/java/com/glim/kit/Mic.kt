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
