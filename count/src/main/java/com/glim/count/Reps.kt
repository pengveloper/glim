package com.glim.count

import kotlin.math.abs

/**
 * 횟수 — 운동을 세어 줍니다.
 *
 * 스쿼트를 하면 머리가 내려갔다 올라옵니다. 윗몸일으키기를 하면 머리가 크게 끄덕입니다.
 * 줄넘기를 하면 머리가 위아래로 튑니다. 손목시계는 팔이 움직이는 운동만 세지만,
 * 머리는 몸통이 움직이는 운동이면 다 같이 움직입니다.
 *
 * 한 번을 "내려갔다가 돌아옴" 으로 봅니다. 신호가 기준에서 [depth] 넘게 벗어났다가
 * 그 반 안쪽으로 돌아오면 하나입니다. 기준은 가만히 있을 때만 천천히 따라갑니다.
 */
object Reps {

    /**
     * @param byPitch 고개 각도로 세는지(참), 위아래 가속으로 세는지(거짓).
     * @param depth 이만큼 벗어나야 한 번의 절반입니다. 각도는 도, 가속은 m/s².
     * @param minMs 한 번에 걸리는 가장 짧은 시간. 이보다 빠르면 흔들림입니다.
     */
    enum class Kind(val say: String, val byPitch: Boolean, val depth: Double, val minMs: Long, val maxMs: Long) {
        SQUAT("스쿼트", false, 1.6, 900, 6000),
        SITUP("윗몸일으키기", true, 30.0, 1000, 8000),
        PUSHUP("팔굽혀펴기", false, 1.2, 700, 6000),
        ROPE("줄넘기", false, 4.0, 220, 1200),
    }

    data class State(
        val kind: Kind = Kind.SQUAT,
        val count: Int = 0,
        val at: Long = 0,
        val base: Double = Double.NaN,
        /** 0 쉬는 중, 1 벗어난 중. */
        val phase: Int = 0,
        val sign: Int = 0,
        val outAt: Long = 0,
        val lastRep: Long = 0,
        /** 최근 몇 번의 간격(ms). 빠르기를 냅니다. */
        val gaps: List<Long> = emptyList(),
        val smooth: Double = 0.0,
    )

    /**
     * @param v 고개 각도(도) 또는 위아래 가속(m/s², 중력을 뺀 것. 위로 밀리면 +).
     * @return 새 상태와, 방금 하나를 셌는지.
     */
    fun feed(st: State, v: Double, now: Long): Pair<State, Boolean> {
        if (st.base.isNaN() || now - st.at > 1500 || now < st.at) {
            return st.copy(at = now, base = if (st.kind.byPitch) v else 0.0, smooth = v, phase = 0) to false
        }
        val dt = (now - st.at).coerceAtLeast(1)
        // 가속은 떨림이 커서 조금 눌러 줍니다.
        val a = if (st.kind.byPitch) 0.5 else (dt / 120.0).coerceAtMost(1.0)
        val x = st.smooth + (v - st.smooth) * a
        var s = st.copy(at = now, smooth = x)
        val off = x - s.base
        val k = s.kind

        // 한 번은 한쪽으로 나갔다 돌아오는 것입니다. 양쪽을 다 세면 한 번이 두 번이 됩니다.
        // 가속으로 셀 때는 위로 밀리는 쪽(바닥에서 버티고 올라오는 힘)만 봅니다.
        // 각도로 셀 때는 처음 움직인 쪽을 한 번의 시작으로 삼습니다.
        if (s.phase == 0) {
            val lead = if (k.byPitch) s.sign else 1
            val out = if (lead == 0) abs(off) >= k.depth else off * lead >= k.depth
            if (out) return s.copy(phase = 1, sign = if (off > 0) 1 else -1, outAt = now) to false
            // 가만히 있을 때만 기준을 옮깁니다(각도로 셀 때). 가속의 기준은 늘 0 입니다.
            if (k.byPitch && abs(off) < k.depth * 0.3) s = s.copy(base = s.base + off * (dt / 3000.0).coerceAtMost(1.0))
            return s to false
        }
        // 나간 채 너무 오래면 운동이 아니라 자세를 바꾼 것입니다. 거기를 새 기준으로 삼습니다.
        if (now - s.outAt > k.maxMs) {
            return s.copy(phase = 0, base = if (k.byPitch) x else 0.0, sign = if (k.byPitch) 0 else s.sign) to false
        }
        if (off * s.sign >= k.depth * 0.4) return s to false
        val took = now - s.outAt
        // 너무 빨리 돌아왔거나 앞의 것과 너무 붙어 있으면 흔들림입니다.
        if (took < k.minMs / 4 || (s.lastRep != 0L && now - s.lastRep < k.minMs)) return s.copy(phase = 0) to false
        val gap = if (s.lastRep == 0L) 0L else now - s.lastRep
        val gaps = if (gap in 1..k.maxMs * 2) (s.gaps + gap).takeLast(6) else s.gaps
        return s.copy(phase = 0, count = s.count + 1, lastRep = now, gaps = gaps) to true
    }

    /** 분당 횟수. 아직 모르면 0. */
    fun pace(st: State): Int = if (st.gaps.size < 2) 0 else Math.round(60_000.0 / st.gaps.average()).toInt()

    /** 한국어로 세는 말. 스물까지는 고유어로, 그 뒤는 숫자로 읽게 둡니다. */
    fun word(n: Int): String {
        val ones = listOf("", "하나", "둘", "셋", "넷", "다섯", "여섯", "일곱", "여덟", "아홉")
        val tens = listOf("", "열", "스물", "서른", "마흔", "쉰")
        return if (n in 1..59) (tens[n / 10] + ones[n % 10]) else n.toString()
    }

    /** 몇 번째에 소리 내어 셀지. 줄넘기처럼 빠른 것은 열 번마다. */
    fun speaks(kind: Kind, n: Int): Boolean = if (kind == Kind.ROPE) n % 10 == 0 else true

    fun reset(st: State, kind: Kind = st.kind): State = State(kind = kind)
}
