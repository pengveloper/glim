package com.glim.neck

import kotlin.math.abs

/**
 * 거북목 — 고개를 얼마나 오래 숙이고 있는지.
 *
 * 머리는 5kg 쯤 됩니다. 앞으로 숙일수록 목이 받는 힘이 커져서, 30도면 18kg,
 * 60도면 27kg 이 됩니다(Hansraj, 2014). 휴대폰이나 책을 볼 때 우리는 그 자세로
 * 몇십 분을 있습니다. 문제는 숙이는 것 자체가 아니라 **오래** 숙이는 것입니다.
 *
 * 그래서 각도가 아니라 이어진 시간을 봅니다. 잠깐 고개를 든 것은 쉰 것으로 치지 않고,
 * 십 초 넘게 들어야 끊긴 것으로 봅니다.
 */
object Neck {

    /** 이보다 숙이면 숙인 것으로 봅니다(도). */
    const val DOWN = -20.0
    /** 이만큼 이어서 숙이면 알려 줍니다(ms). */
    const val NUDGE_MS = 3 * 60_000L
    /** 이만큼 들고 있어야 쉰 것으로 칩니다(ms). */
    const val REST_MS = 10_000L
    /** 표본 사이가 이보다 벌어지면 그 사이는 세지 않습니다(앱이 가려져 있던 때). */
    const val GAP_MS = 3_000L

    data class State(
        val at: Long = 0,
        /** 지금 이어서 숙이고 있는 시간. */
        val streak: Long = 0,
        /** 숙인 뒤로 고개를 들고 있는 시간. */
        val up: Long = 0,
        val down: Long = 0,
        val watched: Long = 0,
        val longest: Long = 0,
        val nudges: Int = 0,
        /** 이번 이어짐에서 마지막으로 알린 때의 streak. */
        val told: Long = 0,
    )

    /** @return 새 상태와, 지금 알려야 하는지. */
    fun feed(st: State, pitch: Double, now: Long): Pair<State, Boolean> {
        if (st.at == 0L || now - st.at > GAP_MS || now < st.at) return st.copy(at = now) to false
        val dt = now - st.at
        var s = st.copy(at = now, watched = st.watched + dt)
        if (pitch <= DOWN) {
            s = s.copy(streak = s.streak + dt + (if (s.streak > 0) s.up else 0), up = 0, down = s.down + dt)
        } else if (s.streak > 0) {
            val up = s.up + dt
            s = if (up >= REST_MS) s.copy(streak = 0, up = 0, told = 0) else s.copy(up = up)
        }
        s = s.copy(longest = maxOf(s.longest, s.streak))
        // 처음 한 번, 그 뒤로는 같은 간격마다 다시.
        if (s.streak - s.told >= NUDGE_MS) return s.copy(told = s.streak, nudges = s.nudges + 1) to true
        return s to false
    }

    /** 숙인 각도에서 목이 받는 무게(kg). 0도 5, 15도 12, 30도 18, 45도 22, 60도 27. */
    fun load(pitch: Double): Double {
        val a = (-pitch).coerceIn(0.0, 60.0)
        val xs = doubleArrayOf(0.0, 15.0, 30.0, 45.0, 60.0)
        val ys = doubleArrayOf(5.0, 12.0, 18.0, 22.0, 27.0)
        for (i in 1 until xs.size) if (a <= xs[i]) return ys[i - 1] + (ys[i] - ys[i - 1]) * (a - xs[i - 1]) / (xs[i] - xs[i - 1])
        return 27.0
    }

    /** 본 시간 가운데 숙인 몫(%). */
    fun share(st: State): Int = if (st.watched <= 0) 0 else Math.round(st.down * 100.0 / st.watched).toInt()

    fun span(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 60 -> "${s}초"
            s < 3600 -> "${s / 60}분" + (if (s % 60 >= 1 && s < 600) " ${s % 60}초" else "")
            else -> "${s / 3600}시간 ${(s % 3600) / 60}분"
        }
    }

    fun nudge(st: State): String = "고개를 숙인 지 ${span(st.streak)} 됐습니다. 턱을 당기고 멀리 한 번 보세요"

    fun pose(pitch: Double): String = when {
        pitch <= -45 -> "깊이 숙임"
        pitch <= DOWN -> "숙임"
        abs(pitch) < 8 -> "바른 자세"
        pitch > 20 -> "젖힘"
        else -> "조금 숙임"
    }
}
