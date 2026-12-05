package com.glim.sun

import com.glim.kit.Geo
import com.glim.kit.Sky
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/**
 * 해 길 — 이 방향으로 해가 언제 오는지.
 *
 * 집을 보러 가면 "남향이에요" 라는 말을 듣습니다. 정말 남향인지, 겨울 오후에도 해가
 * 드는지는 살아 봐야 압니다. 여기서는 창 앞에 서서 밖을 보고 탭하면, 오늘과 동지와
 * 하지에 그 창으로 해가 드는 시간이 나옵니다. 앞 건물이 가리는지도 볼 수 있습니다 —
 * 그 시각의 해 높이까지 고개를 들어 보면 됩니다.
 */
object Path {

    /** 창이 보는 쪽에서 이 각 안에 해가 있어야 볕이 듭니다(도). 더 비스듬하면 창틀에 걸립니다. */
    const val SPREAD = 75.0
    /** 이보다 낮은 해는 대개 앞 건물이나 산에 가립니다(도). */
    const val LOW = 5.0

    data class Day(val rise: Long?, val set: Long?, val noon: Long, val top: Double)

    /** 그 시각이 든 날의 현지 자정. */
    fun midnight(ms: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone); c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun dayOf(y: Int, month: Int, day: Int, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone); c.clear(); c.set(y, month - 1, day); return c.timeInMillis
    }

    fun day(lat: Double, lon: Double, midnight: Long): Day {
        val (r, s) = Sky.riseSet(lat, lon, midnight)
        val (n, top) = Sky.noon(lat, lon, midnight)
        return Day(r, s, n, top)
    }

    fun now(lat: Double, lon: Double, ms: Long): Sky.Look = Sky.look(Sky.sun(Sky.days(ms)), lat, lon, Sky.days(ms))

    /** @param from 볕이 들기 시작하는 때. @param mid 창 정면에 해가 올 때와 그 높이. */
    data class Light(val from: Long, val to: Long, val mid: Pair<Long, Double>?) {
        val minutes: Int get() = ((to - from) / 60_000L).toInt()
    }

    /** 이쪽을 보는 창으로 그날 볕이 드는 시간. 안 들면 null. */
    fun light(facing: Double, lat: Double, lon: Double, midnight: Long): Light? {
        var from = 0L; var to = 0L
        var t = midnight
        while (t < midnight + 86_400_000L) {
            val l = Sky.look(Sky.sun(Sky.days(t)), lat, lon, Sky.days(t))
            if (l.alt >= LOW && abs(Geo.delta(facing, l.az)) <= SPREAD) { if (from == 0L) from = t; to = t }
            t += 120_000L
        }
        if (from == 0L || to - from < 10 * 60_000L) return null
        return Light(from, to, Sky.sunAt(facing, lat, lon, midnight)?.takeIf { it.second >= LOW })
    }

    /** 오전 7:05. */
    fun clock(ms: Long, zone: TimeZone): String {
        val c = Calendar.getInstance(zone); c.timeInMillis = ms
        val h = c.get(Calendar.HOUR_OF_DAY)
        return (if (h < 12) "오전 " else "오후 ") + (if (h % 12 == 0) 12 else h % 12) + ":%02d".format(c.get(Calendar.MINUTE))
    }

    fun span(minutes: Int): String = if (minutes < 60) "${minutes}분" else "${minutes / 60}시간" + (if (minutes % 60 >= 5) " ${minutes % 60 / 5 * 5}분" else "")

    /** 창이 보는 쪽의 이름. */
    fun facing(deg: Double): String = listOf("북향", "북동향", "동향", "남동향", "남향", "남서향", "서향", "북서향")[(Geo.norm(deg + 22.5) / 45).toInt() % 8]

    /** 한 줄: "동지  오전 10:20–오후 3:10 · 4시간 50분" 또는 "동지  볕이 들지 않습니다". */
    fun line(name: String, l: Light?, zone: TimeZone): String =
        if (l == null) "$name  볕이 들지 않습니다" else "$name  ${clock(l.from, zone)}–${clock(l.to, zone)} · ${span(l.minutes)}"

    /** 이 집의 볕에 대한 한마디. 겨울 볕이 가장 귀합니다. */
    fun verdict(winter: Light?, summer: Light?): String = when {
        winter == null && summer == null -> "한 해 내내 볕이 거의 들지 않는 방향입니다"
        winter == null -> "겨울에는 볕이 들지 않습니다"
        winter.minutes >= 300 -> "겨울에도 볕이 넉넉히 듭니다"
        winter.minutes >= 150 -> "겨울 볕이 반나절쯤 듭니다"
        else -> "겨울 볕이 짧습니다"
    }

    /** 해가 지금 어디 있는지 한 줄. */
    fun where(l: Sky.Look): String = if (l.alt < -0.833) "해는 져 있습니다 (지평선 아래 ${Math.round(-l.alt)}°)"
        else "${Geo.compass(l.az)}쪽 ${Math.round(l.az)}° · 높이 ${Math.round(l.alt)}°"
}
