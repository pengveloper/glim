package com.glim.plan

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * 바닥 모서리를 보는 것만으로 평면도를 그립니다.
 *
 * 안경에는 거리를 재는 장치가 없습니다. 대신 눈높이를 압니다. 바닥의 한 점을 내려다볼 때 고개가 숙여진
 * 각을 알면, 그 점까지의 거리는 눈높이 ÷ tan(숙인 각) 입니다. 고개를 돌린 각이 방향이 됩니다.
 * 한 자리에 서서 벽과 바닥이 만나는 모서리를 차례로 보고 탭하면 방의 모양이 나옵니다.
 *
 * 멀리 있는 점일수록 각 1도의 오차가 크게 번집니다. 그래서 너무 얕게 내려다본 점은 받지 않고,
 * 찍을 때마다 그 점의 오차를 함께 보여 줍니다.
 */
object Floor {

    /** 미터. 서 있는 자리가 원점이고, y 는 처음 보던 쪽입니다. */
    data class P(val x: Double, val y: Double)

    const val PYEONG = 3.305785
    private const val D2R = Math.PI / 180.0
    /** 눈은 정수리보다 이만큼 아래에 있습니다(어른 평균에 가까운 값). */
    const val EYE_BELOW_TOP = 0.11
    const val MAX_M = 12.0
    const val MIN_DIP = 4.0

    fun eye(heightCm: Int): Double = heightCm / 100.0 - EYE_BELOW_TOP

    /** 숙인 각(도, 아래가 음수)에서 바닥까지의 수평 거리. 위를 보거나 너무 얕으면 null. */
    fun reach(eyeM: Double, pitch: Double): Double? {
        val dip = -pitch
        if (dip < MIN_DIP || dip >= 89.5) return if (dip >= 89.5) 0.0 else null
        val d = eyeM / tan(dip * D2R)
        return if (d > MAX_M) null else d
    }

    /** 지금 보는 바닥의 점. @param yaw0 처음 보던 쪽의 방위. */
    fun point(eyeM: Double, yaw: Double, pitch: Double, yaw0: Double = 0.0): P? {
        val d = reach(eyeM, pitch) ?: return null
        val a = (yaw - yaw0) * D2R
        return P(d * sin(a), d * cos(a))
    }

    /** 각이 [deg] 도 틀렸을 때 그 점의 거리가 얼마나 달라지는지(미터). */
    fun error(eyeM: Double, pitch: Double, deg: Double = 1.0): Double {
        val d = reach(eyeM, pitch) ?: return Double.NaN
        val worse = eyeM / tan((-pitch - deg).coerceAtLeast(0.5) * D2R)
        return abs(worse - d)
    }

    fun dist(a: P, b: P): Double = hypot(a.x - b.x, a.y - b.y)

    /** 벽의 길이들. 닫힌 모양이면 마지막 점에서 첫 점으로 돌아오는 벽까지. */
    fun walls(ps: List<P>, closed: Boolean): List<Double> {
        val out = ArrayList<Double>()
        for (i in 0 until ps.size - 1) out.add(dist(ps[i], ps[i + 1]))
        if (closed && ps.size >= 3) out.add(dist(ps.last(), ps.first()))
        return out
    }

    fun area(ps: List<P>): Double {
        if (ps.size < 3) return 0.0
        var s = 0.0
        for (i in ps.indices) { val a = ps[i]; val b = ps[(i + 1) % ps.size]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }

    /** 새 점이 첫 점 가까이면 모양을 닫는 것으로 봅니다. */
    fun closes(ps: List<P>, p: P, within: Double = 0.4): Boolean = ps.size >= 3 && dist(ps.first(), p) <= within

    /**
     * 직각 맞춤. 벽의 방향을 첫 벽에 견주어 90도 단위로 바로잡고 길이는 그대로 둔 채 다시 세웁니다.
     * 네모난 방을 쟀는데 손떨림으로 삐뚤게 나왔을 때 씁니다. 비스듬한 벽이 있는 방에는 쓰지 않습니다.
     */
    fun square(ps: List<P>): List<P> {
        if (ps.size < 3) return ps
        val base = atan2(ps[1].y - ps[0].y, ps[1].x - ps[0].x)
        val out = ArrayList<P>()
        out.add(ps[0])
        for (i in 0 until ps.size - 1) {
            val a = ps[i]; val b = ps[i + 1]
            val ang = atan2(b.y - a.y, b.x - a.x) - base
            val snapped = base + (ang / (Math.PI / 2)).roundToInt() * (Math.PI / 2)
            val len = dist(a, b)
            val from = out.last()
            out.add(P(from.x + len * cos(snapped), from.y + len * sin(snapped)))
        }
        return out
    }

    /** 닫았을 때 처음과 끝이 얼마나 어긋났는지. 직각 맞춤 뒤에 얼마나 믿을 만한지 보는 값. */
    fun gap(ps: List<P>): Double = if (ps.size < 2) 0.0 else dist(ps.first(), ps.last())

    /** 알려진 길이로 눈높이를 바로잡습니다. 줄자로 잰 벽 하나가 있으면 됩니다. */
    fun rescale(eyeM: Double, measured: Double, real: Double): Double =
        if (measured < 0.2 || real < 0.2) eyeM else (eyeM * real / measured).coerceIn(0.8, 2.2)

    data class View(val scale: Double, val ox: Double, val oy: Double)

    /** 점들과 서 있는 자리(원점)가 화면 w×h 안에 여백을 두고 들어가게. 화면의 위쪽이 +y 입니다. */
    fun fit(ps: List<P>, w: Double, h: Double, pad: Double): View {
        val all = ps + P(0.0, 0.0)
        val minX = all.minOf { it.x }; val maxX = all.maxOf { it.x }
        val minY = all.minOf { it.y }; val maxY = all.maxOf { it.y }
        val sx = (w - 2 * pad) / (maxX - minX).coerceAtLeast(0.5)
        val sy = (h - 2 * pad) / (maxY - minY).coerceAtLeast(0.5)
        val s = minOf(sx, sy)
        return View(s, w / 2 - (minX + maxX) / 2 * s, h / 2 + (minY + maxY) / 2 * s)
    }

    fun sx(v: View, p: P): Double = v.ox + p.x * v.scale
    fun sy(v: View, p: P): Double = v.oy - p.y * v.scale

    fun meters(m: Double): String = String.format(Locale.US, "%.2fm", m)
    fun areaSay(m2: Double): String = String.format(Locale.US, "%.1f㎡ · %.1f평", m2, m2 / PYEONG)

    /** 휴대폰에서 볼 그림. 벽마다 길이를 적습니다. */
    fun svg(ps: List<P>, closed: Boolean, size: Int = 640): String {
        if (ps.size < 2) return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $size $size\"></svg>"
        val v = fit(ps, size.toDouble(), size.toDouble(), 60.0)
        fun f(d: Double) = String.format(Locale.US, "%.1f", d)
        val pts = ps.joinToString(" ") { f(sx(v, it)) + "," + f(sy(v, it)) }
        val sb = StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $size $size\" font-family=\"sans-serif\" font-size=\"15\">")
        sb.append(if (closed) "<polygon points=\"$pts\" fill=\"#e9f7ee\" stroke=\"#1c6b3c\" stroke-width=\"3\" stroke-linejoin=\"round\"/>"
                  else "<polyline points=\"$pts\" fill=\"none\" stroke=\"#1c6b3c\" stroke-width=\"3\" stroke-linejoin=\"round\"/>")
        val n = if (closed) ps.size else ps.size - 1
        for (i in 0 until n) {
            val a = ps[i]; val b = ps[(i + 1) % ps.size]
            val mx = (sx(v, a) + sx(v, b)) / 2; val my = (sy(v, a) + sy(v, b)) / 2
            sb.append("<text x=\"${f(mx)}\" y=\"${f(my - 6)}\" text-anchor=\"middle\" fill=\"#123\">${meters(dist(a, b))}</text>")
        }
        sb.append("<circle cx=\"${f(sx(v, P(0.0, 0.0)))}\" cy=\"${f(sy(v, P(0.0, 0.0)))}\" r=\"5\" fill=\"#b5651d\"/>")
        if (closed) sb.append("<text x=\"${size / 2}\" y=\"${size - 18}\" text-anchor=\"middle\" font-size=\"18\" fill=\"#123\">${areaSay(area(ps))}</text>")
        return sb.append("</svg>").toString()
    }

    fun write(ps: List<P>): String = ps.joinToString(";") { String.format(Locale.US, "%.3f,%.3f", it.x, it.y) }
    fun read(s: String?): List<P> = s.orEmpty().split(';').mapNotNull { one ->
        val f = one.split(',')
        val x = f.getOrNull(0)?.toDoubleOrNull(); val y = f.getOrNull(1)?.toDoubleOrNull()
        if (f.size == 2 && x != null && y != null) P(x, y) else null
    }
}
