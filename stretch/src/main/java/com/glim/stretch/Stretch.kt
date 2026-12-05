package com.glim.stretch

import com.glim.kit.Geo

/**
 * 목 풀기 — 정말 그만큼 움직였는지 안경이 봅니다.
 *
 * 스트레칭 영상은 따라 하는지 알 길이 없습니다. 여기서는 고개가 목표 각도까지 가야
 * 시간이 흐르고, 덜 가면 멈춥니다. 여섯 동작을 한 바퀴 도는 데 일 분쯤 걸립니다.
 */
object Stretch {

    /** @param reach 이만큼 가야 합니다(도). 무리가 가지 않는 범위로 잡았습니다. */
    enum class Move(val say: String, val cue: String, val reach: Double) {
        LEFT("왼쪽으로 돌리기", "턱이 왼쪽 어깨를 보게", 45.0),
        RIGHT("오른쪽으로 돌리기", "턱이 오른쪽 어깨를 보게", 45.0),
        TILT_L("왼쪽으로 기울이기", "왼쪽 귀를 어깨 쪽으로", 25.0),
        TILT_R("오른쪽으로 기울이기", "오른쪽 귀를 어깨 쪽으로", 25.0),
        DOWN("숙이기", "턱을 가슴 쪽으로", 35.0),
        UP("젖히기", "천장을 보듯 천천히", 25.0),
    }

    val ROUND = Move.values().toList()

    /** 목표에 닿은 채 이만큼 머뭅니다(ms). */
    const val HOLD_MS = 6000L
    /** 이만큼 가면 닿은 것으로 봅니다. 끝까지 밀어붙이지 않아도 되게. */
    const val ENOUGH = 0.9

    data class Pose(val yaw: Double, val pitch: Double, val roll: Double)

    data class State(
        val at: Int = 0,
        val held: Long = 0,
        val last: Long = 0,
        /** 시작할 때의 자세. 여기서 얼마나 벗어났는지를 봅니다. */
        val base: Pose? = null,
        val rounds: Int = 0,
        /** 방금 한 동작을 마쳤는지. 소리를 낼 때 씁니다. */
        val stepped: Boolean = false,
        /** 다음 동작으로 넘어가기 전에 가운데로 돌아와야 합니다. */
        val recenter: Boolean = false,
    ) {
        val move: Move get() = ROUND[at]
    }

    /** 목표까지 얼마나 갔는지. 0 은 제자리, 1 은 목표. 반대로 가면 0. */
    fun reach(m: Move, base: Pose, now: Pose): Double {
        val v = when (m) {
            Move.LEFT -> -Geo.delta(base.yaw, now.yaw)
            Move.RIGHT -> Geo.delta(base.yaw, now.yaw)
            Move.TILT_L -> -(now.roll - base.roll)
            Move.TILT_R -> now.roll - base.roll
            Move.DOWN -> -(now.pitch - base.pitch)
            Move.UP -> now.pitch - base.pitch
        }
        return (v / m.reach).coerceIn(0.0, 1.2)
    }

    /** 가운데에서 얼마나 벗어나 있는지(도). 가장 큰 축으로. */
    fun away(base: Pose, now: Pose): Double = maxOf(
        kotlin.math.abs(Geo.delta(base.yaw, now.yaw)),
        kotlin.math.abs(now.pitch - base.pitch),
        kotlin.math.abs(now.roll - base.roll),
    )

    fun feed(st: State, pose: Pose, now: Long): State {
        val base = st.base ?: return st.copy(base = pose, last = now)
        val dt = if (st.last == 0L || now - st.last > 1000) 0 else now - st.last
        var s = st.copy(last = now, stepped = false)
        if (s.recenter) {
            // 가운데로 돌아오면 다음 동작. 돌아온 자리를 새 기준으로 삼아 조금씩 흐르는 것을 잡습니다.
            return if (away(base, pose) < 10.0) s.copy(recenter = false, base = pose.copy(roll = base.roll, pitch = base.pitch)) else s
        }
        if (reach(s.move, base, pose) >= ENOUGH) {
            val held = s.held + dt
            if (held >= HOLD_MS) {
                val next = (s.at + 1) % ROUND.size
                return s.copy(at = next, held = 0, stepped = true, recenter = true,
                    rounds = s.rounds + if (next == 0) 1 else 0)
            }
            s = s.copy(held = held)
        }
        return s
    }

    /** 남은 초. 올림. */
    fun left(st: State): Int = ((HOLD_MS - st.held + 999) / 1000).toInt().coerceAtLeast(0)

    fun cue(st: State, r: Double): String = when {
        st.recenter -> "좋습니다. 가운데로 돌아오세요"
        r >= ENOUGH -> "그대로 ${left(st)}초"
        r > 0.5 -> "조금만 더"
        else -> st.move.cue
    }
}
