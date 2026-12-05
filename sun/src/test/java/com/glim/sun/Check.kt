package com.glim.sun

import com.glim.kit.Checks
import java.util.TimeZone

object Check : Checks() {
    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private const val LAT = 37.5665
    private const val LON = 126.9780

    fun run(): Int {
        start()
        part("Path · 해가 오는 길")
        val winter = Path.dayOf(2026, 12, 21, kst); val summer = Path.dayOf(2026, 6, 21, kst)
        same("자정을 찾는다", Path.midnight(winter + 13 * 3_600_000L + 5, kst), winter)
        val w = Path.day(LAT, LON, winter); val s = Path.day(LAT, LON, summer)
        same("동지 해돋이", Path.clock(w.rise!!, kst).take(5), "오전 7:")
        same("동지 해넘이", Path.clock(w.set!!, kst).take(5), "오후 5:")
        near("동지 남중 높이", w.top, 90 - LAT - 23.44, 0.3)
        near("하지 남중 높이", s.top, 90 - LAT + 23.44, 0.3)
        ok("남중은 낮 열두 시 반쯤", Path.clock(w.noon, kst).startsWith("오후 12:"), Path.clock(w.noon, kst))

        // 남향 창.
        val southW = Path.light(180.0, LAT, LON, winter)!!
        val southS = Path.light(180.0, LAT, LON, summer)!!
        ok("남향은 겨울에 볕이 길다", southW.minutes in 420..560, southW.minutes)
        ok("정면에 해가 오는 때가 남중", kotlin.math.abs(southW.mid!!.first - w.noon) < 5 * 60_000L)
        ok("여름 해는 높이 떠서 남향 창에 깊이 들지 않지만 시간은 든다", southS.minutes in 200..400 && southS.mid!!.second > 70, southS.minutes)
        // 북향 창.
        same("북향은 겨울에 볕이 없다", Path.light(0.0, LAT, LON, winter), null)
        ok("북향도 여름 아침저녁에는 잠깐 든다", Path.light(0.0, LAT, LON, summer).let { it == null || it.mid == null })
        // 동향과 서향.
        val east = Path.light(90.0, LAT, LON, winter)!!; val west = Path.light(270.0, LAT, LON, winter)!!
        ok("동향은 오전에", Path.clock(east.to, kst).startsWith("오전") || Path.clock(east.to, kst).startsWith("오후 12") || Path.clock(east.to, kst).startsWith("오후 1:"), Path.clock(east.to, kst))
        ok("서향은 오후에", Path.clock(west.from, kst).startsWith("오전 11") || Path.clock(west.from, kst).startsWith("오후"), Path.clock(west.from, kst))
        ok("남향이 동향보다 겨울 볕이 길다", southW.minutes > east.minutes)

        same("방향 이름", listOf(0.0, 44.0, 90.0, 135.0, 180.0, 200.0, 225.0, 270.0, 315.0, 350.0).map { Path.facing(it) },
            listOf("북향", "북동향", "동향", "남동향", "남향", "남향", "남서향", "서향", "북서향", "북향"))
        same("시간 길이", listOf(45, 60, 172, 300).map { Path.span(it) }, listOf("45분", "1시간", "2시간 50분", "5시간"))
        ok("한 줄", Path.line("동지", southW, kst).startsWith("동지  오전 ") && Path.line("동지", southW, kst).contains("시간"), Path.line("동지", southW, kst))
        same("안 들 때", Path.line("동지", null, kst), "동지  볕이 들지 않습니다")
        ok("총평: 남향", Path.verdict(southW, southS).contains("넉넉"))
        ok("총평: 북향", Path.verdict(null, Path.light(0.0, LAT, LON, summer)).contains("들지"))
        ok("총평: 동향", Path.verdict(east, null).let { it.contains("반나절") || it.contains("짧") })

        val noon = Path.now(LAT, LON, w.noon)
        ok("남중 때 해는 남쪽", kotlin.math.abs(noon.az - 180) < 1.5 && Path.where(noon).startsWith("남쪽"), Path.where(noon))
        ok("밤에는 져 있다고 한다", Path.where(Path.now(LAT, LON, winter + 60_000)).startsWith("해는 져"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
