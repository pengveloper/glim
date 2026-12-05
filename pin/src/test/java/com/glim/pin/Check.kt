package com.glim.pin

import com.glim.kit.Checks
import com.glim.kit.Geo
import kotlin.math.cos
import kotlin.math.sin

object Check : Checks() {
    private val home = Geo.At(37.5745, 126.9590)
    private fun step(from: Geo.At, bearing: Double, m: Double): Geo.At {
        val r = Math.toRadians(bearing)
        return Geo.At(from.lat + m * cos(r) / 111_320.0, from.lon + m * sin(r) / (111_320.0 * cos(Math.toRadians(from.lat))))
    }

    fun run(): Int {
        start()
        part("Pins · 자리에 박기")
        var all = Pins.add(emptyList(), "  골목   안쪽 국숫집 ", step(home, 90.0, 100.0), 45.0, 1000)
        all = Pins.add(all, "차 3층 기둥 B7", home, 180.0, 2000)
        all = Pins.add(all, "초인종 고장", step(home, 0.0, 30.0), null, 3000)
        same("다듬어 넣는다", all.last().text, "골목 안쪽 국숫집")
        same("빈 글은 박지 않는다", Pins.add(all, "  ", home, null, 4000).size, 3)
        same("적었다 읽으면 같다", Pins.read(Pins.write(all)).map { it.copy(at = Geo.At(Math.round(it.at.lat * 1e6) / 1e6, Math.round(it.at.lon * 1e6) / 1e6)) },
            all.map { it.copy(at = Geo.At(Math.round(it.at.lat * 1e6) / 1e6, Math.round(it.at.lon * 1e6) / 1e6)) })
        same("깨진 줄은 건너뛴다", Pins.read("x\n1\tabc\t2\t-\t0\t글\n5\t37.5\t127.0\t-\t9\t살아남음").map { it.text }, listOf("살아남음"))
        same("지운다", Pins.drop(all, 2000).map { it.text }, listOf("초인종 고장", "골목 안쪽 국숫집"))

        same("가까운 것부터", Pins.sorted(all, home).map { it.text }, listOf("차 3층 기둥 B7", "초인종 고장", "골목 안쪽 국숫집"))
        same("둘레의 것만", Pins.sorted(all, home, 50.0).size, 2)

        val noodle = all.last(); val car = all[1]; val bell = all[0]
        same("동쪽에 있는 못, 북쪽을 보고 있으면 오른쪽", Pins.arrow(noodle, home, 0.0), "→")
        same("그쪽을 보면 앞", Pins.arrow(noodle, home, 90.0), "↑")
        same("등지고 있으면 뒤", Pins.arrow(noodle, home, 270.0), "↓")
        same("비스듬히", Pins.arrow(noodle, home, 45.0), "↗")
        same("방위를 모르면 동서남북으로", Pins.arrow(noodle, home, null), "동")
        // 그 자리에 와 있으면 박을 때 보던 쪽을 가리킵니다.
        same("제자리에서는 보던 쪽", Pins.arrow(car, step(home, 30.0, 5.0), 180.0), "↑")
        same("제자리에서 다른 데를 보면", Pins.arrow(car, home, 90.0), "→")
        same("보던 쪽을 모르는 못은 점으로", Pins.arrow(bell, step(home, 0.0, 28.0), 10.0), "●")

        same("거리 말", listOf(3.0, 37.0, 420.0, 2340.0).map { Pins.far(it) }, listOf("여기", "35m", "420m", "2.3km"))
        ok("한 줄", Pins.row(noodle, home, 0.0, true).startsWith("▸→ 100m  골목"), Pins.row(noodle, home, 0.0, true))
        ok("정면에 있는지", Pins.facing(noodle, home, 80.0) && !Pins.facing(noodle, home, 140.0) && !Pins.facing(noodle, home, null))
        ok("제자리에서는 보던 쪽이 정면", Pins.facing(car, home, 170.0) && !Pins.facing(car, home, 0.0))

        part("Pins · 가까이 가면 알리기")
        val day = 86_400_000L
        var (hit, told) = Pins.arrived(all, step(home, 90.0, 80.0), 10.0, emptyMap(), day)
        same("가까이 온 못을 알린다", hit.map { it.text }, listOf("골목 안쪽 국숫집"))
        same("곧바로 또 알리지 않는다", Pins.arrived(all, step(home, 90.0, 85.0), 10.0, told, day + 60_000).first.size, 0)
        same("한참 뒤 다시 오면 알린다", Pins.arrived(all, step(home, 90.0, 85.0), 10.0, told, day + Pins.QUIET_MS + 1).first.size, 1)
        same("멀면 알리지 않는다", Pins.arrived(all, step(home, 90.0, 300.0), 10.0, emptyMap(), day).first.size, 0)
        same("자리가 흐릿하면 가만히 있는다", Pins.arrived(all, step(home, 90.0, 80.0), 90.0, emptyMap(), day).first.size, 0)
        same("방금 박은 못을 바로 알리지 않는다", Pins.arrived(Pins.add(emptyList(), "방금", home, null, day), home, 5.0, emptyMap(), day + 5000).first.size, 0)
        same("여럿이면 가까운 것부터", Pins.arrived(all, step(home, 0.0, 10.0), 5.0, emptyMap(), day).first.map { it.text }, listOf("차 3층 기둥 B7", "초인종 고장"))

        same("언제 박았는지", listOf(0L, day, 5 * day, 70 * day, 800 * day).map { Pins.age(0, it) }, listOf("오늘", "어제", "5일 전", "2달 전", "2년 전"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
