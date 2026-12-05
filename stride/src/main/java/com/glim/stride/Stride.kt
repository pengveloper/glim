package com.glim.stride

import kotlin.math.PI
import kotlin.math.abs

/**
 * 달리기 폼 — 머리로 재는 발걸음.
 *
 * 달릴 때 머리는 발을 디딜 때마다 위아래로 한 번씩 튑니다. 그 튐에서 셋이 나옵니다.
 *
 *  - **케이던스**(분당 걸음): 튐의 빠르기. 170~180 쯤이 무릎에 덜 무리가 간다고 합니다.
 *  - **위아래 튐**(cm): 튐의 크기. 클수록 앞으로 갈 힘을 위로 버리는 것입니다.
 *    한 걸음을 사인 꼴로 보면 폭 = 가속 폭 ÷ (2π × 걸음 빠르기)² 입니다.
 *  - **좌우 고름**: 왼발 걸음과 오른발 걸음의 길이 차. 한쪽을 아끼면 벌어집니다.
 *
 * 손목시계는 팔 흔들림으로 어림하지만, 머리는 몸통에 붙어 있어 몸의 튐을 그대로 받습니다.
 */
object Stride {

    /** 걸음으로 보는 가장 작은 힘(m/s²). 걷기는 2쯤, 달리기는 8 넘게 나옵니다. */
    const val MIN_PUSH = 1.5
    const val MIN_GAP = 220L
    const val MAX_GAP = 1500L
    const val RUN_SPM = 140

    data class Step(val at: Long, val push: Double)

    data class State(
        val at: Long = 0,
        val smooth: Double = 0.0,
        /** 지금 넘고 있는 봉우리. */
        val up: Boolean = false, val peak: Double = 0.0, val peakAt: Long = 0,
        val trough: Double = 0.0,
        val steps: List<Step> = emptyList(),
        val total: Int = 0,
        /** 최근 걸음들의 가속 폭(봉우리−골). */
        val swings: List<Double> = emptyList(),
    )

    /** @param lift 위아래로 밀리는 힘(m/s², 중력을 뺀 것). @return 새 상태와, 방금 한 걸음을 디뎠는지. */
    fun feed(st: State, lift: Double, now: Long): Pair<State, Boolean> {
        if (st.at == 0L || now - st.at > 1000 || now < st.at) return State(at = now, smooth = lift, total = st.total) to false
        val dt = now - st.at
        val x = st.smooth + (lift - st.smooth) * (dt / 50.0).coerceAtMost(1.0)
        var s = st.copy(at = now, smooth = x)
        if (!s.up) {
            s = s.copy(trough = minOf(s.trough, x))
            if (x >= MIN_PUSH) s = s.copy(up = true, peak = x, peakAt = now)
            return s to false
        }
        if (x > s.peak) return s.copy(peak = x, peakAt = now) to false
        // 봉우리에서 충분히 내려왔으면 그 봉우리가 한 걸음입니다.
        if (x > s.peak * 0.4 && x > 0.5) return s to false
        val last = s.steps.lastOrNull()
        val done = s.copy(up = false, trough = x)
        if (last != null && s.peakAt - last.at < MIN_GAP) return done to false
        val steps = (s.steps.filter { s.peakAt - it.at <= 8000 } + Step(s.peakAt, s.peak)).takeLast(24)
        return done.copy(steps = steps, total = s.total + 1, swings = (s.swings + (s.peak - s.trough)).takeLast(12)) to true
    }

    private fun gaps(st: State): List<Long> =
        st.steps.zipWithNext { a, b -> b.at - a.at }.filter { it in MIN_GAP..MAX_GAP }

    /** 분당 걸음. 걸음이 넷은 있어야 믿습니다. */
    fun cadence(st: State): Int {
        val g = gaps(st).takeLast(10)
        if (g.size < 3) return 0
        return Math.round(60_000.0 / g.sorted()[g.size / 2]).toInt()
    }

    /** 위아래로 튀는 폭(cm). 봉우리에서 골까지. */
    fun bounce(st: State): Double {
        val spm = cadence(st)
        if (spm == 0 || st.swings.size < 3) return 0.0
        val f = spm / 60.0
        val accel = st.swings.takeLast(8).average()
        return accel / ((2 * PI * f) * (2 * PI * f)) * 100.0
    }

    /** 좌우 걸음 길이의 차(%). 홀수 번째와 짝수 번째 간격을 견줍니다. 0 이 고른 것. */
    fun uneven(st: State): Int {
        val g = gaps(st).takeLast(12)
        if (g.size < 6) return 0
        val a = g.filterIndexed { i, _ -> i % 2 == 0 }.average()
        val b = g.filterIndexed { i, _ -> i % 2 == 1 }.average()
        return Math.round(abs(a - b) / ((a + b) / 2) * 100).toInt()
    }

    fun running(st: State): Boolean = cadence(st) >= RUN_SPM

    /** 지금 발걸음에 대한 한마디. 가장 고칠 만한 것 하나만. */
    fun coach(st: State, goal: Int): String {
        val spm = cadence(st)
        val b = bounce(st)
        return when {
            spm == 0 -> "걷거나 달리면 잽니다"
            !running(st) -> "걷는 중 · 분당 ${spm}걸음"
            uneven(st) >= 8 -> "좌우 걸음이 ${uneven(st)}% 다릅니다. 한쪽을 아끼고 있지 않은지 보세요"
            b > 10.0 -> "위로 %.0fcm 튑니다. 보폭을 줄이고 발을 몸 아래에 디뎌 보세요".format(b)
            spm < goal - 8 -> "걸음을 더 잘게. 목표 ${goal}보다 ${goal - spm} 느립니다"
            spm > goal + 12 -> "걸음이 목표보다 빠릅니다. 편하면 그대로 좋습니다"
            else -> "좋습니다. 이대로"
        }
    }

    /** 박자를 맞춰 줄 때 걸음 사이(ms). */
    fun beat(goal: Int): Long = 60_000L / goal.coerceIn(120, 220)
}
