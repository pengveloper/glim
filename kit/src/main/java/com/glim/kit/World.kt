package com.glim.kit

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/**
 * 세상에 고정된 그림 — 하늘의 별, 방 안의 한 점, 길 위의 화살표를 렌즈의 제자리에 그립니다.
 *
 * 안경은 머리가 어디를 향하는지 압니다. 세상의 한 방향(방위와 높이)을 주면, 그것이 지금
 * 렌즈의 어느 화소에 보여야 하는지 셈할 수 있습니다. 고개를 돌리면 그림은 반대로 흘러서
 * 세상에 붙어 있는 것처럼 보입니다. 글자만 띄우던 안경이 창이 되는 자리입니다.
 */
object World {

    /** 세상의 한 방향. @param az 방위(0 북, 시계 방향). @param alt 높이(지평선 0, 머리 위 90). */
    data class Dir(val az: Double, val alt: Double)

    /**
     * 렌즈와 눈의 맞춤.
     * @param fov 렌즈 대각선이 차지하는 시야(도). 로키드 글래스는 25도쯤입니다.
     * @param pitch0 안경이 코에 얹힌 기울기. 렌즈 가운데로 보는 높이 = 센서가 말하는 높이 + 이것.
     */
    data class Fit(val fov: Double = 25.0, val pitch0: Double = 0.0)

    data class P(val x: Float, val y: Float)

    /** 화면 밖에 있는 것을 가리키는 화살표. @param angle 화면에서의 방향(도, 오른쪽 0, 아래 90). */
    data class Edge(val x: Float, val y: Float, val angle: Float)

    private const val D2R = Math.PI / 180.0

    private fun vec(az: Double, alt: Double): DoubleArray {
        val a = az * D2R; val h = alt * D2R
        return doubleArrayOf(sin(a) * cos(h), cos(a) * cos(h), sin(h))
    }

    /**
     * 지금 이 순간의 눈.
     * @param yaw 머리가 향한 참 방위. @param pitch 센서가 말하는 높이. @param roll 오른쪽 귀가 내려가면 +.
     * @param w 그림판의 폭(화소). @param h 높이.
     */
    class Eye(yaw: Double, pitch: Double, roll: Double, val w: Float, val h: Float, fit: Fit = Fit()) {
        private val f = vec(yaw, pitch + fit.pitch0)
        private val r: DoubleArray
        private val u: DoubleArray
        /** 시야 1라디안이 몇 화소인지. */
        val focal: Double = (hypot(w.toDouble(), h.toDouble()) / 2) / tan(fit.fov.coerceIn(5.0, 120.0) / 2 * D2R)
        /** 렌즈 가운데가 보는 방향. */
        val look = Dir(Geo.norm(yaw), (pitch + fit.pitch0).coerceIn(-90.0, 90.0))

        init {
            val y = yaw * D2R; val ro = roll * D2R
            val flat = doubleArrayOf(cos(y), -sin(y), 0.0)
            val up0 = cross(flat, f)
            r = DoubleArray(3) { flat[it] * cos(ro) - up0[it] * sin(ro) }
            u = cross(r, f)
        }

        private fun cross(a: DoubleArray, b: DoubleArray) =
            doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

        /** 그 방향이 그림판의 어디인지. 등 뒤에 있으면 null. 화면 밖이어도 앞쪽이면 자리를 돌려줍니다. */
        fun at(d: Dir): P? {
            val t = vec(d.az, d.alt)
            val z = dot(t, f)
            if (z < 0.1) return null
            return P((w / 2 + focal * dot(t, r) / z).toFloat(), (h / 2 - focal * dot(t, u) / z).toFloat())
        }

        fun inside(p: P, margin: Float = 0f): Boolean = p.x >= -margin && p.x <= w + margin && p.y >= -margin && p.y <= h + margin

        /** 렌즈 가운데에서 그 방향까지의 각(도). */
        fun off(d: Dir): Double = acos(dot(vec(d.az, d.alt), f).coerceIn(-1.0, 1.0)) / D2R

        /** 이 각 안에 있으면 그릴 만합니다. 화면 귀퉁이까지의 각에 여유를 조금 둡니다. */
        val reach: Double = Math.toDegrees(kotlin.math.atan(hypot(w.toDouble(), h.toDouble()) / 2 / focal)) + 2.0

        /**
         * 화면 밖에 있는 것을 가리킬 자리. 화면 안에 있으면 null.
         * @param inset 가장자리에서 얼마나 안쪽에 둘지(화소).
         */
        fun edge(d: Dir, inset: Float): Edge? {
            at(d)?.let { if (inside(it)) return null }
            val t = vec(d.az, d.alt)
            var x = dot(t, r); var y = -dot(t, u)
            // 바로 등 뒤면 어느 쪽으로 돌아도 같습니다. 오른쪽으로 돌라고 합니다.
            if (abs(x) < 1e-6 && abs(y) < 1e-6) { x = 1.0; y = 0.0 }
            val hw = w / 2 - inset; val hh = h / 2 - inset
            val k = minOf(if (abs(x) < 1e-9) Double.MAX_VALUE else hw / abs(x), if (abs(y) < 1e-9) Double.MAX_VALUE else hh / abs(y))
            return Edge((w / 2 + x * k).toFloat(), (h / 2 + y * k).toFloat(), Math.toDegrees(atan2(y, x)).toFloat())
        }
    }

    /** 고개를 어떻게 움직이면 거기인지 말로. */
    fun guide(from: Dir, to: Dir, near: Double = 4.0): String {
        val a = vec(from.az, from.alt); val b = vec(to.az, to.alt)
        if (acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)) / D2R <= near) return "거기입니다"
        val turn = Geo.delta(from.az, to.az); val lift = to.alt - from.alt
        val parts = ArrayList<String>()
        if (abs(turn) >= 3) parts.add((if (turn > 0) "오른쪽 " else "왼쪽 ") + "${Math.round(abs(turn))}°")
        if (abs(lift) >= 3) parts.add((if (lift > 0) "위로 " else "아래로 ") + "${Math.round(abs(lift))}°")
        return parts.joinToString(" · ").ifEmpty { "거기입니다" }
    }

    /** 두 방향 사이를 고르게 나눈 점들(큰 원을 따라). 긴 선을 굽은 하늘에 맞게 그릴 때 씁니다. */
    fun arc(a: Dir, b: Dir, stepDeg: Double = 4.0): List<Dir> {
        val va = vec(a.az, a.alt); val vb = vec(b.az, b.alt)
        val ang = acos((va[0] * vb[0] + va[1] * vb[1] + va[2] * vb[2]).coerceIn(-1.0, 1.0))
        val n = Math.ceil(ang / D2R / stepDeg - 1e-9).toInt().coerceAtLeast(1)
        if (n == 1 || ang < 1e-9) return listOf(a, b)
        return (0..n).map { i ->
            val t = i.toDouble() / n
            val s0 = sin((1 - t) * ang) / sin(ang); val s1 = sin(t * ang) / sin(ang)
            val x = va[0] * s0 + vb[0] * s1; val y = va[1] * s0 + vb[1] * s1; val z = va[2] * s0 + vb[2] * s1
            Dir(Geo.norm(Math.toDegrees(atan2(x, y))), Math.toDegrees(kotlin.math.asin(z.coerceIn(-1.0, 1.0))))
        }
    }
}
