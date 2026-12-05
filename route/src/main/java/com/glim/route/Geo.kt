package com.glim.route

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 땅 위의 거리와 방위.
 *
 * 길 안내에서 알아야 하는 것은 세 가지뿐입니다. 다음 회전까지 몇 미터인가, 그쪽이 어느
 * 방위인가, 내가 길에서 얼마나 벗어났는가. 지도를 그리지 않으므로 투영도 타일도 필요
 * 없고, 이 세 가지만 정확하면 됩니다.
 *
 * 거리는 하버사인으로 구합니다. 몇 킬로미터 안에서는 오차가 한 뼘도 안 되고, 계산이
 * 가벼워 263 mAh 배터리에 부담이 없습니다. 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Geo {

    /** 지구 반지름(m). */
    const val R = 6371008.8

    data class At(val lat: Double, val lon: Double)

    private const val D2R = Math.PI / 180.0
    private const val R2D = 180.0 / Math.PI

    /** 두 점 사이 거리(m). */
    fun meters(a: At, b: At): Double {
        val dLat = (b.lat - a.lat) * D2R
        val dLon = (b.lon - a.lon) * D2R
        val la = a.lat * D2R
        val lb = b.lat * D2R
        val h = sin(dLat / 2).let { it * it } + cos(la) * cos(lb) * sin(dLon / 2).let { it * it }
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    /** [a] 에서 [b] 를 바라보는 방위(0 북, 90 동, 시계 방향). */
    fun bearing(a: At, b: At): Double {
        val la = a.lat * D2R
        val lb = b.lat * D2R
        val dLon = (b.lon - a.lon) * D2R
        val y = sin(dLon) * cos(lb)
        val x = cos(la) * sin(lb) - sin(la) * cos(lb) * cos(dLon)
        return norm(atan2(y, x) * R2D)
    }

    /** 0 이상 360 미만으로 접습니다. */
    fun norm(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0) d += 360.0
        return d
    }

    /**
     * 두 방위의 차이를 -180..180 으로. 왼쪽이 음수, 오른쪽이 양수입니다.
     * 머리를 돌릴 때 화살표가 어느 쪽으로 얼마나 돌아야 하는지에 씁니다.
     */
    fun delta(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180) d -= 360.0
        if (d < -180) d += 360.0
        return d
    }

    /**
     * 선분 [a]–[b] 위에서 [p] 에 가장 가까운 점과, 그 점이 선분의 몇 할 지점인지.
     * 짧은 거리에서는 평면으로 봐도 됩니다. 위도에 따라 경도 한 도의 길이가 달라지므로
     * 경도 쪽만 cos(위도) 로 줄여 씁니다.
     */
    fun nearest(p: At, a: At, b: At): Pair<At, Double> {
        val k = cos(((a.lat + b.lat) / 2) * D2R)
        val ax = a.lon * k; val ay = a.lat
        val bx = b.lon * k; val by = b.lat
        val px = p.lon * k; val py = p.lat
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return a to 0.0
        val t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / len2))
        return At(ay + t * dy, (ax + t * dx) / k) to t
    }

    /** 길(점들의 줄)에서 [p] 까지의 수직 거리(m). 이탈 판정에 씁니다. */
    fun offLine(p: At, line: List<At>): Double {
        if (line.isEmpty()) return Double.MAX_VALUE
        if (line.size == 1) return meters(p, line[0])
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            val (q, _) = nearest(p, line[i], line[i + 1])
            val d = meters(p, q)
            if (d < best) best = d
        }
        return best
    }

    /**
     * 길 위에서 [p] 가 어디쯤인지 — 줄의 시작부터 잰 거리(m)와, 그 자리의 수직 거리.
     * 걷다가 한 구간을 건너뛰어도 자리를 잃지 않게 길 전체에서 가장 가까운 자리를 찾습니다.
     */
    data class Spot(val along: Double, val off: Double, val leg: Int)

    fun snap(p: At, line: List<At>): Spot {
        if (line.size < 2) return Spot(0.0, if (line.isEmpty()) Double.MAX_VALUE else meters(p, line[0]), 0)
        var run = 0.0
        var best = Spot(0.0, Double.MAX_VALUE, 0)
        for (i in 0 until line.size - 1) {
            val segLen = meters(line[i], line[i + 1])
            val (q, t) = nearest(p, line[i], line[i + 1])
            val off = meters(p, q)
            if (off < best.off) best = Spot(run + segLen * t, off, i)
            run += segLen
        }
        return best
    }

    /** 길의 전체 길이(m). */
    fun length(line: List<At>): Double {
        var s = 0.0
        for (i in 0 until line.size - 1) s += meters(line[i], line[i + 1])
        return s
    }

    /**
     * 길 위 [along] 미터 지점에서의 진행 방위. 그 자리에서 앞쪽 [look] 미터를 보고 잽니다.
     * 바로 앞 점만 보면 길이 꺾이는 자리에서 방위가 홱 튑니다.
     */
    fun heading(line: List<At>, along: Double, look: Double = 15.0): Double? {
        if (line.size < 2) return null
        val a = pointAt(line, along) ?: return null
        val b = pointAt(line, along + look) ?: line.last()
        if (meters(a, b) < 0.5) return null
        return bearing(a, b)
    }

    /** 길 위 [along] 미터 지점의 좌표. 길보다 멀면 끝점. */
    fun pointAt(line: List<At>, along: Double): At? {
        if (line.isEmpty()) return null
        if (along <= 0) return line[0]
        var run = 0.0
        for (i in 0 until line.size - 1) {
            val seg = meters(line[i], line[i + 1])
            if (run + seg >= along) {
                val t = if (seg == 0.0) 0.0 else (along - run) / seg
                return At(line[i].lat + (line[i + 1].lat - line[i].lat) * t,
                    line[i].lon + (line[i + 1].lon - line[i].lon) * t)
            }
            run += seg
        }
        return line.last()
    }

    /** 사람에게 읽히는 거리. 안경에서는 짧게 — "80 m", "1.2 km". */
    fun say(m: Double): String = when {
        m < 0 -> "0 m"
        m < 10 -> "${(m / 5).toInt() * 5} m"
        m < 1000 -> "${((m + 5) / 10).toInt() * 10} m"
        m < 10000 -> String.format("%.1f km", m / 1000.0)
        else -> "${(m / 1000).toInt()} km"
    }

    /** 방위를 여덟 방향 한글로. 길 이름이 없을 때 "북동쪽으로" 처럼 씁니다. */
    fun compass(deg: Double): String {
        val names = listOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
        return names[(((norm(deg) + 22.5) / 45).toInt()) % 8]
    }

    /** 두 방위가 [within] 도 안쪽으로 같은 쪽인지. */
    fun near(a: Double, b: Double, within: Double): Boolean = abs(delta(a, b)) <= within
}
