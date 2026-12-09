package com.glim.kit

import android.content.Context
import android.media.MediaRecorder
import kotlin.math.log10
import kotlin.math.max

/**
 * 마이크 맞추기. 안경이 다른 앱에 주는 소리는 마이크 자리·잡음 제거·채널에 따라 크기와 또렷함이 크게 다릅니다.
 * 사용자가 숫자를 세는 동안 방법마다 잠깐씩 들어 보고, 말소리가 가장 크고 잡음과 잘 갈리는 것을 골라 둡니다.
 * 고른 것은 그 앱의 받아 적기([Ears])가 씁니다.
 */
object MicTune {

    /** 시험해 볼 방법들. 앞쪽일수록 흔히 좋은 것. */
    val WAYS = listOf(
        Mic.Way(MediaRecorder.AudioSource.VOICE_COMMUNICATION, fx = true),
        Mic.Way(MediaRecorder.AudioSource.VOICE_RECOGNITION, fx = true),
        Mic.Way(MediaRecorder.AudioSource.VOICE_RECOGNITION),
        Mic.Way(MediaRecorder.AudioSource.MIC, fx = true),
        Mic.Way(MediaRecorder.AudioSource.MIC),
        Mic.Way(MediaRecorder.AudioSource.MIC, stereo = true),
        Mic.Way(MediaRecorder.AudioSource.CAMCORDER, stereo = true),
        Mic.Way(MediaRecorder.AudioSource.UNPROCESSED),
    )

    const val LISTEN_MS = 1800L

    fun saved(ctx: Context): Mic.Way? = try {
        Mic.Way.parse(ctx.getSharedPreferences("glim.mic", Context.MODE_PRIVATE).getString("way", null))
    } catch (_: Throwable) { null }

    fun save(ctx: Context, w: Mic.Way?) {
        try {
            val e = ctx.getSharedPreferences("glim.mic", Context.MODE_PRIVATE).edit()
            if (w == null) e.remove("way") else e.putString("way", w.code())
            e.apply()
        } catch (_: Throwable) {}
    }

    /** 한 방법의 결과. level·noise 는 dBFS(0 이 가장 큼), snr 는 그 차이. */
    data class Score(val way: Mic.Way, val ok: Boolean, val level: Double, val noise: Double) {
        val snr get() = level - noise
        /** 말소리 크기와 잡음과의 차이를 함께 봅니다. 너무 작은 것은 깎습니다. */
        val points get() = if (!ok) -999.0 else level + 0.8 * snr - (if (level < -50) 20.0 else 0.0)
        val line get() = if (!ok) "✗ ${way.name} · 열리지 않음" else "${way.name} · 말 ${"%.0f".format(level)}dB · 잡음과 ${"%.0f".format(snr)}dB"
    }

    /** 128ms 토막의 소리 크기(RMS)들에서: 큰 쪽 10% 를 말소리로, 작은 쪽 20% 를 잡음으로. 안드로이드 없이 시험됩니다. */
    fun score(way: Mic.Way, rms: List<Double>): Score {
        if (rms.size < 4) return Score(way, false, -99.0, -99.0)
        val s = rms.sorted()
        val hi = s[(s.size * 0.9).toInt().coerceAtMost(s.size - 1)]
        val lo = s[(s.size * 0.2).toInt()]
        fun db(v: Double) = 20 * log10(max(v, 1.0) / 32768.0)
        return Score(way, true, db(hi), db(lo))
    }

    fun best(scores: List<Score>): Score? = scores.filter { it.ok }.maxByOrNull { it.points }
}
