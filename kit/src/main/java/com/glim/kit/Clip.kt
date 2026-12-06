package com.glim.kit

import kotlin.math.sqrt

/**
 * 받아 적기가 없는 안경을 위한 녹음 다루기. 말이 시작되고 끝나는 때를 소리 크기로 가리고(VAD),
 * 모은 소리를 WAV 로 꾸립니다. 안드로이드 없이 시험할 수 있게 순수 함수로만 둡니다.
 */
object Clip {

    fun rms(buf: ShortArray, n: Int = buf.size): Double {
        if (n <= 0) return 0.0
        var s = 0.0
        for (i in 0 until n) { val v = buf[i].toDouble(); s += v * v }
        return sqrt(s / n)
    }

    /**
     * 말의 시작과 끝. 처음 잠깐 동안 둘레의 잡음 크기를 재고, 그보다 뚜렷이 큰 소리가 이어지면 말이 시작된 것으로,
     * 말한 뒤 조용함이 [silenceMs] 이어지면 끝난 것으로 봅니다. 아무 말도 없이 [waitMs] 지나면 조용히 끝냅니다.
     */
    class Vad(
        private val silenceMs: Long = 1100, private val waitMs: Long = 7000, private val maxMs: Long = 20000,
        private val minSpeechMs: Long = 250,
    ) {
        enum class State { WAIT, SPEECH, DONE, EMPTY }
        var state = State.WAIT; private set
        private var floor = -1.0
        private var t = 0L
        private var loudFor = 0L
        private var quietFor = 0L
        private var spoke = 0L

        /** @param level 이 토막의 크기(rms), @param ms 이 토막의 길이. */
        fun feed(level: Double, ms: Long): State {
            if (state == State.DONE || state == State.EMPTY) return state
            t += ms
            if (floor < 0) floor = level
            val loud = level > maxOf(floor * 2.6, floor + 350.0)
            if (!loud) floor = floor * 0.95 + level * 0.05
            when (state) {
                State.WAIT -> {
                    loudFor = if (loud) loudFor + ms else 0
                    if (loudFor >= minSpeechMs) { state = State.SPEECH; spoke = loudFor; quietFor = 0 }
                    else if (t >= waitMs) state = State.EMPTY
                }
                State.SPEECH -> {
                    if (loud) { quietFor = 0; spoke += ms } else quietFor += ms
                    if (quietFor >= silenceMs) state = State.DONE
                }
                else -> {}
            }
            if (t >= maxMs && state == State.SPEECH) state = State.DONE
            if (t >= maxMs && state == State.WAIT) state = State.EMPTY
            return state
        }
        fun level01(level: Double): Float = ((level - floor) / 3000.0).coerceIn(0.0, 1.0).toFloat()
    }

    /** 16비트 단음 PCM 을 WAV 로. */
    fun wav(pcm: ShortArray, n: Int, rate: Int): ByteArray {
        val data = n * 2
        val out = ByteArray(44 + data)
        fun str(at: Int, s: String) { for (i in s.indices) out[at + i] = s[i].code.toByte() }
        fun i32(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte(); out[at + 2] = (v shr 16).toByte(); out[at + 3] = (v shr 24).toByte() }
        fun i16(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte() }
        str(0, "RIFF"); i32(4, 36 + data); str(8, "WAVE"); str(12, "fmt "); i32(16, 16); i16(20, 1); i16(22, 1)
        i32(24, rate); i32(28, rate * 2); i16(32, 2); i16(34, 16); str(36, "data"); i32(40, data)
        for (i in 0 until n) { val v = pcm[i].toInt(); out[44 + i * 2] = v.toByte(); out[45 + i * 2] = (v shr 8).toByte() }
        return out
    }

    /** OpenAI 꼴 받아 적기 주소. 대화 주소에서 끌어냅니다. */
    fun transcribeUrl(chatUrl: String): String = chatUrl.trimEnd('/').removeSuffix("/chat/completions") + "/audio/transcriptions"

    /** multipart 본문. @return (경계, 본문) */
    fun multipart(wav: ByteArray, model: String, lang: String, boundary: String = "glim" + System.nanoTime()): Pair<String, ByteArray> {
        val o = java.io.ByteArrayOutputStream()
        fun w(s: String) = o.write(s.toByteArray(Charsets.UTF_8))
        fun field(name: String, v: String) { w("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$v\r\n") }
        field("model", model)
        if (lang.isNotBlank()) field("language", lang.substringBefore('-'))
        field("response_format", "json")
        w("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"say.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
        o.write(wav); w("\r\n--$boundary--\r\n")
        return boundary to o.toByteArray()
    }
}
