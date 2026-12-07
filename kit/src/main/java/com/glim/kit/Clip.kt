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
     * 말의 시작과 끝. 둘레의 잡음 크기(바닥)를 재고, 그보다 뚜렷이 큰 소리가 이어지면 말이 시작된 것으로,
     * 말한 뒤 조용함이 [silenceMs] 이어지면 끝난 것으로 봅니다. 아무 말도 없이 [waitMs] 지나면 끝냅니다.
     *
     * 마이크마다 크기가 크게 달라서(어떤 안경은 말소리가 300 도 안 됩니다) 정해 둔 크기 대신 바닥과의 비로 봅니다.
     * 바닥은 조용해지면 빨리 내려가고, 시끄러워지면 아주 천천히 올라갑니다. 말하는 동안에는 올리지 않습니다.
     */
    class Vad(
        private val silenceMs: Long = 1100, private val waitMs: Long = 8000, private val maxMs: Long = 20000,
        private val minSpeechMs: Long = 200,
    ) {
        enum class State { WAIT, SPEECH, DONE, EMPTY }
        var state = State.WAIT; private set
        var floor = -1.0; private set
        /** 들은 동안 가장 큰 소리와 0 만 온 토막 수. 안 들릴 때 까닭을 찾는 데 씁니다. */
        var peak = 0.0; private set
        var zeros = 0; private set
        var frames = 0; private set
        private var t = 0L
        private var loudFor = 0L
        private var quietFor = 0L

        fun threshold(): Double = maxOf(floor * 2.0, floor + 60.0, 90.0)

        /** @param level 이 토막의 크기(rms), @param ms 이 토막의 길이. */
        fun feed(level: Double, ms: Long): State {
            if (state == State.DONE || state == State.EMPTY) return state
            t += ms; frames++
            if (level > peak) peak = level
            if (level < 0.5) zeros++
            if (floor < 0) floor = level
            val loud = level > threshold()
            if (level < floor) floor = floor * 0.7 + level * 0.3
            else if (!loud && state != State.SPEECH) floor = floor * 0.99 + level * 0.01
            when (state) {
                State.WAIT -> {
                    loudFor = if (loud) loudFor + ms else 0
                    if (loudFor >= minSpeechMs) { state = State.SPEECH; quietFor = 0 }
                    else if (t >= waitMs) state = State.EMPTY
                }
                State.SPEECH -> {
                    if (loud) quietFor = 0 else quietFor += ms
                    if (quietFor >= silenceMs) state = State.DONE
                }
                else -> {}
            }
            if (t >= maxMs && state == State.SPEECH) state = State.DONE
            if (t >= maxMs && state == State.WAIT) state = State.EMPTY
            return state
        }

        /** 말로 치지는 못했어도 무언가 소리가 있었는가(그러면 받아 적기에 한 번 맡겨 봅니다). */
        fun hadSound(): Boolean = peak > maxOf(floor * 1.6, floor + 30.0)

        /** 화면에 보일 크기 0..1 (바닥 대비, 로그 눈금). */
        fun level01(level: Double): Float {
            val f = maxOf(floor, 1.0)
            return (kotlin.math.ln((level + 1) / (f + 1)) / kotlin.math.ln(12.0)).coerceIn(0.0, 1.0).toFloat()
        }

        fun stats(): String = "peak=${peak.toInt()} floor=${floor.toInt()} zeros=$zeros/$frames"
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
