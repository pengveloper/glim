package com.glim.star

import com.glim.kit.Checks
import com.glim.kit.Sky
import java.util.Calendar
import java.util.TimeZone

object Check : Checks() {
    private const val LAT = 37.5665
    private const val LON = 126.9780
    private fun kst(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul")); c.clear(); c.set(y, mo - 1, d, h, mi); return c.timeInMillis
    }
    private fun eq(name: String) = Stars.ALL.first { it.name.startsWith(name) }.let { Sky.Eq(it.ra * 15, it.dec) }
    private fun gap(a: String, b: String) = Sky.apart(eq(a), eq(b))

    fun run(): Int {
        start()
        part("Stars · 별 사이의 거리로 목록 확인")
        near("북두칠성 국자 끝 두 별", gap("두베", "메라크"), 5.4, 0.3)
        near("그 줄을 다섯 배 늘이면 북극성", gap("두베", "북극성"), 28.7, 0.8)
        near("오리온 허리띠의 폭", gap("알니타크", "민타카"), 2.7, 0.3)
        near("베텔게우스에서 리겔", gap("베텔게우스", "리겔"), 18.6, 0.5)
        near("여름의 대삼각형: 직녀–견우", gap("베가", "알타이르"), 34.2, 0.5)
        near("직녀–데네브", gap("베가", "데네브"), 23.8, 0.5)
        near("견우–데네브", gap("알타이르", "데네브"), 38.0, 0.5)
        near("겨울의 대삼각형: 시리우스–프로키온", gap("시리우스", "프로키온"), 25.7, 0.5)
        near("시리우스–베텔게우스", gap("시리우스", "베텔게우스"), 27.1, 0.5)
        near("쌍둥이", gap("카스토르", "폴룩스"), 4.5, 0.3)
        near("가을의 대사각형 한 변", gap("마르카브", "셰아트"), 12.9, 0.5)
        ok("이름이 겹치지 않는다", Stars.ALL.map { it.name }.toSet().size == Stars.ALL.size)
        ok("값이 말이 된다", Stars.ALL.all { it.ra in 0.0..24.0 && it.dec in -90.0..90.0 && it.mag in -2.0..4.0 })

        part("Stars · 서울의 밤하늘")
        val winter = Stars.sky(LAT, LON, kst(2026, 1, 15, 21))
        fun w(n: String) = winter.first { it.name.startsWith(n) }
        ok("겨울 저녁 오리온은 남동쪽 하늘에", w("베텔게우스").at.let { it.alt in 40.0..62.0 && it.az in 110.0..180.0 }, w("베텔게우스").at)
        ok("시리우스는 그 아래", w("시리우스").at.let { it.alt in 12.0..35.0 && it.az in 110.0..165.0 }, w("시리우스").at)
        ok("북극성은 언제나 북쪽, 위도만큼 높이", w("북극성").at.let { (it.az < 2 || it.az > 358) && kotlin.math.abs(it.alt - LAT) < 1 }, w("북극성").at)
        ok("여름 별 직녀성은 겨울 저녁에 낮거나 져 있다", w("베가").at.alt < 15, w("베가").at)
        ok("충 무렵의 목성은 쌍둥이자리에", Sky.apart(w("목성").at, w("폴룩스").at) < 12, Sky.apart(w("목성").at, w("폴룩스").at))
        ok("밤이라 해는 지평선 아래", w("해").at.alt < -30)
        same("떠 있는 것 중 가장 밝은 것(달이 없으면 목성)", Stars.up(winter).first { it.kind != Stars.Kind.MOON }.name, "목성")

        val summer = Stars.sky(LAT, LON, kst(2026, 8, 10, 22))
        fun s(n: String) = summer.first { it.name.startsWith(n) }
        ok("여름 밤 직녀성은 머리 위", s("베가").at.alt > 75, s("베가").at)
        ok("견우성은 남쪽 높이", s("알타이르").at.let { it.alt in 50.0..65.0 && it.az in 130.0..200.0 }, s("알타이르").at)
        ok("전갈의 심장은 남서쪽 낮게", s("안타레스").at.let { it.alt in 5.0..25.0 && it.az in 190.0..230.0 }, s("안타레스").at)
        ok("오리온은 져 있다", s("리겔").at.alt < 0)

        part("Stars · 보는 쪽에서 찾기")
        same("똑바로 보면 그 별", Stars.nearest(summer, s("베가").at)!!.name, "베가·직녀성")
        same("조금 빗겨 봐도", Stars.nearest(summer, Sky.Look(s("알타이르").at.az + 4, s("알타이르").at.alt - 3))!!.name, "알타이르·견우성")
        ok("아무것도 없는 데는 없다고", Stars.nearest(listOf(s("베가")), Sky.Look(Sky.days(0).let { 0.0 }, 20.0)) == null)
        ok("져 있는 것은 고르지 않는다", Stars.nearest(summer, Sky.Look(s("리겔").at.az, 2.0))?.name != "리겔")
        // 허리띠 세 별 가운데를 보면 가장 밝은 가운데 별.
        same("붙어 있으면 밝고 가까운 쪽", Stars.nearest(winter, w("알닐람").at)!!.name, "알닐람")
        ok("높이로 후보를 추린다", Stars.atHeight(summer, s("베가").at.alt).any { it.name.startsWith("베가") })
        ok("후보는 밝은 것만", Stars.atHeight(summer, 40.0).all { it.mag <= 1.7 })

        same("길잡이", Stars.guide(Sky.Look(100.0, 20.0), Sky.Look(140.0, 35.0)), "오른쪽 40° · 위로 15°")
        same("북쪽을 넘어", Stars.guide(Sky.Look(350.0, 40.0), Sky.Look(10.0, 38.0)), "오른쪽 20°")
        same("왼쪽 아래", Stars.guide(Sky.Look(100.0, 50.0), Sky.Look(70.0, 20.0)), "왼쪽 30° · 아래로 30°")
        same("다 왔으면", Stars.guide(Sky.Look(100.0, 50.0), Sky.Look(102.0, 51.0)), "거기입니다")
        same("어디", Stars.where(Sky.Look(182.0, 43.6)), "남쪽 · 높이 44°")
        same("져 있으면", Stars.where(Sky.Look(10.0, -5.0)), "지평선 아래")
        ok("낮과 밤", Stars.dark(30.0).startsWith("낮") && Stars.dark(-3.0).contains("막 졌") && Stars.dark(-20.0).isEmpty())
        same("밝기 말", listOf(-4.2, -1.4, 1.0, 2.0, 3.1).map { Stars.bright(it) }, listOf("아주 밝음", "밝음", "잘 보임", "보통", "어두운 편"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
