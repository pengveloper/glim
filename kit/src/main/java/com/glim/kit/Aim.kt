package com.glim.kit

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 나침반 없이 방위 알기.
 *
 * 이 안경에는 지자기 센서가 있는지 확실하지 않습니다. 자이로는 "얼마나 돌았는지"는
 * 정확히 알지만 "어디가 북쪽인지"는 모릅니다. 그 빈 한 조각(어긋남 하나)을 세 가지로 채웁니다.
 *
 *  1. 걷기 — 사람은 걸을 때 대개 가는 쪽을 봅니다. 자리가 십여 미터 옮겨 가면
 *     그 방향이 곧 머리 방위입니다. 걸을수록 맞아 갑니다.
 *  2. 짚기 — 방위를 아는 것(해, 길, 건물)을 보고 탭하면 그 자리에서 맞습니다.
 *  3. 나침반 — 있는 기기라면 그것을 씁니다.
 *
 * 자이로는 조금씩 흘러가므로 맞춘 지 오래되면 믿음을 낮춥니다.
 */
object Aim {

    enum class Trust { NONE, ROUGH, GOOD }

    /** 걸음으로 맞추려면 이만큼은 옮겨 가야 합니다(m). */
    const val WALK_MIN = 12.0
    /** 그 사이 고개가 이보다 많이 돌았으면 버립니다(도). */
    const val TURN_MAX = 25.0
    /** 맞춘 뒤 이만큼 지나면 '대강'으로 낮춥니다(ms). 자이로가 흐르는 만큼. */
    const val STALE_MS = 10 * 60_000L

    data class Mark(val at: Geo.At, val yaw: Double, val ms: Long)

    /**
     * @param offset 참 방위 = 센서 방위 + offset.
     * @param fixes 지금까지 맞춘 횟수의 무게. 0 이면 아직 모릅니다.
     */
    data class State(
        val offset: Double = 0.0,
        val fixes: Double = 0.0,
        val at: Long = 0L,
        val mark: Mark? = null,
    )

    fun heading(st: State, yaw: Double): Double? = if (st.fixes <= 0.0) null else Geo.norm(yaw + st.offset)

    fun trust(st: State, now: Long): Trust = when {
        st.fixes <= 0.0 -> Trust.NONE
        st.fixes >= 2.0 && now - st.at < STALE_MS -> Trust.GOOD
        else -> Trust.ROUGH
    }

    /** 방위를 아는 것을 보고 짚었을 때. 그 자리에서 믿습니다. */
    fun point(st: State, yaw: Double, trueBearing: Double, now: Long): State =
        st.copy(offset = Geo.delta(yaw, trueBearing), fixes = 3.0, at = now)

    /** 나침반이 준 방위. 여러 번 섞어 떨림을 줄입니다. */
    fun compass(st: State, yaw: Double, magnetic: Double, now: Long): State =
        st.copy(offset = blend(st.offset, Geo.delta(yaw, magnetic), if (st.fixes <= 0.0) 1.0 else 0.15),
            fixes = (st.fixes + 0.5).coerceAtMost(3.0), at = now)

    /**
     * 자리가 새로 잡힐 때마다 부릅니다. 충분히 걸었고 그 사이 고개가 한쪽을 보고 있었다면
     * 걸어간 방향으로 맞춥니다.
     * @param acc 자리의 오차(m). 크면 더 멀리 걸어야 믿습니다.
     */
    fun walked(st: State, at: Geo.At, acc: Double, yaw: Double, now: Long): State {
        val m = st.mark ?: return st.copy(mark = Mark(at, yaw, now))
        // 오래 서 있었으면 그 사이 무슨 일이 있었는지 모릅니다. 새로 잽니다.
        if (now - m.ms > 60_000L) return st.copy(mark = Mark(at, yaw, now))
        if (abs(Geo.delta(m.yaw, yaw)) > TURN_MAX) return st.copy(mark = Mark(at, yaw, now))
        val d = Geo.meters(m.at, at)
        if (d < maxOf(WALK_MIN, acc * 1.5)) return st
        val course = Geo.bearing(m.at, at)
        val mid = blend(m.yaw, yaw, 0.5)
        val seen = Geo.delta(mid, course)
        val w = if (st.fixes <= 0.0) 1.0 else 0.35
        return st.copy(offset = blend(st.offset, seen, w), fixes = (st.fixes + 1.0).coerceAtMost(3.0),
            at = now, mark = Mark(at, yaw, now))
    }

    /** 각도 둘을 섞습니다. 359 와 1 의 가운데는 0 입니다. */
    fun blend(a: Double, b: Double, w: Double): Double {
        val ra = Math.toRadians(a); val rb = Math.toRadians(b)
        val x = cos(ra) * (1 - w) + cos(rb) * w
        val y = sin(ra) * (1 - w) + sin(rb) * w
        val d = Math.toDegrees(atan2(y, x))
        return if (d > 180) d - 360 else if (d <= -180) d + 360 else d
    }

    fun say(t: Trust): String = when (t) {
        Trust.NONE -> "방위 모름"
        Trust.ROUGH -> "방위 대강"
        Trust.GOOD -> "방위 맞음"
    }
}
