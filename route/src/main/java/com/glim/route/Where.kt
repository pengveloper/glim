package com.glim.route

import android.content.Context
import com.glim.kit.Aim
import com.glim.kit.Fix
import com.glim.kit.Geo
import com.glim.kit.Head
import com.glim.kit.Spot
import kotlin.math.abs

/**
 * 안경이 어디에 있고 어디를 보는지.
 *
 * **자리** — 이 안경에는 GPS 가 없는 것으로 보입니다. 그래서 안경 자체에 위치 장치가
 * 있으면 그것을, 없으면 휴대폰의 자리를 HUD 커넥터를 통해 빌려 씁니다([Spot]).
 *
 * **보는 쪽** — 나침반이 있는지도 확실하지 않습니다. 자이로는 얼마나 돌았는지는 정확히
 * 알지만 어디가 북쪽인지는 모릅니다. 그 빈 조각을 걸음으로 채웁니다: 사람은 걸을 때
 * 가는 쪽을 보므로, 십여 미터 걸으면 걸어간 방향이 곧 머리 방위입니다([Aim]).
 * 맞춰지기 전에는 화살표를 땅에 박지 않고 길 기준으로만 보여 줍니다.
 */
class Where(ctx: Context) {

    interface Watcher {
        fun moved(fix: Guide.Fix)
        /** 머리가 보는 방위(0 북, 시계 방향). 방위를 알게 된 뒤에만 옵니다. */
        fun looked(heading: Double)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun lost(reason: String)
    }

    private val spot = Spot(ctx)
    private val head = Head(ctx)
    private var watcher: Watcher? = null
    private var aim = Aim.State()
    private var yaw = 0.0
    private var lastHeading = -1.0
    private var prev: Fix? = null

    /** 걸어가는 방향. 멈춰 있으면 믿을 수 없어 움직일 때만 갱신합니다. */
    var bodyHeading: Double? = null
        private set

    /** 보는 쪽을 얼마나 믿을 수 있는지. */
    val trust: Aim.Trust get() = Aim.trust(aim, System.currentTimeMillis())

    /** 자리가 어디서 오는지 한 줄. 아직 없으면 왜 없는지. */
    fun say(): String = spot.now()?.takeIf { it.from != Fix.From.SAVED }?.say(System.currentTimeMillis()) ?: spot.why()

    fun start(w: Watcher) {
        stop()
        watcher = w
        head.start(fast = false) { look, _ ->
            yaw = look.yaw
            val now = System.currentTimeMillis()
            head.north?.let { aim = Aim.compass(aim, yaw, it, now) }
            val h = Aim.heading(aim, yaw) ?: return@start
            // 1도 미만의 떨림은 버립니다. 화면을 다시 그리는 값이라 아낄수록 좋습니다.
            if (lastHeading < 0 || abs(Geo.delta(lastHeading, h)) >= 1.0) {
                lastHeading = h
                watcher?.looked(h)
            }
        }
        spot.start { f ->
            if (f.from == Fix.From.SAVED) return@start
            val p = prev
            if (p != null && f.ms > p.ms) {
                val d = Geo.meters(p.at, f.at)
                val secs = (f.ms - p.ms) / 1000.0
                if (d >= 4.0 && d / secs > 0.7 && secs < 15) bodyHeading = Geo.bearing(p.at, f.at)
                if (d >= 4.0 || secs >= 15) prev = f
            } else if (p == null) prev = f
            aim = Aim.walked(aim, f.at, f.acc, yaw, f.ms)
            watcher?.moved(Guide.Fix(at = f.at, acc = f.acc, heading = bodyHeading, at_ms = f.ms))
        }
    }

    fun stop() {
        spot.stop(); head.stop()
        watcher = null; prev = null
    }

    /** 지금 자리. 오래전에 박아 둔 자리는 길의 출발점으로 쓰지 않습니다. */
    fun last(): Geo.At? = spot.now()?.takeIf { it.from != Fix.From.SAVED }?.at
}
