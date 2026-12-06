package com.glim.whisper

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Hint · 물음처럼 들리는가")
        for (s in listOf("그 계약 언제 끝나죠", "서울에서 부산까지 얼마나 걸리나요", "이거 얼마예요?", "환율이 어떻게 되는지", "담당자가 누구였지", "작년 매출이 얼마였습니까",
            "그게 무슨 뜻이에요", "몇 시에 출발할까요", "GDP 가 뭐야", "거기 어때"))
            ok("물음: $s", Hint.isQuestion(s))
        for (s in listOf("네 알겠습니다", "어제 부산에 다녀왔어요", "그러니까 제 말은요", "회의는 세 시입니다", "좋네요", "뭐"))
            ok("물음 아님: $s", !Hint.isQuestion(s))
        ok("왜냐하면으로 시작하는 설명은 물음이 아니다", !Hint.isQuestion("왜냐하면 일정이 밀렸거든요"))
        ok("짧은 맞장구는 부르지 않는다", !Hint.worth("아 네") && !Hint.worth("네") && !Hint.worth("음..."))
        ok("말다운 말", Hint.worth("그 계약 언제 끝나죠"))

        part("Hint · 문지기")
        val g = Hint.Gate()
        ok("물음이면 부른다", g.due(0, "그 계약 언제 끝나죠"))
        ok("물음이 아니면 부르지 않는다", !g.due(0, "어제 부산에 다녀왔어요"))
        g.fired(1000)
        ok("방금 불렀으면 쉰다", !g.due(5000, "담당자가 누구였지"))
        ok("쉬고 나면 다시", g.due(1000 + Hint.MIN_GAP_MS, "담당자가 누구였지"))
        ok("내가 건넨 귀띔이 되돌아온 것", Hint.echo("내년 3월 말까지입니다", "내년 3월 말까지") && Hint.echo("3월 말까지", "내년 3월 말까지입니다"))
        ok("다른 말은 되돌아온 것이 아니다", !Hint.echo("그럼 갱신은 언제 하죠", "내년 3월 말까지") && !Hint.echo("네", "네"))

        part("Hint · 들은 말")
        val t = Hint.Talk()
        for (i in 1..9) t.add(i * 1000L, " 말  $i ")
        same("마지막 여섯 마디만", t.recent(9000), listOf("말 4", "말 5", "말 6", "말 7", "말 8", "말 9"))
        same("마지막 말", t.last(), "말 9")
        same("오래된 말은 버린다", t.recent(9000 + Hint.KEEP_MS - 500).size, 1)
        same("한참 뒤에는 아무것도", t.recent(10L * Hint.KEEP_MS), emptyList<String>())
        t.add(0, "   "); same("빈 말은 쌓지 않는다", t.last(), "")
        val ask = Hint.ask(listOf("지난번 계약 얘기인데요", "그 계약 언제 끝나죠"), "A사 계약: 2027년 3월 31일 만료, 담당 김하늘 과장")
        ok("묻는 글에 미리 알려 둔 것과 들린 말", ask.startsWith("미리 알려 둔 것:\nA사 계약") && ask.contains("- 그 계약 언제 끝나죠") && ask.trimEnd().endsWith("귀띔 한 줄."))
        ok("알려 둔 것이 없으면 그 칸도 없다", !Hint.ask(listOf("a"), "  ").contains("미리"))

        part("Hint · 모델의 답")
        same("한 줄", Hint.parse("2027년 3월 31일까지입니다"), "2027년 3월 31일까지입니다")
        same("도울 것이 없다는 답", Hint.parse("-"), null)
        same("빈 답", Hint.parse("  \n "), null)
        same("말로 돌아온 없음", Hint.parse("도울 것이 없습니다."), null)
        same("머리말과 따옴표", Hint.parse("귀띔: \"김하늘 과장\""), "김하늘 과장")
        same("여러 줄이면 첫 줄만", Hint.parse("\n3월 말까지\n(계약서 기준)"), "3월 말까지")
        same("목록 기호", Hint.parse("- 약 2시간 30분"), "약 2시간 30분")
        ok("긴 답은 줄인다", Hint.parse("가".repeat(100)).let { it != null && it.length == Hint.MAX_CHARS && it.endsWith("…") })
        same("숫자로 시작하는 답은 그대로", Hint.parse("-3도쯤입니다"), "-3도쯤입니다")
        return done()
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
