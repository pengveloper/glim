package com.glim.read

/**
 * 순수 로직만 돌려 보는 확인용 실행기. 안드로이드 SDK 없이 `kotlinc` 만으로 돌아갑니다.
 */
object Check {

    private var pass = 0
    private var fail = 0

    private fun ok(what: String, cond: Boolean, got: Any? = null) {
        if (cond) pass++ else { fail++; println("  FAIL  $what" + if (got != null) "  (받은 값: $got)" else "") }
    }

    fun run(): Int {
        pass = 0; fail = 0
        width(); tidy(); wrap(); pages(); speak(); orders()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private fun width() {
        println("Sheet · 폭 재기")
        ok("한글은 두 칸", Sheet.cols('가') == 2)
        ok("영문은 한 칸", Sheet.cols('a') == 1)
        ok("한자도 두 칸", Sheet.cols('藥') == 2)
        ok("가나도 두 칸", Sheet.cols('あ') == 2)
        ok("섞인 글", Sheet.width("약 50mg") == 2 + 1 + 4, Sheet.width("약 50mg"))
        ok("빈 글은 0", Sheet.width("") == 0)
    }

    private fun tidy() {
        println("Sheet · 모델이 붙인 꾸밈 걷어내기")

        ok("코드 담을 걷는다",
            Sheet.tidy("```\n아세트아미노펜 500mg\n```") == "아세트아미노펜 500mg",
            Sheet.tidy("```\n아세트아미노펜 500mg\n```"))
        ok("굵게 표를 걷는다", Sheet.tidy("**용법**") == "용법", Sheet.tidy("**용법**"))
        ok("제목 표를 걷는다", Sheet.tidy("## 주의사항") == "주의사항", Sheet.tidy("## 주의사항"))
        ok("표 울타리를 편다",
            Sheet.tidy("| 성분 | 함량 |") == "성분  함량", Sheet.tidy("| 성분 | 함량 |"))
        ok("표 가름줄은 버린다", Sheet.tidy("| --- | --- |") == "", Sheet.tidy("| --- | --- |"))
        ok("빈 줄 하나는 남긴다",
            Sheet.tidy("가\n\n나").split('\n').size == 3, Sheet.tidy("가\n\n나").split('\n'))
        ok("빈 줄이 여럿이면 하나로",
            Sheet.tidy("가\n\n\n\n나").split('\n').size == 3, Sheet.tidy("가\n\n\n\n나").split('\n'))
        ok("끝의 빈 줄은 버린다", !Sheet.tidy("가\n\n\n").endsWith("\n"))
        ok("빈 글은 빈 글", Sheet.tidy("") == "")
        ok("보통 글은 그대로", Sheet.tidy("1일 3회 식후 30분") == "1일 3회 식후 30분")
    }

    private fun wrap() {
        println("Sheet · 줄 접기")

        val ls = Sheet.wrap("아세트아미노펜 500mg 1일 3회 식후 30분에 복용하십시오", 20)
        ok("여러 줄로 접힌다", ls.size > 1, ls)
        ok("어느 줄도 폭을 안 넘는다", ls.all { Sheet.width(it) <= 20 }, ls.map { Sheet.width(it) })
        ok("글자가 사라지지 않는다",
            ls.joinToString("").replace(" ", "") == "아세트아미노펜500mg1일3회식후30분에복용하십시오",
            ls.joinToString("|"))

        val one = Sheet.wrap("가".repeat(50), 20)
        ok("한 낱말이 길어도 접는다", one.all { Sheet.width(it) <= 20 }, one.map { Sheet.width(it) })
        ok("긴 낱말도 글자가 안 사라진다", one.joinToString("").length == 50)

        ok("짧으면 한 줄", Sheet.wrap("짧다", 20) == listOf("짧다"))
        ok("빈 줄은 빈 줄로 남는다", Sheet.wrap("가\n\n나", 20) == listOf("가", "", "나"))
    }

    private fun pages() {
        println("Sheet · 쪽 나누기")

        val text = (1..20).joinToString("\n") { "줄 $it" }
        val ps = Sheet.pages(text, 20, 7)
        ok("쪽 수", ps.size == 3, ps.size)
        ok("첫 쪽은 일곱 줄", ps[0].lines.size == 7)
        ok("마지막 쪽은 남은 만큼", ps[2].lines.size == 6, ps[2].lines.size)
        ok("쪽 번호는 1부터", ps[0].at == 1 && ps[2].at == 3)
        ok("전체 쪽 수를 들고 있다", ps.all { it.of == 3 })

        ok("빈 글도 쪽 하나", Sheet.pages("").size == 1)
        ok("빈 쪽은 줄이 없다", Sheet.pages("")[0].lines.isEmpty())

        // 글이 더 들어와도 앞 쪽은 그대로여야 합니다. 받는 중에 읽던 자리를 잃으면 안 됩니다.
        val half = Sheet.pages((1..10).joinToString("\n") { "줄 $it" }, 20, 7)
        val full = Sheet.pages((1..20).joinToString("\n") { "줄 $it" }, 20, 7)
        ok("글이 늘어도 첫 쪽은 그대로", half[0].lines == full[0].lines, half[0].lines)
        ok("둘째 쪽 앞부분도 그대로",
            full[1].lines.take(half[1].lines.size) == half[1].lines, full[1].lines)
    }

    private fun speak() {
        println("Sheet · 소리로 읽을 토막")

        val long = "첫 문장입니다. 둘째 문장입니다! 셋째 문장인가요? 넷째 문장."
        val bits = Sheet.speakable(long, 20)
        ok("토막이 난다", bits.size > 1, bits)
        ok("글자가 사라지지 않는다",
            bits.joinToString("").replace(" ", "") == long.replace(" ", ""), bits)
        ok("문장 끝에서 끊는다",
            bits.all { it.endsWith(".") || it.endsWith("!") || it.endsWith("?") }, bits)

        ok("짧으면 한 토막", Sheet.speakable("짧다.", 300).size == 1)
        ok("빈 글은 토막 없음", Sheet.speakable("").isEmpty())
        ok("줄바꿈도 끊는 자리", Sheet.speakable("가\n나\n다", 4).size > 1)
        ok("한 문장이 한계를 넘어도 버리지 않는다",
            Sheet.speakable("가".repeat(500) + ".", 100).isNotEmpty())
    }

    private fun orders() {
        println("Sheet · 모델에 주는 지시")
        ok("지어내지 말라고 못 박는다", Sheet.orders("ko").contains("지어내지"))
        ok("요약하지 말라고 한다", Sheet.orders("ko").contains("요약"))
        ok("영어 지시도 있다", Sheet.orders("en").contains("Transcribe"))
        ok("물음은 짧다", Sheet.width(Sheet.question("ko")) < 60)
        ok("영어 물음", Sheet.question("en") == "Transcribe this.")
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
