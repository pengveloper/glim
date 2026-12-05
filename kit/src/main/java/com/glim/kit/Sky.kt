package com.glim.kit

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 하늘의 셈 — 해, 달, 행성, 별이 지금 어느 쪽 어느 높이에 있는지.
 *
 * 안경은 머리가 향한 방위와 높이를 압니다. 여기에 "그 방향에 무엇이 있는지" 를 더하면
 * 별 이름을 알려 주거나, 이 창으로 해가 언제 드는지 말해 줄 수 있습니다.
 *
 * 행성은 JPL 의 어림 궤도 요소(1800~2050년에 맞는 것)로, 달은 연감의 낮은 정밀도 식으로
 * 냅니다. 오차는 행성이 몇 분(각), 달이 반 도쯤입니다. 고개로 가리키는 정밀도가 몇 도이니
 * 넉넉합니다.
 */
object Sky {

    private const val D2R = Math.PI / 180.0
    private const val R2D = 180.0 / Math.PI
    private const val TILT = 23.43928

    private fun s(d: Double) = sin(d * D2R)
    private fun c(d: Double) = cos(d * D2R)

    /** 2000년 1월 1일 정오(UT)부터의 날수. */
    fun days(ms: Long): Double = ms / 86_400_000.0 + 2440587.5 - 2451545.0

    /** 적경(도), 적위(도). */
    data class Eq(val ra: Double, val dec: Double)

    /** @param az 방위(0 북, 시계 방향). @param alt 높이(지평선 0, 머리 위 90). */
    data class Look(val az: Double, val alt: Double)

    /** 그리니치 항성시(도). */
    fun gmst(d: Double): Double = Geo.norm(280.46061837 + 360.98564736629 * d)

    fun look(eq: Eq, lat: Double, lon: Double, d: Double): Look {
        val ha = Geo.norm(gmst(d) + lon - eq.ra)
        val alt = asin((s(lat) * s(eq.dec) + c(lat) * c(eq.dec) * c(ha)).coerceIn(-1.0, 1.0)) * R2D
        val az = Geo.norm(atan2(s(ha), c(ha) * s(lat) - tan(eq.dec * D2R) * c(lat)) * R2D + 180.0)
        return Look(az, alt)
    }

    /**
     * 황도 좌표(직교)를 적도 좌표로.
     * @param turn 2000년 기준 좌표를 그날의 춘분점 기준으로 돌릴 각(도). 궤도 요소가 2000년 기준이라
     *   이것을 빼먹으면 해가 삼분의 일 도쯤 어긋나고, 춘분이 여덟 시간 늦게 옵니다.
     */
    private fun toEq(x0: Double, y0: Double, z: Double, turn: Double = 0.0): Eq {
        val x = x0 * c(turn) - y0 * s(turn)
        val y = x0 * s(turn) + y0 * c(turn)
        val ye = y * c(TILT) - z * s(TILT)
        val ze = y * s(TILT) + z * c(TILT)
        return Eq(Geo.norm(atan2(ye, x) * R2D), atan2(ze, sqrt(x * x + ye * ye)) * R2D)
    }

    /** 춘분점이 백 년에 1.397도씩 물러납니다. */
    private fun turn(d: Double): Double = 1.396971 * d / 36525.0

    /** 궤도 요소: 긴반지름, 이심률, 기울기, 평균 경도, 근일점 경도, 승교점 경도 — 값과 백 년당 변화. */
    private class Orbit(val a: DoubleArray, val e: DoubleArray, val i: DoubleArray, val l: DoubleArray, val p: DoubleArray, val n: DoubleArray)

    enum class Planet(val say: String) { MERCURY("수성"), VENUS("금성"), MARS("화성"), JUPITER("목성"), SATURN("토성") }

    private val EARTH = Orbit(doubleArrayOf(1.00000261, 0.00000562), doubleArrayOf(0.01671123, -0.00004392), doubleArrayOf(-0.00001531, -0.01294668),
        doubleArrayOf(100.46457166, 35999.37244981), doubleArrayOf(102.93768193, 0.32327364), doubleArrayOf(0.0, 0.0))
    private val ORBITS = mapOf(
        Planet.MERCURY to Orbit(doubleArrayOf(0.38709927, 0.00000037), doubleArrayOf(0.20563593, 0.00001906), doubleArrayOf(7.00497902, -0.00594749),
            doubleArrayOf(252.25032350, 149472.67411175), doubleArrayOf(77.45779628, 0.16047689), doubleArrayOf(48.33076593, -0.12534081)),
        Planet.VENUS to Orbit(doubleArrayOf(0.72333566, 0.00000390), doubleArrayOf(0.00677672, -0.00004107), doubleArrayOf(3.39467605, -0.00078890),
            doubleArrayOf(181.97909950, 58517.81538729), doubleArrayOf(131.60246718, 0.00268329), doubleArrayOf(76.67984255, -0.27769418)),
        Planet.MARS to Orbit(doubleArrayOf(1.52371034, 0.00001847), doubleArrayOf(0.09339410, 0.00007882), doubleArrayOf(1.84969142, -0.00813131),
            doubleArrayOf(-4.55343205, 19140.30268499), doubleArrayOf(-23.94362959, 0.44441088), doubleArrayOf(49.55953891, -0.29257343)),
        Planet.JUPITER to Orbit(doubleArrayOf(5.20288700, -0.00011607), doubleArrayOf(0.04838624, -0.00013253), doubleArrayOf(1.30439695, -0.00183714),
            doubleArrayOf(34.39644051, 3034.74612775), doubleArrayOf(14.72847983, 0.21252668), doubleArrayOf(100.47390909, 0.20469106)),
        Planet.SATURN to Orbit(doubleArrayOf(9.53667594, -0.00125060), doubleArrayOf(0.05386179, -0.00050991), doubleArrayOf(2.48599187, 0.00193609),
            doubleArrayOf(49.95424423, 1222.49362201), doubleArrayOf(92.59887831, -0.41897216), doubleArrayOf(113.66242448, -0.28867794)),
    )

    /** 해를 가운데 둔 황도 좌표(AU). */
    private fun helio(o: Orbit, d: Double): DoubleArray {
        val t = d / 36525.0
        val a = o.a[0] + o.a[1] * t; val e = o.e[0] + o.e[1] * t; val inc = o.i[0] + o.i[1] * t
        val l = o.l[0] + o.l[1] * t; val peri = o.p[0] + o.p[1] * t; val node = o.n[0] + o.n[1] * t
        val w = peri - node
        val m = Geo.norm(l - peri).let { if (it > 180) it - 360 else it } * D2R
        var ecc = m + e * sin(m)
        repeat(8) { ecc -= (ecc - e * sin(ecc) - m) / (1 - e * cos(ecc)) }
        val xp = a * (cos(ecc) - e); val yp = a * sqrt(1 - e * e) * sin(ecc)
        val x = (c(w) * c(node) - s(w) * s(node) * c(inc)) * xp + (-s(w) * c(node) - c(w) * s(node) * c(inc)) * yp
        val y = (c(w) * s(node) + s(w) * c(node) * c(inc)) * xp + (-s(w) * s(node) + c(w) * c(node) * c(inc)) * yp
        val z = (s(w) * s(inc)) * xp + (c(w) * s(inc)) * yp
        return doubleArrayOf(x, y, z)
    }

    fun sun(d: Double): Eq { val e = helio(EARTH, d); return toEq(-e[0], -e[1], -e[2], turn(d)) }

    fun planet(p: Planet, d: Double): Eq {
        val e = helio(EARTH, d); val h = helio(ORBITS[p]!!, d)
        return toEq(h[0] - e[0], h[1] - e[1], h[2] - e[2], turn(d))
    }

    /** 달. 지구 가운데에서 본 자리입니다. */
    fun moon(d: Double): Eq {
        val t = d / 36525.0
        val lon = 218.32 + 481267.881 * t + 6.29 * s(135.0 + 477198.87 * t) - 1.27 * s(259.3 - 413335.36 * t) +
            0.66 * s(235.7 + 890534.22 * t) + 0.21 * s(269.9 + 954397.74 * t) - 0.19 * s(357.5 + 35999.05 * t) - 0.11 * s(186.5 + 966404.03 * t)
        val lat = 5.13 * s(93.3 + 483202.02 * t) + 0.28 * s(228.2 + 960400.89 * t) - 0.28 * s(318.3 + 6003.15 * t) - 0.17 * s(217.6 - 407332.21 * t)
        return toEq(c(lat) * c(lon), c(lat) * s(lon), s(lat))
    }

    /** 달을 땅 위에서 볼 때. 가까워서 지평선 쪽에서는 1도쯤 낮아 보입니다. */
    fun moonLook(lat: Double, lon: Double, d: Double): Look {
        val l = look(moon(d), lat, lon, d)
        return Look(l.az, l.alt - 0.95 * c(l.alt))
    }

    /** 두 자리 사이의 각(도). */
    fun apart(a: Eq, b: Eq): Double =
        acos((s(a.dec) * s(b.dec) + c(a.dec) * c(b.dec) * c(a.ra - b.ra)).coerceIn(-1.0, 1.0)) * R2D

    fun apart(a: Look, b: Look): Double =
        acos((s(a.alt) * s(b.alt) + c(a.alt) * c(b.alt) * c(a.az - b.az)).coerceIn(-1.0, 1.0)) * R2D

    /** 달이 얼마나 찼는지(0 삭, 1 보름)와, 차는 중인지. */
    fun moonLit(d: Double): Pair<Double, Boolean> {
        val sep = apart(sun(d), moon(d))
        val growing = Geo.delta(sun(d).ra, moon(d).ra) > 0
        return (1 - c(sep)) / 2 to growing
    }

    fun moonName(d: Double): String {
        val (lit, growing) = moonLit(d)
        return when {
            lit < 0.03 -> "그믐·삭"
            lit > 0.97 -> "보름달"
            lit < 0.35 -> if (growing) "초승달" else "그믐달"
            lit < 0.65 -> if (growing) "상현달" else "하현달"
            else -> if (growing) "차오르는 달" else "기우는 달"
        }
    }

    /** 2000년 기준 자리를 지금으로 옮깁니다(세차). 이십몇 년에 삼분의 일 도쯤 움직입니다. */
    fun precess(eq: Eq, d: Double): Eq {
        val y = d / 365.25
        val ra = eq.ra + (3.075 + 1.336 * s(eq.ra) * tan(eq.dec * D2R)) * y * 15.0 / 3600.0
        val dec = eq.dec + 20.04 * c(eq.ra) * y / 3600.0
        return Eq(Geo.norm(ra), dec)
    }

    /**
     * 그날 해가 지평선을 넘는 때. 현지 자정부터 이 분 간격으로 훑어 넘는 자리를 잇습니다.
     * @param midnight 그날 현지 자정(ms). @return 뜨는 때와 지는 때(ms). 백야나 극야면 null.
     */
    fun riseSet(lat: Double, lon: Double, midnight: Long): Pair<Long?, Long?> {
        var rise: Long? = null; var set: Long? = null
        val step = 120_000L
        var prev = look(sun(days(midnight)), lat, lon, days(midnight)).alt + 0.833
        var t = midnight + step
        while (t <= midnight + 86_400_000L) {
            val alt = look(sun(days(t)), lat, lon, days(t)).alt + 0.833
            if (prev < 0 && alt >= 0 && rise == null) rise = t - step + (step * (-prev / (alt - prev))).toLong()
            if (prev >= 0 && alt < 0) set = t - step + (step * (prev / (prev - alt))).toLong()
            prev = alt; t += step
        }
        return rise to set
    }

    /** 그날 해가 어느 방위에 올 때와 그때의 높이. 해가 떠 있는 동안에 그 방위를 지나지 않으면 null. */
    fun sunAt(azimuth: Double, lat: Double, lon: Double, midnight: Long): Pair<Long, Double>? {
        val step = 120_000L
        var t = midnight
        var prev = look(sun(days(t)), lat, lon, days(t))
        while (t < midnight + 86_400_000L) {
            t += step
            val cur = look(sun(days(t)), lat, lon, days(t))
            val a = Geo.delta(azimuth, prev.az); val b = Geo.delta(azimuth, cur.az)
            if (a <= 0 && b > 0 && b - a < 10 && cur.alt > 0) {
                val f = -a / (b - a)
                return (t - step + (step * f).toLong()) to (prev.alt + (cur.alt - prev.alt) * f)
            }
            prev = cur
        }
        return null
    }

    /** 가장 높이 뜰 때(남중)와 그 높이. */
    fun noon(lat: Double, lon: Double, midnight: Long): Pair<Long, Double> {
        var best = midnight; var top = -90.0
        var t = midnight
        while (t < midnight + 86_400_000L) {
            val alt = look(sun(days(t)), lat, lon, days(t)).alt
            if (alt > top) { top = alt; best = t }
            t += 60_000L
        }
        return best to top
    }
}
