package com.glim.level

import kotlin.math.abs
import kotlin.math.tan

/**
 * 수평 — 머리의 기울기가 곧 수평계입니다.
 *
 * 렌즈에 "세상 기준으로 수평인 선" 을 긋습니다. 고개를 기울이면 선은 반대로 돌아
 * 제자리를 지킵니다. 그 선을 액자 윗변이나 선반에 겹쳐 보면 기울었는지 바로 보입니다.
 * 두 손은 액자를 잡고 있으면 됩니다.
 */
object Level {

    /** 이 안이면 수평이라고 봅니다(도). 눈으로 가릴 수 있는 한계쯤입니다. */
    const val FLAT = 0.4

    /** 떨림을 누르는 낮은 통과 거르개. 작게 움직일 땐 더 세게 누릅니다. */
    class Smooth {
        var v = Double.NaN; private set
        fun feed(x: Double): Double {
            v = if (v.isNaN()) x else {
                val d = abs(x - v)
                v + (x - v) * (if (d > 3.0) 0.5 else if (d > 0.8) 0.2 else 0.08)
            }
            return v
        }
    }

    fun flat(deg: Double): Boolean = abs(deg) <= FLAT

    /** 기울기 한마디. roll 은 오른쪽이 내려가면 +. */
    fun say(roll: Double): String = when {
        flat(roll) -> "수평"
        roll > 0 -> "오른쪽이 %.1f° 낮음".format(roll)
        else -> "왼쪽이 %.1f° 낮음".format(-roll)
    }

    /** 1m 에 몇 cm 어긋나는지. 선반을 달 때는 이 숫자가 쓸모 있습니다. */
    fun drop(deg: Double): String {
        val cm = abs(tan(Math.toRadians(deg))) * 100.0
        return if (cm < 0.05) "" else "1m 에 %.1fcm".format(cm)
    }

    /** 경사(비탈길, 경사로). pitch 는 올려다보면 +. */
    fun slope(pitch: Double): String {
        val pct = tan(Math.toRadians(pitch)) * 100.0
        return when {
            abs(pitch) <= FLAT -> "평지"
            pct > 0 -> "오르막 %.1f%%".format(pct)
            else -> "내리막 %.1f%%".format(-pct)
        }
    }

    /** 휠체어 경사로 기준(1:12, 약 4.76도)에 맞는지. */
    fun ramp(pitch: Double): String = when {
        abs(pitch) <= FLAT -> ""
        abs(pitch) <= 4.77 -> "경사로 기준(1/12) 안"
        else -> "경사로 기준(1/12)보다 가파름"
    }

    /** 큰 글자: 도. */
    fun big(deg: Double): String = if (flat(deg)) "0.0°" else "%.1f°".format(abs(deg))
}
