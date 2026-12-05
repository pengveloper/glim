package com.glim.sky

import com.glim.kit.Checks
import com.glim.kit.Sky
import com.glim.kit.World
import java.io.File
import java.util.Calendar
import java.util.TimeZone

object Check : Checks() {
    private const val LAT = 37.5665
    private const val LON = 126.9780
    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long {
        val c = Calendar.getInstance(kst); c.clear(); c.set(y, mo - 1, d, h, mi); return c.timeInMillis
    }
    private fun asset(): String = listOf("sky/src/main/assets/sky.txt", "src/main/assets/sky.txt").map { File(it) }.first { it.exists() }.readText()

    fun run(): Int {
        start()
        part("Chart · 별과 별자리 선")
        val winter = at(2026, 1, 15, 21)
        val data = Chart.parse(asset(), Sky.days(winter))
        ok("별이 천 개 넘게", data.stars.size in 1000..1400, data.stars.size)
        same("여든여덟 별자리(뱀자리는 둘로 나뉘어 여든아홉)", data.figures.size, 89)
        same("이름 있는 별", data.stars.count { it.name.isNotEmpty() }, 51)
        ok("밝기가 말이 된다", data.stars.all { it.mag in -2.0..7.0 })
        val ori = data.figures.first { it.id == "Ori" }
        same("우리말 이름", ori.name, "오리온")
        val betel = data.stars.first { it.name == "베텔게우스" }
        ok("오리온의 선이 베텔게우스를 지난다", ori.lines.any { l -> l.any { Sky.apart(it, betel.eq) < 0.05 } })
        val dubhe = data.stars.first { it.name == "두베" }
        ok("큰곰의 선이 두베를 지난다", data.figures.first { it.id == "UMa" }.lines.any { l -> l.any { Sky.apart(it, dubhe.eq) < 0.05 } })
        ok("선 한 마디가 터무니없이 길지 않다", data.figures.all { f -> f.lines.all { l -> l.zipWithNext().all { (a, b) -> Sky.apart(a, b) < 32.0 } } })
        ok("선의 끝마다 별이 있다", data.figures.sumOf { f -> f.lines.sumOf { l -> l.count { p -> data.stars.none { Sky.apart(it.eq, p) < 0.1 } } } } < 12)
        ok("오리온의 한가운데는 허리띠에서 멀지 않다(들어 올린 팔 때문에 조금 위)", Sky.apart(ori.center, data.stars.first { it.name == "알닐람" }.eq) < 10.0, Sky.apart(ori.center, data.stars.first { it.name == "알닐람" }.eq))
        ok("세차로 조금 옮겨졌다", Sky.apart(betel.eq, Sky.Eq(5.9195 * 15, 7.407)) in 0.2..0.5, Sky.apart(betel.eq, Sky.Eq(5.9195 * 15, 7.407)))
        same("북쪽을 건너는 한가운데", Math.round(Chart.center(listOf(listOf(Sky.Eq(350.0, 0.0), Sky.Eq(10.0, 0.0)))).ra).toInt() % 360, 0)
        same("빈 글", Chart.parse("# 없음\n", 0.0).stars.size, 0)
        same("깨진 줄은 건너뛴다", Chart.parse("S x y z\nS 1000 2000 15\nC Tst|시험|1\nL 0,0\nL 0,0 1000,0\nX ??\n", 0.0).let { it.stars.size to it.figures[0].lines.size }, 1 to 1)

        part("Dome · 서울의 하늘")
        val dome = Dome(data, LAT, LON, winter, kst)
        fun thing(n: String) = dome.things.first { it.name.startsWith(n) }
        ok("겨울 저녁 오리온은 남동쪽", thing("오리온").dir.let { it.alt in 30.0..55.0 && it.az in 110.0..175.0 }, thing("오리온").dir)
        ok("북극성은 북쪽, 위도만큼", thing("북극성").dir.let { (it.az < 2 || it.az > 358) && kotlin.math.abs(it.alt - LAT) < 1.0 }, thing("북극성").dir)
        ok("작은곰은 북쪽 하늘", thing("작은곰").dir.let { it.alt > 20 && (it.az < 25 || it.az > 335) }, thing("작은곰").dir)
        same("해·달·행성 일곱", dome.bodies.size, 7)
        ok("밤이라 해는 땅 너머", dome.sun.alt < -30 && dome.bodies[0].note.contains("지평선 아래"))
        ok("별과 자리의 수가 맞는다", dome.stars.size == data.stars.size && dome.figures.size == 89 && dome.centers.size == 89)
        same("밤에는 어둡다", dome.dark(), "")

        val noon = Dome(data, LAT, LON, at(2026, 6, 21, 12, 30), kst)
        ok("낮", noon.dark().startsWith("낮") && noon.bodies[0].note.contains("똑바로"))
        val twelve = noon.sunPath.first { it.hour == 12 }
        ok("하지 정오의 해는 남쪽 높이", twelve.dir.alt > 70 && twelve.dir.az in 140.0..200.0, twelve.dir)
        ok("해 길은 동에서 서로", noon.sunPath.first().dir.az < 70 && noon.sunPath.last().dir.az > 290)
        ok("정각마다 표시", noon.sunPath.count { it.hour >= 0 } in 14..16, noon.sunPath.count { it.hour >= 0 })
        ok("겨울 해 길은 짧고 낮다", dome.sunPath.size < noon.sunPath.size && dome.sunPath.maxOf { it.dir.alt } < 35)
        same("어디", Dome.where(World.Dir(182.0, 43.6)), "남쪽 · 높이 44°")
        same("땅 너머", Dome.where(World.Dir(10.0, -25.2)), "지평선 아래 25°")

        part("Scope · 짚기, 맞추기, 찾기")
        same("별을 똑바로 보면 그 별", Scope.pick(dome, thing("베텔게우스").dir)!!.name, "베텔게우스")
        same("허리띠 가운데", Scope.pick(dome, thing("알닐람").dir)!!.name, "알닐람")
        same("행성은 조금 빗겨 봐도", Scope.pick(dome, thing("목성").dir.let { World.Dir(it.az + 5, it.alt - 2) })!!.name, "목성")
        val empty = World.Dir(thing("오리온").dir.az - 9, thing("오리온").dir.alt + 2)
        ok("별이 없는 데서는 둘레의 별자리", Scope.pick(dome, empty)?.kind.let { it == Dome.Kind.FIGURE || it == Dome.Kind.STAR }, Scope.pick(dome, empty))
        ok("아무것도 없으면 null", Scope.pick(Dome(Chart.Data(emptyList(), emptyList()), LAT, LON, winter, kst), World.Dir(0.0, -80.0)) == null)

        val cands = Scope.fitCandidates(dome, thing("시리우스").dir.alt)
        ok("맞출 후보에 시리우스", cands.any { it.name == "시리우스" } && cands.size <= 6, cands.map { it.name })
        ok("밝은 차례", cands.zipWithNext().all { (a, b) -> a.mag <= b.mag })
        ok("해는 후보가 아니다", Scope.fitCandidates(noon, noon.sun.alt).none { it.kind == Dome.Kind.SUN })
        ok("별자리도 후보가 아니다", cands.none { it.kind == Dome.Kind.FIGURE })
        ok("귀띔", Scope.brightest(dome).let { it.size == 4 && it.none { t -> t.kind == Dome.Kind.SUN } })

        val targets = Scope.targets(dome)
        ok("찾을 것에 해·달·행성이 늘 있다", targets.take(7).map { it.name } == dome.bodies.map { it.name })
        ok("겨울 밤에는 오리온을 찾을 수 있다", targets.any { it.name == "오리온자리" })
        ok("져 있는 별자리는 빼고", targets.filter { it.kind == Dome.Kind.FIGURE }.all { it.dir.alt > 12 })
        ok("밝을수록 큰 점", Scope.radius(-1.4) > Scope.radius(1.0) && Scope.radius(1.0) > Scope.radius(4.0) && Scope.radius(9.0) > 0.5f)
        same("시간 돌림", listOf(0, 30, -90, 240).map { Scope.shift(it) }, listOf("", "+30분", "−1시간30분", "+4시간"))

        // 그려 보기: 오리온을 보면 그 선과 별들이 화면 안에 들어옵니다.
        val eye = World.Eye(thing("오리온").dir.az, thing("오리온").dir.alt, 0.0, 480f, 640f)
        val i = data.figures.indexOfFirst { it.id == "Ori" }
        val pts = dome.figures[i].flatten().mapNotNull { eye.at(it) }
        // 오리온은 위아래로 이십 도가 넘어서 시야 25도의 렌즈에 다 들어오지 않습니다. 창으로 내다보듯 훑어봅니다.
        ok("오리온을 보면 선의 점들이 절반쯤 화면 안", pts.count { eye.inside(it) } >= pts.size * 0.4, "${pts.count { eye.inside(it) }}/${pts.size}")
        ok("등 뒤의 별은 그리지 않는다", eye.at(World.Dir(thing("오리온").dir.az + 180, 0.0)) == null)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
