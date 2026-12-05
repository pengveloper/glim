package com.glim.height

import kotlin.math.abs
import kotlin.math.tan

/**
 * 고개 각도 둘로 높이를 잽니다.
 *
 * 눈높이를 알면, 바닥의 한 점을 내려다보는 각도가 곧 거기까지의 거리입니다.
 * 그 자리에서 꼭대기를 올려다보는 각도가 높이입니다. 측량사가 쓰는 방법 그대로인데,
 * 안경은 눈에 붙어 있어서 "보는 각도" 를 따로 겨눌 필요가 없습니다.
 *
 *     거리 = 눈높이 ÷ tan(내려다본 각)
 *     높이 = 눈높이 + 거리 × tan(올려다본 각)
 */
object Tall {

    /** 키에서 눈까지. 어른 평균으로 11cm 쯤 됩니다. */
    const val EYE_DROP = 11
    const val HEIGHT_DEFAULT = 170

    data class Result(val distance: Double, val height: Double, val margin: Double)

    private fun t(deg: Double) = tan(Math.toRadians(deg))

    /** 바닥의 한 점을 볼 때 거기까지의 거리(m). 충분히 내려다보지 않았으면 null. */
    fun distance(eye: Double, base: Double): Double? {
        if (base > -2.0 || base < -89.0) return null
        val d = eye / t(-base)
        return if (d > 200.0) null else d
    }

    /**
     * @param eye 눈높이(m). @param base 밑동을 볼 때의 각(아래가 −). @param top 꼭대기를 볼 때의 각.
     * @return 잴 수 없으면 null — [why] 가 까닭을 말해 줍니다.
     */
    fun measure(eye: Double, base: Double, top: Double): Result? {
        val d = distance(eye, base) ?: return null
        if (top <= base + 1.0 || top > 80.0) return null
        val h = eye + d * t(top)
        if (h <= 0.0 || h > 400.0) return null
        // 고개 각도는 1도쯤 흔들립니다. 그만큼 틀렸을 때 높이가 얼마나 달라지는지가 오차입니다.
        var worst = 0.0
        for (db in listOf(-1.0, 1.0)) for (dt in listOf(-1.0, 1.0)) {
            val b = (base + db).coerceIn(-89.0, -0.5)
            val alt = eye + eye / t(-b) * t((top + dt).coerceAtMost(85.0))
            worst = maxOf(worst, abs(alt - h))
        }
        return Result(d, h, worst)
    }

    fun why(eye: Double, base: Double, top: Double): String = when {
        base > -2.0 -> "밑동이 너무 멉니다. 바닥에 닿는 자리를 내려다봐야 거리를 알 수 있습니다"
        distance(eye, base) == null -> "너무 멉니다. 조금 다가가 주세요"
        top <= base + 1.0 -> "꼭대기가 밑동보다 위에 있어야 합니다"
        top > 80.0 -> "너무 가깝습니다. 몇 걸음 물러나 주세요"
        else -> "잴 수 없습니다. 다시 해 주세요"
    }

    /** 사람이 읽는 길이. 1m 아래는 cm 로. */
    fun say(m: Double): String = when {
        m < 1.0 -> "${Math.round(m * 100)}cm"
        m < 10.0 -> "%.2fm".format(m)
        m < 100.0 -> "%.1fm".format(m)
        else -> "${Math.round(m)}m"
    }

    /** 오차가 높이에 견주어 얼마나 큰지에 따라 한마디. */
    fun trust(r: Result): String {
        val part = r.margin / r.height
        return when {
            part < 0.05 -> "±${say(r.margin)}"
            part < 0.15 -> "±${say(r.margin)} · 조금 물러나면 더 정확합니다"
            else -> "±${say(r.margin)} · 어림값입니다"
        }
    }

    /** 몇 층쯤인지. 한 층을 3m 로 봅니다. */
    fun floors(m: Double): String = if (m < 4.5) "" else "${Math.round(m / 3.0)}층쯤"

    fun eye(heightCm: Int): Double = (heightCm - EYE_DROP) / 100.0
}
