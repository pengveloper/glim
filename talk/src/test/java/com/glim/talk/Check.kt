package com.glim.talk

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
        tongues(); tidy(); log(); view()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private fun tongues() {
        println("Talk · 말 고르기")

        ok("한국어가 첫째", Talk.TONGUES[0].code == "ko")
        ok("코드로 찾는다", Talk.tongue("ja").name == "日本語")
        ok("모르는 코드는 한국어", Talk.tongue("xx").code == "ko")
        ok("받아 적기 코드", Talk.tongue("en").speech == "en-US")

        ok("다음 말로 돌린다", Talk.nextTongue("ko") == "en", Talk.nextTongue("ko"))
        ok("끝에서 처음으로",
            Talk.nextTongue(Talk.TONGUES.last().code) == "ko", Talk.nextTongue(Talk.TONGUES.last().code))
        ok("모르는 코드에서도 돌아간다", Talk.nextTongue("xx") == "ko")
        ok("한 바퀴 돌면 제자리", Talk.TONGUES.fold("ko") { c, _ -> Talk.nextTongue(c) } == "ko")

        val o = Talk.orders(Talk.tongue("ko"), Talk.tongue("en"))
        ok("어느 말에서 어느 말로인지 적는다", o.contains("한국어") && o.contains("English"), o)
        ok("설명 붙이지 말라고 한다", o.contains("no explanation"))
        ok("머리말 붙이지 말라고 한다", o.contains("Translation:"))
    }

    private fun tidy() {
        println("Talk · 모델이 붙인 꾸밈 걷어내기")

        ok("머리말을 뗀다", Talk.tidy("Translation: Hello") == "Hello", Talk.tidy("Translation: Hello"))
        ok("한글 머리말도", Talk.tidy("번역: 안녕하세요") == "안녕하세요", Talk.tidy("번역: 안녕하세요"))
        ok("큰따옴표를 뗀다", Talk.tidy("\"Hello\"") == "Hello")
        ok("둥근 따옴표도", Talk.tidy("“Hello”") == "Hello", Talk.tidy("“Hello”"))
        ok("낫표도", Talk.tidy("「こんにちは」") == "こんにちは")
        ok("코드 담을 뗀다", Talk.tidy("```Hello```") == "Hello")
        ok("안에 따옴표가 있으면 손대지 않는다",
            Talk.tidy("\"그가 \"안녕\" 이라 했다\"").startsWith("\""),
            Talk.tidy("\"그가 \"안녕\" 이라 했다\""))
        ok("보통 글은 그대로", Talk.tidy("안녕하세요") == "안녕하세요")
        ok("빈 글은 빈 글", Talk.tidy("   ") == "")
        ok("아포스트로피는 안 건드린다", Talk.tidy("It's fine") == "It's fine", Talk.tidy("It's fine"))
    }

    private fun log() {
        println("Talk · 주고받은 말")

        var l = Talk.put(emptyList(), Talk.Said(Talk.Who.THEM, "Hello"))
        ok("하나 들어간다", l.size == 1)
        l = Talk.turn(l, "안녕하세요")
        ok("번역을 뒤늦게 채운다", l.last().turned == "안녕하세요")
        ok("원문은 그대로", l.last().heard == "Hello")

        l = Talk.put(l, Talk.Said(Talk.Who.ME, "반갑습니다"))
        ok("둘이 된다", l.size == 2)
        ok("마지막은 내 말", l.last().who == Talk.Who.ME)
        l = Talk.turn(l, "Nice to meet you")
        ok("마지막 것만 고친다",
            l[0].turned == "안녕하세요" && l[1].turned == "Nice to meet you")

        val many = (1..30).fold(emptyList<Talk.Said>()) { acc, i ->
            Talk.put(acc, Talk.Said(Talk.Who.THEM, "말 $i"))
        }
        ok("쌓아 두는 수를 지킨다", many.size == Talk.KEEP, many.size)
        ok("남은 것은 나중 것", many.last().heard == "말 30")
        ok("빈 목록은 고칠 것이 없다", Talk.turn(emptyList(), "x").isEmpty())
    }

    private fun view() {
        println("Talk · 렌즈에 쌓기")

        ok("한글은 두 칸", Talk.width("가나") == 4)
        val w = Talk.wrap("한 줄에 다 안 들어가는 꽤 긴 말을 접어 봅니다", 16)
        ok("접힌다", w.size > 1, w)
        ok("폭을 안 넘는다", w.all { Talk.width(it) <= 16 }, w.map { Talk.width(it) })
        ok("긴 낱말도 접는다", Talk.wrap("가".repeat(40), 16).all { Talk.width(it) <= 16 })
        ok("빈 글은 빈 목록", Talk.wrap("").isEmpty())

        val l = listOf(
            Talk.Said(Talk.Who.THEM, "Hello", "안녕하세요"),
            Talk.Said(Talk.Who.ME, "반갑습니다", "Nice to meet you"),
            Talk.Said(Talk.Who.THEM, "Where are you from?", "어디서 오셨어요?"),
        )
        val v = Talk.view(l, 6)
        ok("줄 수를 지킨다", v.size <= 6, v.size)
        ok("가장 늦게 한 말이 아래",
            v.last().contains("어디서") || v.last().contains("오셨"), v)
        ok("상대 말에 표를 붙인다", v.any { it.startsWith("▸ ") }, v)
        ok("내 말은 다른 표", v.any { it.startsWith("· ") }, v)
        ok("번역이 본문", v.none { it.contains("Where are you from") }, v)

        val noTurn = Talk.view(listOf(Talk.Said(Talk.Who.THEM, "Hello")), 6)
        ok("번역이 없으면 원문을 띄운다", noTurn.any { it.contains("Hello") }, noTurn)

        val long = (1..10).map { Talk.Said(Talk.Who.THEM, "말", "아주 긴 말입니다 $it 번째입니다") }
        val lv = Talk.view(long, 4)
        ok("넘치면 줄을 지킨다", lv.size <= 4, lv.size)
        ok("비면 빈 목록", Talk.view(emptyList()).isEmpty())

        val f = Talk.foot("ko", "en", false, Talk.Who.THEM)
        ok("두 말을 다 보여 준다", f.contains("한국어") && f.contains("English"), f)
        ok("할 일을 적는다", f.contains("탭"), f)
        ok("듣는 중에는 누구 말인지",
            Talk.foot("ko", "en", true, Talk.Who.THEM).startsWith("English"),
            Talk.foot("ko", "en", true, Talk.Who.THEM))
        ok("내 말을 들을 때",
            Talk.foot("ko", "en", true, Talk.Who.ME).startsWith("한국어"))
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
