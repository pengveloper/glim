package com.glim.timer

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Says · 한국어 수 읽기")
        same("숫자", Says.number("30"), 30)
        same("한자어", listOf("삼", "십", "십오", "삼십", "사십오", "백이십", "구십구").map { Says.number(it) }, listOf(3, 10, 15, 30, 45, 120, 99))
        same("고유어", listOf("한", "두", "세", "네", "다섯", "열", "열다섯", "스무", "스물다섯", "서른", "마흔다섯", "쉰").map { Says.number(it) },
            listOf(1, 2, 3, 4, 5, 10, 15, 20, 25, 30, 45, 50))
        same("석 넉", listOf("석", "넉").map { Says.number(it) }, listOf(3, 4))
        same("수가 아닌 말", listOf("라면", "", "삼겹").map { Says.number(it) }, listOf(null, null, null))

        part("Says · 말에서 타이머")
        fun t(s: String) = Says.timer(s)
        same("라면 3분", t("라면 3분"), Says.Ask(180, "라면"))
        same("붙여 말해도", t("라면3분"), Says.Ask(180, "라면"))
        same("한자어로", t("삼십 분 타이머"), Says.Ask(1800, ""))
        same("고유어로", t("세 시간 뒤에 알려줘"), Says.Ask(10800, ""))
        same("시간과 분", t("1시간 30분 뒤 빨래"), Says.Ask(5400, "빨래"))
        same("한 시간 반", t("한 시간 반"), Says.Ask(5400, ""))
        same("삼 분 반", t("계란 삼 분 반"), Says.Ask(210, "계란"))
        same("반 시간", t("반 시간 뒤에 약"), Says.Ask(1800, "약"))
        same("초", t("90초"), Says.Ask(90, ""))
        same("이름이 뒤에 와도", t("10분 뒤에 회의"), Says.Ask(600, "회의"))
        same("토씨를 뗀다", t("빨래를 40분 뒤에 알려줘"), Says.Ask(2400, "빨래"))
        same("스무 분", t("스무 분 찜"), Says.Ask(1200, "찜"))
        same("이름이 두 낱말", t("감자 삶기 15분"), Says.Ask(900, "감자 삶기"))
        ok("시간이 없으면 아니다", t("라면 끓여줘") == null && t("") == null)
        ok("'이분이' 같은 말에 속지 않는다", t("이 사람이 누구야") == null)
        ok("하루를 넘으면 받지 않는다", t("30시간") == null)

        same("다 지워", Says.command("타이머 다 지워"), Says.Verb.CLEAR_ALL to "")
        same("전부 취소", Says.command("전부 취소"), Says.Verb.CLEAR_ALL to "")
        same("이름으로 취소", Says.command("라면 취소"), Says.Verb.CANCEL to "라면")
        same("그냥 취소", Says.command("취소"), Says.Verb.CANCEL to "")
        same("지우라는 말이 아니다", Says.command("라면 3분"), null)
        same("말로 읽기", listOf(45, 180, 5400, 3723, 0).map { Says.span(it) }, listOf("45초", "3분", "1시간 30분", "1시간 2분 3초", "0초"))

        part("Timers · 여러 개가 같이")
        var st = Timers.add(Timers.add(Timers.State(), "라면", 180, 1000), "", 60, 1000)
        same("이름이 없으면 번호로", st.all[1].label, "타이머 2")
        same("곧 끝날 것부터", Timers.sorted(st, 1000).map { it.label }, listOf("타이머 2", "라면"))
        same("가장 먼저 끝날 것", Timers.soonest(st, 1000)!!.label, "타이머 2")
        same("줄", Timers.row(st.all[0], 31_000, true, 20), "▸ 라면          2:30")
        ok("남은 초는 올려서 보여 준다", Timers.row(st.all[0], 31_500, false, 20).endsWith("2:30") && Timers.row(st.all[0], 30_999, false, 20).endsWith("2:31"))

        var (s2, rang) = Timers.tick(st, 61_000)
        same("끝나면 한 번 알린다", rang.map { it.label }, listOf("타이머 2"))
        same("두 번 알리지 않는다", Timers.tick(s2, 62_000).second.size, 0)
        ok("끝난 것은 '끝남' 으로 남는다", Timers.row(s2.all[1], 62_000, false).endsWith("끝남"))
        same("일 분 뒤에는 사라진다", Timers.tick(s2, 61_000 + 61_000).first.all.map { it.label }, listOf("라면"))

        var p = Timers.toggle(st, 1, 31_000)
        ok("멈추면 남은 시간이 굳는다", p.all[0].paused && p.all[0].remain(999_000) == 150_000L)
        ok("멈춘 것은 울리지 않는다", Timers.tick(p, 999_000).second.none { it.id == 1 })
        p = Timers.toggle(p, 1, 100_000)
        same("이어 가면 그만큼 뒤에 끝난다", p.all[0].endAt, 250_000L)
        same("일 분 더", Timers.more(st, 1, 60, 1000).all[0].endAt, 241_000L)
        val re = Timers.more(s2, 2, 60, 70_000).all.first { it.id == 2 }
        ok("끝난 것에 더하면 지금부터 다시", re.endAt == 130_000L && !re.rung)
        same("이름으로 지운다", Timers.cancel(st, "라면").all.map { it.label }, listOf("타이머 2"))
        same("이름 없이 지우면 마지막 것", Timers.cancel(st, "").all.map { it.label }, listOf("라면"))
        same("없는 이름이면 그대로", Timers.cancel(st, "김치").all.size, 2)
        var many = Timers.State()
        repeat(12) { many = Timers.add(many, "t$it", 60, 0) }
        same("여덟 개까지", many.all.size, Timers.MAX)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
