package com.glim.route

import com.glim.kit.Geo
import kotlin.math.max

/**
 * 어디쯤 왔고 다음에 뭘 해야 하는지 — 길 안내의 속셈.
 *
 * 위치가 들어올 때마다 상태를 하나 새로 만듭니다. 안에 담아 두는 상태가 없으므로 같은
 * 입력에는 늘 같은 답이 나오고, 기기 없이 시험합니다.
 *
 * 걷는 안내에서 어려운 것은 GPS 가 흔들린다는 점입니다. 건물 사이에서 20 m 씩 튀고,
 * 그때마다 "경로를 벗어났습니다" 를 띄우면 쓸 수가 없습니다. 그래서:
 *
 *   - 단계는 **앞으로만** 넘어갑니다. 한 번 지난 회전으로 돌아가지 않습니다
 *   - 벗어남은 **여러 번 이어서** 벗어나야 인정합니다. 한 번 튄 것은 넘깁니다
 *   - 벗어난 거리는 GPS 가 스스로 말한 오차만큼 너그럽게 봅니다
 */
object Guide {

    /** 이만큼 이어서 벗어나야 벗어난 것으로 봅니다. */
    const val OFF_STREAK = 3

    /** 기본 이탈 거리(m). 여기에 GPS 오차를 더해 씁니다. */
    const val OFF_METERS = 25.0

    /** 목적지에 이만큼 다가가면 도착. */
    const val ARRIVE_METERS = 20.0

    /** 이보다 나쁜 GPS 는 자리를 옮기는 데 쓰지 않습니다. */
    const val BAD_FIX = 80.0

    enum class Stage { WAITING, GO, OFF, ARRIVED }

    /** 한 번 받은 위치. [acc] 는 GPS 가 말하는 오차 반지름(m), [heading] 은 진행 방위. */
    data class Fix(
        val at: Geo.At,
        val acc: Double = 0.0,
        val heading: Double? = null,
        val at_ms: Long = 0,
    )

    data class State(
        val stage: Stage = Stage.WAITING,
        /** 지금 따르는 단계의 번호. */
        val step: Int = 0,
        /** 다음 꺾는 자리까지(m). */
        val toTurn: Double = 0.0,
        /** 목적지까지(m). */
        val toEnd: Double = 0.0,
        /** 꺾는 자리를 바라보는 방위. 화살표를 실제 방위에 고정하는 데 씁니다. */
        val aim: Double? = null,
        /** 길에서 벗어난 거리(m). */
        val off: Double = 0.0,
        /** 이어서 벗어난 횟수. */
        val streak: Int = 0,
        /** 길 시작부터 내가 있는 자리까지(m). 뒤로 가지 않게 지켜봅니다. */
        val along: Double = 0.0,
        /** 이미 말한 안내. "3:100" 처럼 단계 번호와 문턱. */
        val said: Set<String> = emptySet(),
    )

    /**
     * 위치 하나를 받아 상태를 갱신합니다.
     *
     * @param trip 따라갈 경로
     * @param now  지금 상태
     * @param fix  새로 받은 위치
     */
    fun onFix(trip: Route.Trip, now: State, fix: Fix): State {
        if (trip.isEmpty()) return now.copy(stage = Stage.WAITING)
        // 너무 나쁜 위치는 자리를 옮기는 데 쓰지 않습니다. 가만히 있는 편이 낫습니다.
        if (fix.acc > BAD_FIX && now.stage != Stage.WAITING) return now

        val line = trip.line
        val total = Geo.length(line)
        val spot = Geo.snap(fix.at, line)

        // 뒤로 끌려가지 않게 합니다. GPS 가 튀어 앞 구간에 붙는 일이 잦습니다.
        // 다만 크게 되돌아갔다면(길을 되짚어 걷는 중) 받아들입니다.
        val back = now.along - spot.along
        val along = if (now.stage == Stage.WAITING || back < 0 || back > 60.0) spot.along else now.along

        val toEnd = max(0.0, total - along)

        // 이탈
        val limit = OFF_METERS + fix.acc
        val wandered = spot.off > limit
        val streak = if (wandered) now.streak + 1 else 0

        // 지금 단계: 길을 따라 누적 거리로 찾습니다.
        var run = 0.0
        var idx = trip.steps.lastIndex
        for ((i, s) in trip.steps.withIndex()) {
            val len = Geo.length(s.path)
            if (along < run + len || i == trip.steps.lastIndex) { idx = i; break }
            run += len
        }
        // 단계도 앞으로만.
        val step = if (now.stage == Stage.WAITING) idx else maxOf(idx, now.step)
        var stepStart = 0.0
        for (i in 0 until step) stepStart += Geo.length(trip.steps[i].path)
        val stepLen = Geo.length(trip.steps[step].path)
        val toTurn = max(0.0, stepStart + stepLen - along)

        val aim = aimOf(trip, step, along, fix.at)

        // 도착은 **실제로 목적지 곁에 있을 때**만입니다. 길에서 벗어나 있으면 길 위로
        // 내린 자리가 끝점을 지나쳐 버려, 거리만 보면 엉뚱한 데서 도착이 됩니다.
        val arrived = Geo.meters(fix.at, trip.steps.last().at) <= ARRIVE_METERS ||
            (!wandered && toEnd <= ARRIVE_METERS)

        val stage = when {
            arrived -> Stage.ARRIVED
            streak >= OFF_STREAK -> Stage.OFF
            else -> Stage.GO
        }

        return now.copy(
            stage = stage,
            step = step,
            toTurn = toTurn,
            toEnd = toEnd,
            aim = aim,
            off = spot.off,
            streak = streak,
            along = along,
        )
    }

    /**
     * 화살표가 가리킬 방위. 꺾는 자리가 가까우면 **꺾고 나서 갈 쪽**을, 멀면 **지금
     * 걸어갈 쪽**을 가리킵니다. 300 m 앞 회전을 미리 가리키면 엉뚱한 건물을 가리킵니다.
     */
    internal fun aimOf(trip: Route.Trip, step: Int, along: Double, me: Geo.At): Double? {
        val s = trip.steps.getOrNull(step) ?: return null
        val near = Geo.meters(me, s.at) < 40.0
        if (near) {
            val next = trip.steps.getOrNull(step + 1)
            val head = next?.path?.let { Geo.heading(it, 0.0) }
            if (head != null) return head
        }
        return Geo.heading(trip.line, along) ?: Geo.bearing(me, s.at)
    }

    /** 지금 보여 줄 단계. */
    fun stepOf(trip: Route.Trip, st: State): Route.Step? = trip.steps.getOrNull(st.step)

    /** 그다음 단계. 작은 글씨로 미리 알려 주는 데 씁니다. */
    fun nextOf(trip: Route.Trip, st: State): Route.Step? = trip.steps.getOrNull(st.step + 1)
}
