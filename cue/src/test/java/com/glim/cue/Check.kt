package com.glim.cue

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
        bare(); lines(); follow(); meter()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private val 대본 = """
        안녕하십니까, 오늘 발표를 맡은 장상호입니다.
        오늘 말씀드릴 내용은 세 가지입니다.
        첫째, 우리가 풀려는 문제가 무엇인지.
        둘째, 지금까지 어떻게 풀어 왔는지.
        셋째, 앞으로 무엇을 할 것인지.
    """.trimIndent()

    private fun bare() {
        println("Cue · 낱말 다듬기")

        ok("문장 부호를 뗀다", Cue.bare("안녕하십니까,") == "안녕하십니까", Cue.bare("안녕하십니까,"))
        ok("따옴표도 뗀다", Cue.bare("\"오늘\"") == "오늘")
        ok("영문은 소문자로", Cue.bare("Hello!") == "hello")
        ok("숫자는 남는다", Cue.bare("3가지") == "3가지")
        ok("부호만 있으면 빈 글", Cue.bare("...") == "")

        ok("그대로 같다", Cue.same("회의", "회의"))
        ok("조사가 붙어도 같다", Cue.same("회의를", "회의"))
        ok("거꾸로도", Cue.same("회의", "회의를"))
        ok("다른 낱말", !Cue.same("회의", "회사"))
        ok("한 글자는 그대로일 때만", !Cue.same("가", "가나"), Cue.same("가", "가나"))
        ok("빈 글은 안 같다", !Cue.same("", "가나"))

        val ws = Cue.words(대본)
        ok("낱말로 가른다", ws.size > 20, ws.size)
        ok("부호가 섞이지 않는다", ws.none { it.contains(',') || it.contains('.') })
        ok("첫 낱말", ws[0] == "안녕하십니까", ws[0])

        ok("한글은 두 칸", Cue.width("가나") == 4)
        ok("섞인 글", Cue.width("a가") == 3)
    }

    private fun lines() {
        println("Cue · 줄 나누기")

        val ls = Cue.lines(대본, 20)
        ok("여러 줄", ls.size > 5, ls.size)
        ok("어느 줄도 폭을 안 넘는다",
            ls.all { Cue.width(it.text) <= 20 }, ls.map { Cue.width(it.text) })

        // 줄의 낱말 번호가 전체 낱말 수와 맞아야 합니다.
        val total = Cue.words(대본).size
        ok("낱말 셈이 맞는다", ls.last().to == total, "${ls.last().to} vs $total")
        ok("첫 줄은 0부터", ls[0].from == 0)
        ok("번호가 이어진다", ls.zipWithNext().all { (a, b) -> a.to == b.from },
            ls.map { "${it.from}-${it.to}" })

        ok("첫 낱말은 첫 줄", Cue.lineOf(ls, 0) == 0)
        ok("끝 낱말은 끝 줄", Cue.lineOf(ls, total - 1) == ls.size - 1, Cue.lineOf(ls, total - 1))
        val mid = Cue.lineOf(ls, ls[2].from)
        ok("가운데 낱말도 제 줄", mid == 2, mid)

        // 보이는 창
        val (shown, cur) = Cue.view(ls, ls[4].from, 5)
        ok("다섯 줄만 보인다", shown.size == 5, shown.size)
        ok("읽는 줄은 위에서 둘째", cur == 1, cur)
        ok("읽는 줄이 맞다", shown[cur].text == ls[4].text, shown[cur].text)

        val (first, c0) = Cue.view(ls, 0, 5)
        ok("처음에는 맨 위", c0 == 0, c0)
        ok("처음에도 다섯 줄", first.size == 5)

        val (last, cl) = Cue.view(ls, Cue.words(대본).size - 1, 5)
        ok("끝에서도 다섯 줄", last.size == 5, last.size)
        ok("끝에서는 아래쪽", cl >= 3, cl)

        ok("빈 대본도 터지지 않는다", Cue.lines("").size == 1)
        ok("빈 대본 창", Cue.view(Cue.lines(""), 0).first.size == 1)
    }

    private fun follow() {
        println("Cue · 말소리 따라가기")

        val s = Cue.words(대본)

        // 처음부터 또박또박
        var at = 0
        at = Cue.locate(s, Cue.tail("안녕하십니까 오늘"), at)
        ok("두 낱말 맞으면 옮긴다", at == 2, at)

        at = Cue.locate(s, Cue.tail("안녕하십니까 오늘 발표를 맡은"), at)
        ok("이어서 따라간다", at == 4, at)

        // 한 낱말만 들렸을 때는 함부로 안 옮깁니다
        val only = Cue.locate(s, listOf("세"), 4)
        ok("한 낱말이면 가까운 데서만", only >= 4, only)

        // 받아 적기가 틀려도 조사 차이면 따라갑니다
        val josa = Cue.locate(s, listOf("오늘", "발표"), 0)
        ok("조사가 달라도 맞춘다", josa == 3, josa)

        // 아무 상관 없는 말에는 안 움직입니다
        val noise = Cue.locate(s, listOf("날씨가", "좋네요"), 5)
        ok("딴 말에는 안 움직인다", noise == 5, noise)

        // 뒤로 끌려가지 않습니다
        val backward = Cue.locate(s, Cue.tail("안녕하십니까 오늘"), 20)
        ok("멀리 뒤로는 안 간다", backward >= 20 - Cue.BACK, backward)

        // 한 문단을 건너뛰어도 따라갑니다
        val jumpTo = s.indexOf("셋째")
        ok("대본에 셋째가 있다", jumpTo > 0, jumpTo)
        val jumped = Cue.locate(s, listOf(s[jumpTo], s[jumpTo + 1]), 3)
        ok("건너뛰어도 따라간다", jumped == jumpTo + 2, "$jumped vs ${jumpTo + 2}")

        // 너무 멀리는 안 건너뜁니다
        val far = Cue.locate(listOf("가가", "나나") + List(200) { "채움$it" } + listOf("끝말", "마침"),
            listOf("끝말", "마침"), 0)
        ok("아주 멀면 안 건너뛴다", far == 0, far)

        ok("빈 대본에는 그대로", Cue.locate(emptyList(), listOf("가"), 0) == 0)
        ok("못 들었으면 그대로", Cue.locate(s, emptyList(), 7) == 7)

        ok("뒤쪽 몇 낱말만 쓴다", Cue.tail("하나 둘 셋 넷 다섯 여섯 일곱 여덟", 3) == listOf("여섯", "일곱", "여덟"),
            Cue.tail("하나 둘 셋 넷 다섯 여섯 일곱 여덟", 3))
        ok("짧으면 다 쓴다", Cue.tail("하나 둘", 6).size == 2)
    }

    private fun meter() {
        println("Cue · 얼마나 남았나")

        val s = Cue.words(대본)
        ok("처음은 0%", Cue.percent(s, 0) == 0)
        ok("끝은 100%", Cue.percent(s, s.size) == 100)
        ok("절반쯤", Cue.percent(s, s.size / 2) in 45..55, Cue.percent(s, s.size / 2))
        ok("넘겨도 100 을 안 넘는다", Cue.percent(s, s.size * 2) == 100)
        ok("빈 대본은 0", Cue.percent(emptyList(), 5) == 0)

        ok("다 읽었는지", Cue.done(s, s.size) && !Cue.done(s, s.size - 1))
        ok("빈 대본은 안 끝남", !Cue.done(emptyList(), 0))

        val left = Cue.secondsLeft(List(300) { "낱말" }, 0, 300)
        ok("300 낱말은 1분", left == 60, left)
        ok("다 읽으면 0초", Cue.secondsLeft(s, s.size) == 0)
        ok("넘겨도 음수가 안 된다", Cue.secondsLeft(s, s.size + 50) == 0)

        ok("시계 꼴", Cue.clock(65) == "1:05", Cue.clock(65))
        ok("0초", Cue.clock(0) == "0:00")
        ok("십의 자리", Cue.clock(130) == "2:10", Cue.clock(130))
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
