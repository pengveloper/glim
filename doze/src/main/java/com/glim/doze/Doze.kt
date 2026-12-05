package com.glim.doze

import kotlin.math.abs

/**
 * 꾸벅 — 졸아서 고개가 떨어지는 것을 알아챕니다.
 *
 * 졸 때의 고개는 특유의 모양으로 움직입니다. 힘이 풀려 **천천히** 떨어졌다가(1~3초),
 * 놀라서 **홱** 들립니다. 책을 보려고 숙이는 것과는 다릅니다 — 그건 숙인 채 머뭅니다.
 * 그리고 졸기 직전에는 머리가 거의 움직이지 않습니다.
 *
 * 그래서 둘을 봅니다.
 *  - 꾸벅: 조용하던 머리가 12도 넘게 떨어졌다가 일 초 안에 8도 넘게 들림.
 *  - 축 처짐: 평소보다 25도 넘게 숙인 채 20초 동안 거의 움직이지 않음.
 *
 * 공부하거나 밤새 일할 때를 위한 것입니다. 운전 중 안전장치로 쓰지 마세요.
 */
object Doze {

    const val DROP = 12.0
    const val SNAP = 8.0
    const val SNAP_MS = 1200L
    const val DROP_MS = 4000L
    const val SLUMP = 25.0
    const val SLUMP_MS = 20_000L
    /** 알린 뒤 이만큼은 다시 알리지 않습니다. */
    const val REST_MS = 6000L

    enum class Alarm { NOD, SLUMP }

    data class State(
        val at: Long = 0,
        /** 평소 자세. 천천히 따라갑니다. */
        val base: Double = Double.NaN,
        /** 떨어지기 시작한 때와 그때의 각도. */
        val fallAt: Long = 0, val fallFrom: Double = 0.0,
        /** 가장 낮았던 각도와 그때. */
        val low: Double = 0.0, val lowAt: Long = 0,
        val stillSince: Long = 0, val last: Double = 0.0,
        val rest: Long = 0,
        val nods: Int = 0, val slumps: Int = 0,
        val watched: Long = 0,
    )

    fun feed(st: State, pitch: Double, now: Long): Pair<State, Alarm?> {
        if (st.base.isNaN() || now - st.at > 2000 || now < st.at) {
            return State(at = now, base = pitch, last = pitch, stillSince = now, low = pitch, lowAt = now,
                nods = st.nods, slumps = st.slumps, watched = st.watched) to null
        }
        val dt = now - st.at
        val moved = abs(pitch - st.last) * 1000.0 / dt.coerceAtLeast(1)
        var s = st.copy(at = now, last = pitch, watched = st.watched + dt,
            stillSince = if (moved > 6.0) now else st.stillSince)
        val below = s.base - pitch

        // 떨어지는 중인지: 기준보다 4도 넘게 내려가면 재기 시작합니다.
        if (s.fallAt == 0L) {
            if (below > 4.0) s = s.copy(fallAt = now, fallFrom = s.base, low = pitch, lowAt = now)
        } else {
            if (pitch < s.low) s = s.copy(low = pitch, lowAt = now)
            val fell = s.fallFrom - s.low
            val rose = pitch - s.low
            val took = s.lowAt - s.fallAt
            if (now >= s.rest && fell >= DROP && rose >= SNAP && now - s.lowAt <= SNAP_MS && took in 300..DROP_MS) {
                return s.copy(fallAt = 0, rest = now + REST_MS, nods = s.nods + 1) to Alarm.NOD
            }
            // 돌아왔거나 너무 오래 걸렸으면 그건 꾸벅이 아닙니다.
            if (below < 3.0 || now - s.fallAt > DROP_MS + SNAP_MS + 1500) s = s.copy(fallAt = 0)
        }

        if (now >= s.rest && below >= SLUMP && now - s.stillSince >= SLUMP_MS) {
            return s.copy(rest = now + REST_MS, stillSince = now, slumps = s.slumps + 1) to Alarm.SLUMP
        }

        // 기준은 고개가 떨어져 있지 않을 때만 천천히 옮깁니다. 숙인 자세를 평소로 배우지 않게.
        if (s.fallAt == 0L && abs(below) < 8.0) s = s.copy(base = s.base + (pitch - s.base) * (dt / 4000.0).coerceAtMost(1.0))
        return s to null
    }

    fun say(a: Alarm): String = when (a) {
        Alarm.NOD -> "꾸벅했습니다. 일어나서 물 한 잔 드세요"
        Alarm.SLUMP -> "고개가 떨어진 채 움직임이 없습니다. 일어나세요"
    }

    /** 졸음이 얼마나 쌓였는지 한마디. 최근 횟수로. */
    fun mood(recent: Int): String = when {
        recent == 0 -> "또렷함"
        recent <= 2 -> "졸음이 옵니다"
        else -> "쉬어야 합니다. 15분만 눈을 붙이세요"
    }
}
