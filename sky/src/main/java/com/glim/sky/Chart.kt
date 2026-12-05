package com.glim.sky

import com.glim.kit.Sky
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 별과 별자리 선의 목록. assets/sky.txt 를 읽습니다.
 *
 * 맨눈으로 보이는 별 천백 개 남짓과 여든여덟 별자리의 선이 들어 있습니다.
 * 자료는 d3-celestial(BSD-3-Clause, Olaf Frohn)에서 추렸고, tools/sky-data.py 가 만듭니다.
 */
object Chart {

    data class Star(val eq: Sky.Eq, val mag: Double, val name: String = "", val note: String = "")

    /** @param rank 1 이 가장 알아보기 쉬운 별자리. @param center 선들의 한가운데. */
    data class Figure(val id: String, val name: String, val rank: Int, val lines: List<List<Sky.Eq>>, val center: Sky.Eq)

    data class Data(val stars: List<Star>, val figures: List<Figure>)

    /**
     * @param days 2000년 1월 1일 정오부터의 날수. 자료는 2000년 기준이라 지금의 자리로 옮깁니다(세차).
     */
    fun parse(text: String, days: Double): Data {
        val stars = ArrayList<Star>()
        val figures = ArrayList<Figure>()
        var head: List<String>? = null
        var lines = ArrayList<List<Sky.Eq>>()
        fun eq(ra: String, dec: String): Sky.Eq? {
            val r = ra.toIntOrNull() ?: return null
            val d = dec.toIntOrNull() ?: return null
            return Sky.precess(Sky.Eq(r / 1000.0, d / 1000.0), days)
        }
        fun flush() {
            val h = head ?: return
            if (lines.isNotEmpty()) figures.add(Figure(h[0], h.getOrElse(1) { h[0] }, h.getOrNull(2)?.toIntOrNull() ?: 3, lines, center(lines)))
            head = null; lines = ArrayList()
        }
        for (raw in text.lineSequence()) {
            if (raw.length < 3 || raw[0] == '#') continue
            val body = raw.substring(2)
            when (raw[0]) {
                'S' -> {
                    val tab = body.indexOf('\t')
                    val p = (if (tab < 0) body else body.substring(0, tab)).split(' ')
                    if (p.size < 3) continue
                    val e = eq(p[0], p[1]) ?: continue
                    val label = if (tab < 0) "" else body.substring(tab + 1)
                    stars.add(Star(e, (p[2].toIntOrNull() ?: continue) / 10.0, label.substringBefore('|'), label.substringAfter('|', "")))
                }
                'C' -> { flush(); head = body.split('|') }
                'L' -> {
                    val pts = body.split(' ').mapNotNull { v -> val c = v.split(','); if (c.size == 2) eq(c[0], c[1]) else null }
                    if (pts.size >= 2) lines.add(pts)
                }
            }
        }
        flush()
        return Data(stars, figures)
    }

    /** 점들의 한가운데. 하늘은 둥글어서 각도를 그냥 평균 내면 안 됩니다. 방향을 더해 다시 각도로. */
    fun center(lines: List<List<Sky.Eq>>): Sky.Eq {
        var x = 0.0; var y = 0.0; var z = 0.0
        for (l in lines) for (p in l) {
            val r = Math.toRadians(p.ra); val d = Math.toRadians(p.dec)
            x += cos(d) * cos(r); y += cos(d) * sin(r); z += sin(d)
        }
        val n = sqrt(x * x + y * y + z * z)
        if (n < 1e-9) return Sky.Eq(0.0, 0.0)
        val ra = Math.toDegrees(atan2(y, x))
        return Sky.Eq(if (ra < 0) ra + 360 else ra, Math.toDegrees(asin((z / n).coerceIn(-1.0, 1.0))))
    }
}
