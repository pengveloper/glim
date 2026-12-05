package com.glim.rsvp

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Rsvp · 한국어를 토막 내기")
        fun t(s: String) = Rsvp.chunks(s).map { it.text }
        same("짧은 어절은 묶되 셋까지만", t("할 수 있는 것은 다 했다"), listOf("할 수 있는", "것은 다 했다"))
        same("긴 어절은 혼자", t("스마트안경으로 책을 읽습니다"), listOf("스마트안경으로", "책을 읽습니다"))
        same("쉼표 뒤와는 묶지 않는다", t("하지만, 그는 갔다"), listOf("하지만,", "그는 갔다"))
        same("마침표에서 끊는다", t("갔다. 왔다. 봤다."), listOf("갔다.", "왔다.", "봤다."))
        same("빈칸과 줄바꿈이 많아도", t("  가   나\n\n다  "), listOf("가 나 다"))
        same("빈 글", t("   "), emptyList<String>())
        ok("어느 토막도 한도를 넘겨 묶지 않는다", Rsvp.chunks(Rsvp.SAMPLE).all { c -> c.text.split(' ').size == 1 || Rsvp.letters(c.text) <= Rsvp.WIDE })
        same("낱말을 잃지 않는다", t(Rsvp.SAMPLE).joinToString(" "), Rsvp.SAMPLE)

        val cs = Rsvp.chunks("첫 문장이다. 둘째 문장은 조금 더 길다! \"셋째도 있다.\" 넷째")
        same("문장 번호", cs.map { it.sentence }.distinct(), listOf(0, 1, 2, 3))
        ok("따옴표로 끝나는 문장도 문장의 끝", cs.last { it.sentence == 2 }.text.endsWith("\""))

        part("Rsvp · 띄워 두는 시간")
        val a = Rsvp.Chunk("가나다라", 0); val b = Rsvp.Chunk("가나다라마바사", 0)
        ok("긴 토막이 더 오래", Rsvp.hold(b, 600) > Rsvp.hold(a, 600))
        same("분당 600자면 넉 자에 0.4초", Rsvp.hold(a, 600), 400L)
        ok("쉼표에서 쉰다", Rsvp.hold(Rsvp.Chunk("가나다라,", 0), 600) > 550)
        ok("문장 끝에서 더 쉰다", Rsvp.hold(Rsvp.Chunk("가나다라.", 0), 600) > Rsvp.hold(Rsvp.Chunk("가나다라,", 0), 600))
        ok("숫자는 천천히", Rsvp.hold(Rsvp.Chunk("2026년", 0), 600) > Rsvp.hold(Rsvp.Chunk("올해년도", 0), 600) * 0.9)
        ok("한 글자도 알아볼 틈은 준다", Rsvp.hold(Rsvp.Chunk("나", 0), 1500) >= 85 && Rsvp.hold(Rsvp.Chunk("나", 0), 600) >= 200)
        ok("빠르게 하면 짧아진다", Rsvp.hold(a, 1200) < Rsvp.hold(a, 600))

        part("Rsvp · 눈이 머무는 자리")
        same("한 글자", Rsvp.pivot("나"), 0)
        same("다섯 글자면 둘째와 셋째 사이쯤", Rsvp.pivot("가나다라마"), 2)
        same("앞의 따옴표는 건너뛴다", Rsvp.pivot("\"가나다"), 2)
        same("빈칸이 낀 토막", "할 수 있는"[Rsvp.pivot("할 수 있는")], '수')
        val c1 = Rsvp.centered("가나다라마바사"); val c2 = Rsvp.centered("나")
        ok("앞이 짧으면 앞을 채운다", c1.startsWith(" ") && c1.endsWith("사"), c1)
        same("한 글자는 그대로", c2, "나")
        ok("채운 글자는 줄 끝에서 잘리지 않는 빈칸", Rsvp.centered("abcdefghi").trim(' ') == "abcdefghi")

        part("Rsvp · 넘기기")
        var st = Rsvp.load("하나 둘 셋. 넷 다섯 여섯 일곱 여덟 아홉. 열 열하나.")
        same("문장 셋", st.all.last().sentence, 2)
        st = Rsvp.jump(st, 1)
        same("다음 문장의 처음으로", st.now!!.sentence, 1)
        st = Rsvp.step(st)
        ok("문장 가운데", st.now!!.sentence == 1 && st.all[st.at - 1].sentence == 1)
        st = Rsvp.jump(st, -1)
        ok("뒤로 가면 먼저 그 문장의 처음", st.now!!.sentence == 1 && (st.at == 0 || st.all[st.at - 1].sentence == 0))
        st = Rsvp.jump(st, -1)
        same("한 번 더 가면 앞 문장", st.at, 0)
        same("맨 앞에서 더 가지 않는다", Rsvp.jump(st, -1).at, 0)
        same("맨 뒤에서 더 가지 않는다", Rsvp.jump(Rsvp.jump(Rsvp.jump(st, 1), 1), 1).now!!.sentence, 2)
        var end = st.copy(playing = true)
        repeat(50) { end = Rsvp.step(end) }
        ok("끝나면 멈춘다", end.done && !end.playing && Rsvp.percent(end) == 100)
        same("끝에서 뒤로 가면 마지막 문장", Rsvp.jump(end, -1).now!!.sentence, 2)

        same("빠르게", Rsvp.faster(Rsvp.State(cpm = 700), 1).cpm, 850)
        same("느리게", Rsvp.faster(Rsvp.State(cpm = 700), -1).cpm, 550)
        same("끝에서 더 빨라지지 않는다", Rsvp.faster(Rsvp.State(cpm = 1500), 1).cpm, 1500)
        val sample = Rsvp.load(Rsvp.SAMPLE)
        ok("남은 시간", Rsvp.left(sample) in 8..25, Rsvp.left(sample))
        same("빈 글의 진행", Rsvp.percent(Rsvp.State()), 0)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
