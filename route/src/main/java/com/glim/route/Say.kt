package com.glim.route

import com.glim.kit.Geo

/**
 * 안내 문구와, 그걸 **언제** 말할지.
 *
 * 걸으면서 렌즈를 계속 쳐다볼 수는 없습니다. 그래서 중요한 건 말로도 나가야 합니다.
 * 그런데 위치는 1초에 한 번씩 들어오니, 그때마다 말하면 못 씁니다. 문턱을 정해 두고
 * 각 단계에서 문턱마다 **한 번씩만** 말합니다.
 *
 * 문턱은 걷는 속도에 맞췄습니다. 300 m 는 그 블록을 시작할 때, 100 m 는 다음 교차로가
 * 보일 때, 30 m 는 발을 옮길 때입니다. 차였다면 더 멀리 잡아야 하지만 이 안경은 걷는
 * 사람이 씁니다.
 */
object Say {

    /** 말할 거리 문턱(m). 먼 것부터. */
    val GATES = listOf(300, 100, 30, 0)

    /** 화살표 글자. 렌즈에 큰 글자 하나로 그립니다. */
    fun glyph(t: Route.Turn): String = when (t) {
        Route.Turn.DEPART -> "●"
        Route.Turn.STRAIGHT -> "↑"
        Route.Turn.SLIGHT_LEFT -> "↖"
        Route.Turn.LEFT -> "←"
        Route.Turn.SHARP_LEFT -> "↰"
        Route.Turn.SLIGHT_RIGHT -> "↗"
        Route.Turn.RIGHT -> "→"
        Route.Turn.SHARP_RIGHT -> "↱"
        Route.Turn.UTURN -> "↻"
        Route.Turn.ROUNDABOUT -> "◎"
        Route.Turn.CROSSING -> "⇥"
        Route.Turn.STAIRS -> "⇡"
        Route.Turn.ARRIVE -> "◆"
    }

    /** 할 일을 한 마디로. */
    fun verb(t: Route.Turn): String = when (t) {
        Route.Turn.DEPART -> "출발"
        Route.Turn.STRAIGHT -> "직진"
        Route.Turn.SLIGHT_LEFT -> "왼쪽 비스듬히"
        Route.Turn.LEFT -> "좌회전"
        Route.Turn.SHARP_LEFT -> "크게 좌회전"
        Route.Turn.SLIGHT_RIGHT -> "오른쪽 비스듬히"
        Route.Turn.RIGHT -> "우회전"
        Route.Turn.SHARP_RIGHT -> "크게 우회전"
        Route.Turn.UTURN -> "되돌아가기"
        Route.Turn.ROUNDABOUT -> "회전 교차로"
        Route.Turn.CROSSING -> "건너기"
        Route.Turn.STAIRS -> "계단"
        Route.Turn.ARRIVE -> "도착"
    }

    /**
     * 렌즈 가운데에 띄울 한 줄. 거리와 할 일만. 길 이름은 아랫줄로 내립니다 —
     * 한 화면에 한 가지입니다.
     */
    fun line(step: Route.Step, meters: Double): String = when (step.turn) {
        Route.Turn.ARRIVE -> if (meters < 30) "도착" else "${Geo.say(meters)} 앞 도착"
        Route.Turn.DEPART -> "출발"
        Route.Turn.ROUNDABOUT ->
            if (step.exit > 0) "${Geo.say(meters)} 앞 ${step.exit}번째 출구"
            else "${Geo.say(meters)} 앞 회전 교차로"
        else -> if (meters < 15) verb(step.turn) else "${Geo.say(meters)} 앞 ${verb(step.turn)}"
    }

    /** 말로 내보낼 글. 렌즈 글보다 조금 더 풀어 씁니다. */
    fun speech(step: Route.Step, meters: Double, next: Route.Step? = null): String {
        val where = if (step.name.isNotBlank()) " ${step.name}" else ""
        val base = when (step.turn) {
            Route.Turn.ARRIVE -> if (meters < 30) "도착했습니다" else "${Geo.say(meters)} 앞에서 도착합니다"
            Route.Turn.DEPART ->
                if (step.name.isNotBlank()) "${step.name} 방향으로 출발합니다" else "출발합니다"
            Route.Turn.STRAIGHT ->
                if (meters < 30) "계속 직진" else "${Geo.say(meters)} 직진"
            Route.Turn.ROUNDABOUT ->
                if (step.exit > 0) "${Geo.say(meters)} 앞 회전 교차로에서 ${step.exit}번째 출구"
                else "${Geo.say(meters)} 앞 회전 교차로"
            else ->
                if (meters < 15) "${verb(step.turn)}$where"
                else "${Geo.say(meters)} 앞$where ${verb(step.turn)}"
        }
        // 바로 이어서 또 꺾어야 하면 미리 붙입니다. 한 번에 두 번 꺾는 자리가 가장 헷갈립니다.
        if (meters < 60 && next != null && Route.isTurn(next.turn) && next.meters < 40) {
            return "$base, 그다음 바로 ${verb(next.turn)}"
        }
        return base
    }

    /**
     * 이번 위치에서 말할 것이 있으면 그 글과, 새 상태를 돌려줍니다. 없으면 null.
     * 같은 단계의 같은 문턱은 두 번 말하지 않습니다.
     */
    data class Spoken(val text: String, val state: Guide.State)

    fun due(trip: Route.Trip, st: Guide.State): Spoken? {
        if (st.stage == Guide.Stage.OFF) {
            val key = "off:${st.step}"
            if (key in st.said) return null
            return Spoken("경로를 벗어났습니다", st.copy(said = st.said + key))
        }
        if (st.stage == Guide.Stage.ARRIVED) {
            val key = "end"
            if (key in st.said) return null
            return Spoken("도착했습니다", st.copy(said = st.said + key))
        }
        if (st.stage != Guide.Stage.GO) return null
        val step = Guide.stepOf(trip, st) ?: return null

        // 이미 지나온 문턱들 가운데 **가장 가까운** 것을 말합니다. 300 m 와 100 m 를
        // 둘 다 지났다면 지금 쓸모 있는 말은 100 m 쪽입니다.
        val gate = GATES.filter { it >= st.toTurn }.minOrNull() ?: return null
        val key = "${st.step}:$gate"
        if (key in st.said) return null
        // 더 먼 문턱들은 지나쳐 버린 것이니 함께 닫습니다. 300 m 를 건너뛰고 100 m 에서
        // 잡혔다면 300 m 안내는 이제 쓸모가 없습니다.
        val passed = GATES.filter { it >= gate }.map { "${st.step}:$it" }
        return Spoken(
            speech(step, st.toTurn, Guide.nextOf(trip, st)),
            st.copy(said = st.said + passed + key),
        )
    }
}
