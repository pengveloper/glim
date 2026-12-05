package com.glim.sky

import com.glim.kit.Geo
import com.glim.kit.Sky
import com.glim.kit.World
import java.util.Calendar
import java.util.TimeZone

/**
 * 어느 곳, 어느 순간의 하늘 전체. 별·별자리·해·달·행성이 지금 어느 쪽 어느 높이에 있는지.
 *
 * 한 번 셈해 두면 고개를 돌리는 동안에는 그대로 씁니다. 하늘은 사 분에 일 도씩 돕니다.
 */
class Dome(val data: Chart.Data, val lat: Double, val lon: Double, val ms: Long, zone: TimeZone) {

    enum class Kind { SUN, MOON, PLANET, STAR, FIGURE }

    data class Thing(val name: String, val note: String, val kind: Kind, val mag: Double, val dir: World.Dir)

    /** 해가 지나는 길의 한 점. @param hour 정각이면 그 시(0~23), 아니면 −1. */
    data class Mark(val dir: World.Dir, val hour: Int)

    private val d = Sky.days(ms)
    private fun dir(eq: Sky.Eq): World.Dir = Sky.look(eq, lat, lon, d).let { World.Dir(it.az, it.alt) }

    /** [Chart.Data.stars] 와 같은 차례. */
    val stars: List<World.Dir> = data.stars.map { dir(it.eq) }
    val figures: List<List<List<World.Dir>>> = data.figures.map { f -> f.lines.map { l -> l.map { dir(it) } } }
    val centers: List<World.Dir> = data.figures.map { dir(it.center) }

    val sun: World.Dir = dir(Sky.sun(d))
    val moon: World.Dir = Sky.moonLook(lat, lon, d).let { World.Dir(it.az, it.alt) }
    /** 달이 얼마나 찼는지(0~1). */
    val moonLit: Double = Sky.moonLit(d).first

    val bodies: List<Thing> = buildList {
        add(Thing("해", if (sun.alt < -0.833) "지평선 아래 — 땅 너머 저쪽입니다" else "똑바로 보지 마세요", Kind.SUN, -26.7, sun))
        add(Thing("달", Sky.moonName(d) + " · ${Math.round(moonLit * 100)}%", Kind.MOON, -12.0 + (1 - moonLit) * 6, moon))
        for (p in Sky.Planet.values()) add(Thing(p.say, NOTE[p]!!, Kind.PLANET, MAG[p]!!, dir(Sky.planet(p, d))))
    }

    /** 오늘 해가 지나는 길. 이십 분 간격, 지평선 위만. */
    val sunPath: List<Mark> = buildList {
        val c = Calendar.getInstance(zone); c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val midnight = c.timeInMillis
        for (i in 0 until 72) {
            val t = midnight + i * 20 * 60_000L
            val l = Sky.look(Sky.sun(Sky.days(t)), lat, lon, Sky.days(t))
            if (l.alt > -1.0) add(Mark(World.Dir(l.az, l.alt), if (i % 3 == 0) i / 3 else -1))
        }
    }

    /** 이름이 있는 것 전부: 해·달·행성, 이름 있는 별, 별자리. */
    val things: List<Thing> = bodies +
        data.stars.indices.filter { data.stars[it].name.isNotEmpty() }.map { i -> data.stars[i].let { Thing(it.name, it.note, Kind.STAR, it.mag, stars[i]) } } +
        data.figures.indices.map { i -> Thing(data.figures[i].name + "자리", "", Kind.FIGURE, data.figures[i].rank.toDouble(), centers[i]) }

    /** 하늘이 얼마나 어두운지 한마디. 밤이면 빈 글. */
    fun dark(): String = when {
        sun.alt > -0.833 -> "낮 — 별은 저기 있지만 보이지 않습니다"
        sun.alt > -6 -> "해가 막 졌습니다"
        sun.alt > -12 -> "어스름"
        else -> ""
    }

    companion object {
        private val MAG = mapOf(Sky.Planet.MERCURY to 0.0, Sky.Planet.VENUS to -4.2, Sky.Planet.MARS to 0.6, Sky.Planet.JUPITER to -2.3, Sky.Planet.SATURN to 0.8)
        private val NOTE = mapOf(Sky.Planet.MERCURY to "해 곁에서만 잠깐 보입니다", Sky.Planet.VENUS to "샛별 · 개밥바라기",
            Sky.Planet.MARS to "붉은 행성", Sky.Planet.JUPITER to "가장 큰 행성 · 깜빡이지 않습니다", Sky.Planet.SATURN to "고리의 행성")

        fun where(d: World.Dir): String = if (d.alt < 0) "지평선 아래 ${Math.round(-d.alt)}°" else "${Geo.compass(d.az)}쪽 · 높이 ${Math.round(d.alt)}°"
    }
}
