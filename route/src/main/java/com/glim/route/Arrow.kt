package com.glim.route

import com.glim.kit.Geo
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 화살표를 실제 방위에 고정합니다.
 *
 * 다른 안경 길 안내는 화면 가운데에 화살표를 고정해 놓고 "오른쪽" 이라고 띄웁니다.
 * 그러면 골목이 여럿인 자리에서 **어느** 오른쪽인지 알 수 없습니다. 지도를 보려고
 * 휴대폰을 꺼내게 되고, 그러면 안경을 쓸 까닭이 없어집니다.
 *
 * 여기서는 안경의 나침반을 읽어 화살표를 땅에 박아 둡니다. 고개를 돌리면 화살표가
 * 반대로 돌아 늘 같은 골목을 가리킵니다. 그 골목을 정면으로 보면 화살표가 위를 향합니다.
 * 그게 "저기로 가라" 는 뜻입니다.
 *
 * 나침반은 떨립니다. 그래서 각도를 그대로 쓰지 않고 한 번 걸러서 씁니다. 각도는 359 도와
 * 1 도가 이웃이라 보통 평균을 내면 180 도로 튑니다. 사인·코사인으로 돌려 섞습니다.
 */
object Arrow {

    /** 걸러 내는 세기. 0에 가까울수록 더 부드럽고 더 굼뜹니다. */
    const val EASE = 0.25

    /** 이 안쪽이면 "정면" 으로 봅니다. */
    const val AHEAD = 20.0

    /**
     * 화살표가 화면에서 돌아야 할 각도. 0 이면 위쪽(정면), 90 이면 오른쪽입니다.
     * [aim] 은 가리킬 실제 방위, [heading] 은 지금 머리가 보는 방위입니다.
     * 나침반이 없으면 null — 그때는 화살표를 돌리지 않고 글로만 알려 줍니다.
     */
    fun lock(aim: Double?, heading: Double?): Double? {
        if (aim == null || heading == null) return null
        return Geo.delta(heading, aim)
    }

    /**
     * 각도를 부드럽게 잇습니다. 359 도에서 1 도로 갈 때 한 바퀴 돌지 않게,
     * 사인·코사인으로 섞습니다.
     */
    fun blend(prev: Double?, next: Double, ease: Double = EASE): Double {
        if (prev == null) return next
        val p = prev * Math.PI / 180.0
        val n = next * Math.PI / 180.0
        val x = cos(p) * (1 - ease) + cos(n) * ease
        val y = sin(p) * (1 - ease) + sin(n) * ease
        return atan2(y, x) * 180.0 / Math.PI
    }

    /** 정면을 보고 있는지. 이때 "이 길입니다" 라고 띄웁니다. */
    fun ahead(rel: Double?): Boolean = rel != null && abs(rel) <= AHEAD

    /**
     * 가리키는 쪽이 어디인지 말로. 화살표가 화면 밖을 향할 만큼 크게 돌아가 있을 때
     * 글로도 알려 줍니다 — 화살표만 보면 뒤쪽인지 앞쪽인지 헷갈립니다.
     */
    fun where(rel: Double?): String {
        if (rel == null) return ""
        val a = abs(rel)
        val side = if (rel < 0) "왼" else "오른"
        return when {
            a <= AHEAD -> "정면"
            a <= 60 -> "${side}쪽 앞"
            a <= 120 -> "${side}쪽"
            a <= 160 -> "${side}쪽 뒤"
            else -> "뒤"
        }
    }

    /**
     * 글자만으로 그릴 때 쓰는 열여섯 방향 화살표. 캔버스를 돌릴 수 있으면 그쪽이 낫지만,
     * 글자 한 자는 어떤 자리에서도 그려집니다.
     */
    private val DIAL = listOf("↑", "↑", "↗", "↗", "→", "→", "↘", "↘", "↓", "↓", "↙", "↙", "←", "←", "↖", "↖")

    fun dial(rel: Double?): String {
        if (rel == null) return "·"
        val i = ((Geo.norm(rel) + 11.25) / 22.5).toInt() % 16
        return DIAL[i]
    }

    /**
     * 몸이 도는 것과 머리가 도는 것을 가릅니다.
     *
     * 안경의 나침반은 **머리**를 봅니다. 걸어갈 때는 머리와 몸이 대개 같은 쪽을 보지만,
     * 가게를 둘러보느라 고개만 돌릴 때가 있습니다. 그때 화살표가 홱 도는 것은 맞지만,
     * 그걸 "방향을 틀었다" 로 읽으면 안 됩니다. GPS 가 주는 진행 방위를 몸으로 보고,
     * 둘이 많이 어긋나면 고개만 돌린 것으로 봅니다.
     *
     * @return 고개만 돌린 것으로 보이면 true
     */
    fun peeking(head: Double?, body: Double?, within: Double = 50.0): Boolean {
        if (head == null || body == null) return false
        return abs(Geo.delta(body, head)) > within
    }
}
