package com.glim.glance

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Glance · 말할 때와 조용할 때")
        same("한 줄로 다듬는다", Glance.line("\"오른쪽에 오래된 빵집.\"\n그리고 다른 말"), "오른쪽에 오래된 빵집")
        ok("없음은 조용히", Glance.line("없음") == null && Glance.line(" 없음. ") == null && Glance.line("") == null && Glance.line("없 음") == null)
        ok("길면 자른다", Glance.line("가".repeat(100))!!.length == 48)

        ok("같은 가게를 다르게 말한 것", Glance.alike("오른쪽에 성심당 빵집", "성심당 빵집이 보입니다"))
        ok("다른 것은 다르다", !Glance.alike("오른쪽에 성심당 빵집", "앞에 계단이 있습니다"))
        ok("자리만 같고 물건이 다르면 다르다", !Glance.alike("왼쪽에 꽃집", "왼쪽에 빵집"))
        ok("자리가 달라도 같은 물건이면 같다", Glance.alike("왼쪽에 꽃집", "꽃집이 오른쪽에 있어요"))
        ok("빈 글은 같다고 하지 않는다", !Glance.alike("", "빵집"))

        var st = Glance.State()
        ok("처음에는 바로 본다", Glance.due(st, 0.0, 10_000))
        st = Glance.shot(st, 0.0, 10_000)
        ok("보는 중에는 또 보지 않는다", !Glance.due(st, 0.0, 30_000))
        var (s, l) = Glance.answered(st, "왼쪽에 꽃집", 12_000)
        same("말할 것이 있으면 띄운다", l, "왼쪽에 꽃집")
        st = s
        ok("곧바로는 또 보지 않는다", !Glance.due(Glance.moved(st, 13_000), 0.0, 13_000))
        ok("가만히 서 있으면 보지 않는다", !Glance.due(st, 0.0, 30_000))
        ok("걷고 있으면 본다", Glance.due(Glance.moved(st, 29_000), 0.0, 30_000))
        ok("서 있어도 고개를 돌리면 본다", Glance.due(st, 50.0, 30_000))
        ok("조금 돌린 것으로는 아니다", !Glance.due(st, 20.0, 30_000))
        ok("북쪽을 넘어 돌려도", Glance.due(Glance.shot(st, 350.0, 20_000).copy(busy = false), 30.0, 40_000))

        st = Glance.shot(st, 0.0, 30_000)
        Glance.answered(st, "꽃집이 왼쪽에 있어요", 31_000).let { same("같은 말은 다시 하지 않는다", it.second, null); st = it.first }
        same("건너뛴 것을 센다", st.skipped, 1)
        st = Glance.shot(st, 0.0, 40_000)
        Glance.answered(st, "없음", 41_000).let { same("없음이면 조용히", it.second, null); st = it.first }
        st = Glance.shot(st, 0.0, 50_000)
        Glance.answered(st, null, 51_000).let { ok("답을 못 받아도 다시 볼 수 있다", it.second == null && !it.first.busy); st = it.first }
        st = Glance.shot(st, 0.0, 60_000)
        Glance.answered(st, "앞에 계단", 61_000).let { same("새 것은 띄운다", it.second, "앞에 계단"); st = it.first }
        same("띄운 줄들", st.lines.map { it.second }, listOf("왼쪽에 꽃집", "앞에 계단"))
        same("방금 한 말", Glance.recent(st, 62_000), listOf("왼쪽에 꽃집", "앞에 계단"))
        same("오래된 말은 알려 주지 않는다", Glance.recent(st, 150_000), listOf("앞에 계단"))
        var many = Glance.State()
        for (i in 0..20) many = Glance.answered(Glance.shot(many, 0.0, i * 10_000L), "서로 다른 것 ${"가나다라마바사아자차카타파하".drop(i % 12).take(3)} $i 번", i * 10_000L + 1).first
        ok("몇 줄만 들고 있다", many.lines.size <= Glance.KEEP)

        ok("시키는 말에 이미 한 말이 들어간다", Glance.system(Glance.Mode.AROUND, listOf("꽃집")).contains("이미 말한 것: 꽃집"))
        ok("처음에는 그 말이 없다", !Glance.system(Glance.Mode.CARE, emptyList()).contains("이미 말한") && Glance.system(Glance.Mode.CARE, emptyList()).contains("계단"))
        same("얼마 전", listOf(5_000L, 45_000L, 200_000L).map { Glance.ago(it) }, listOf("방금", "45초 전", "3분 전"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
