package com.glim.kit

import kotlin.math.abs

/**
 * 고개로 답하기 — 끄덕임(예), 가로젓기(아니오), 그리고 한쪽으로 까딱(방향).
 *
 * 손이 젖었거나 물건을 들고 있을 때, 말하기 곤란한 자리에서 안경에 답하는 방법입니다.
 * 걷거나 둘러볼 때 잘못 알아채면 쓸 수 없으므로, 빠르게 오간 것만 셉니다:
 * 각 흔들림이 [SWING_MS] 안에 끝나고, 방향을 바꿔 가며 세 번, 다른 축은 조용해야 합니다.
 */
object Nod {

    enum class Sign { YES, NO }
    enum class Way { UP, DOWN, LEFT, RIGHT }

    const val PITCH_MIN = 5.0
    const val YAW_MIN = 8.0
    /** 한 번 흔드는 데 이보다 오래 걸리면 손짓이 아니라 그냥 움직인 것입니다. */
    const val SWING_MS = 650L
    /** 세 번이 이 안에 들어와야 합니다. */
    const val WINDOW_MS = 1700L
    /** 알아챈 뒤 이만큼은 쉽니다. 한 번 끄덕인 것이 두 번으로 세어지지 않게. */
    const val REST_MS = 900L
    private const val HYST = 1.2

    private data class Swing(val amp: Double, val from: Long, val to: Long)

    /** 한 축의 흔들림을 셉니다. */
    private class Axis(val min: Double) {
        var dir = 0
        var anchor = Double.NaN; var anchorAt = 0L
        var peak = 0.0; var peakAt = 0L
        val swings = ArrayDeque<Swing>()

        fun feed(t: Long, v: Double) {
            if (anchor.isNaN()) { anchor = v; anchorAt = t; peak = v; peakAt = t; return }
            when (dir) {
                0 -> if (abs(v - anchor) >= HYST) { dir = if (v > anchor) 1 else -1; peak = v; peakAt = t }
                     else if (t - anchorAt > 300) { anchor = v; anchorAt = t }
                else -> {
                    if ((v - peak) * dir > 0) { peak = v; peakAt = t }
                    else if ((peak - v) * dir >= HYST) {
                        swings.addLast(Swing(peak - anchor, anchorAt, peakAt))
                        while (swings.size > 6) swings.removeFirst()
                        anchor = peak; anchorAt = peakAt; dir = -dir; peak = v; peakAt = t
                    }
                }
            }
        }

        /** 지금 하고 있는 흔들림까지 넣어서, 가장 최근 것부터. */
        fun recent(now: Long): List<Swing> {
            val all = ArrayList<Swing>(swings)
            if (dir != 0 && abs(peak - anchor) >= min) all.add(Swing(peak - anchor, anchorAt, peakAt))
            return all.filter { now - it.from <= WINDOW_MS }
        }

        /** 빠르게 오간 흔들림 셋이 있으면 그 평균 크기와 시작 시각. */
        fun trio(now: Long): Pair<Double, Long>? {
            val r = recent(now)
            if (r.size < 3) return null
            val last = r.takeLast(3)
            if (last.any { abs(it.amp) < min || it.to - it.from > SWING_MS }) return null
            return last.sumOf { abs(it.amp) } / 3 to last.first().from
        }

        /** 그 시각 뒤로 이 축이 가장 크게 움직인 폭. */
        fun stir(since: Long, now: Long): Double =
            recent(now).filter { it.to >= since }.maxOfOrNull { abs(it.amp) } ?: 0.0

        fun clear() { swings.clear(); dir = 0; anchor = Double.NaN }
    }

    /** 끄덕임·가로젓기 알아채기. */
    /** 끄덕·가로젓기를 알아챌 때마다(화면이 그 단추를 번쩍이게). LensActivity 가 겁니다. */
    @Volatile var onSign: ((Sign) -> Unit)? = null

    class Watch {
        private val pitch = Axis(PITCH_MIN)
        private val yaw = Axis(YAW_MIN)
        private var lastYaw = Double.NaN
        private var turned = 0.0
        private var rest = 0L

        /** @param yawDeg 0..360 방위(풀어서 씁니다). @return 알아챘으면 그 답. */
        fun feed(t: Long, yawDeg: Double, pitchDeg: Double): Sign? {
            if (!lastYaw.isNaN()) turned += Geo.delta(lastYaw, yawDeg)
            lastYaw = yawDeg
            // 쉬는 동안의 흔들림은 방금 알아챈 손짓의 꼬리입니다. 쌓아 두지 않습니다.
            if (t < rest) { pitch.clear(); yaw.clear(); return null }
            pitch.feed(t, pitchDeg); yaw.feed(t, turned)
            val p = pitch.trio(t); val y = yaw.trio(t)
            val sign = when {
                p != null && yaw.stir(p.second, t) < p.first * 0.8 -> Sign.YES
                y != null && pitch.stir(y.second, t) < y.first * 0.5 -> Sign.NO
                else -> null
            } ?: return null
            pitch.clear(); yaw.clear(); rest = t + REST_MS
            onSign?.invoke(sign)
            return sign
        }
    }

    /**
     * 한쪽으로 까딱 — 쉬던 자리에서 한 방향으로 넘어갔다가 돌아오는 것.
     * 쉬는 자리는 천천히 따라가므로, 고개를 다른 데로 두고 있어도 거기가 새 기준이 됩니다.
     */
    class Flick(
        private val pitchGo: Double = 9.0,
        private val yawGo: Double = 13.0,
        private val back: Double = 4.5,
    ) {
        private var baseP = Double.NaN; private var baseY = 0.0
        private var lastYaw = Double.NaN; private var turned = 0.0
        private var lastP = 0.0; private var lastT = 0L
        private var armed = true
        private var calmSince = 0L

        fun feed(t: Long, yawDeg: Double, pitchDeg: Double): Way? {
            if (!lastYaw.isNaN()) turned += Geo.delta(lastYaw, yawDeg)
            lastYaw = yawDeg
            if (baseP.isNaN()) { baseP = pitchDeg; baseY = turned; lastP = pitchDeg; lastT = t; calmSince = t; return null }
            val dt = (t - lastT).coerceAtLeast(1)
            val speed = (abs(pitchDeg - lastP) + abs(turned - prevTurned)) * 1000.0 / dt
            lastP = pitchDeg; lastT = t; prevTurned = turned
            if (speed > 25.0) calmSince = t
            val dp = pitchDeg - baseP; val dy = turned - baseY

            if (!armed) {
                // 돌아왔거나, 새 자리에서 가만히 있으면 다시 받습니다.
                if ((abs(dp) < back && abs(dy) < back) || t - calmSince > 700) {
                    armed = true; baseP = pitchDeg; baseY = turned
                }
                return null
            }
            val way = when {
                abs(dp) >= pitchGo && abs(dp) / pitchGo >= abs(dy) / yawGo -> if (dp > 0) Way.UP else Way.DOWN
                abs(dy) >= yawGo -> if (dy > 0) Way.RIGHT else Way.LEFT
                else -> null
            }
            if (way != null) { armed = false; calmSince = t; return way }
            // 가만히 있을 때만 기준을 천천히 옮깁니다.
            if (t - calmSince > 400) { baseP += (pitchDeg - baseP) * 0.05; baseY += (turned - baseY) * 0.05 }
            return null
        }
        private var prevTurned = 0.0
    }
}
