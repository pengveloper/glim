package com.glim.steps

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Guide · 단계로 나누기")
        val reply = """
            라면 끓이는 법입니다.
            1. 물 550ml 와 라면, 스프를 준비한다
            2) 물을 냄비에 붓고 끓인다
            3. **면과 스프를 넣고 4분 30초 끓인다**
            - 불을 끄고 그릇에 담는다
            맛있게 드세요!
        """.trimIndent()
        val steps = Guide.parse(reply)
        same("단계만 뽑는다", steps.size, 4)
        same("번호를 뗀다", steps[0].text, "물 550ml 와 라면, 스프를 준비한다")
        same("굵은 글씨 표시를 뗀다", steps[2].text, "면과 스프를 넣고 4분 30초 끓인다")
        same("줄표로 온 것도", steps[3].text, "불을 끄고 그릇에 담는다")
        same("시간이 든 단계", steps.map { it.seconds }, listOf(0, 0, 270, 0))
        same("머리말만 있으면 단계가 없다", Guide.parse("그건 잘 모르겠습니다."), emptyList<Guide.Step>())
        same("너무 많으면 자른다", Guide.parse((1..30).joinToString("\n") { "$it. 단계 $it 를 한다" }).size, Guide.MAX)
        same("'1단계:' 꼴", Guide.parse("1단계: 나사를 푼다\n2단계: 덮개를 연다").map { it.text }, listOf("나사를 푼다", "덮개를 연다"))

        same("분", Guide.seconds("5분 끓인다"), 300)
        same("시간과 분", Guide.seconds("1시간 30분 재운다"), 5400)
        same("범위는 큰 쪽", Guide.seconds("2~3분 볶는다"), 180)
        same("초", Guide.seconds("30초간 젓는다"), 30)
        same("시간이 없는 글", Guide.seconds("물 550ml 를 붓는다"), 0)
        same("말이 안 되게 길면 재지 않는다", Guide.seconds("48시간 숙성"), 0)

        part("Guide · 넘기기와 시간 재기")
        var st = Guide.start("라면", steps, 1000)
        ok("첫 단계에서 시작", st.at == 0 && st.timerEnd == 0L && Guide.left(st, 1000) == -1)
        st = Guide.go(st, 1, 2000); st = Guide.go(st, 1, 3000)
        same("시간이 든 단계에 오면 재기 시작", st.timerEnd, 3000L + 270_000L)
        same("남은 시간은 올려서", Guide.left(st, 3001), 270)
        same("다 되면 0", Guide.left(st, 999_999), 0)
        st = Guide.go(st, 1, 9000)
        ok("떠나면 시간을 내려놓는다", st.at == 3 && st.timerEnd == 0L && st.last)
        same("끝에서 더 가지 않는다", Guide.go(st, 1, 9500).at, 3)
        st = Guide.go(st, -1, 10_000)
        same("돌아오면 다시 잰다", st.timerEnd, 10_000L + 270_000L)
        same("처음보다 앞으로 가지 않는다", Guide.go(Guide.start("x", steps, 0), -1, 5).at, 0)
        same("빈 차례는 그대로", Guide.go(Guide.State(), 1, 5), Guide.State())

        same("읽는 말", Guide.speak(Guide.start("라면", steps, 0)), "1. 물 550ml 와 라면, 스프를 준비한다")
        ok("마지막은 마지막이라고", Guide.speak(st.copy(at = 3)).startsWith("마지막. "))
        ok("묻는 말", Guide.ask(" 자전거 펑크 때우기 ").contains("'자전거 펑크 때우기'") && Guide.system().contains("번호"))
        ok("확인하는 말에 지금 단계가 들어간다", Guide.checkAsk(st.copy(at = 2)).contains("4분 30초") && Guide.checkSystem().contains("됐습니다"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
