package com.glim.caption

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
        split(); live(); gap(); rewind(); lens()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private fun split() {
        println("Flow · 굳은 것과 흔들리는 것 가르기")

        val (a, b) = Flow.split("그래서 제가 어제 거기에 갔는데")
        ok("앞쪽이 굳는다", a == "그래서 제가 어제", a)
        ok("뒤 두 낱말은 흔들린다", b == "거기에 갔는데", b)
        ok("글자가 사라지지 않는다", ("$a $b").trim() == "그래서 제가 어제 거기에 갔는데")

        val (c, d) = Flow.split("안녕")
        ok("짧으면 다 흔들린다", c == "" && d == "안녕", "$c|$d")
        val (e, f) = Flow.split("안녕 하세요")
        ok("두 낱말도 다 흔들린다", e == "" && f == "안녕 하세요", "$e|$f")
        val (g, h) = Flow.split("하나 둘 셋")
        ok("세 낱말이면 하나가 굳는다", g == "하나" && h == "둘 셋", "$g|$h")

        ok("빈 글", Flow.split("") == ("" to ""))
        ok("빈칸만", Flow.split("   ") == ("" to ""))
        // 낱말 가운데서 자르면 한글이 깨집니다
        val (i, _) = Flow.split("가나다라마바사 아자차 카타파")
        ok("낱말 가운데를 안 자른다", !i.endsWith("아") && i == "가나다라마바사", i)
    }

    private fun live() {
        println("Flow · 받아 적히는 대로")

        var st = Flow.State()
        st = Flow.hearing(st, "오늘 발표를", 1000)
        ok("지금 덩이에 들어간다", st.now.whole == "오늘 발표를", st.now.whole)
        ok("아직 지나간 것은 없다", st.past.isEmpty())

        // 중간 결과가 뒤집혀도 지금 덩이만 바뀝니다
        st = Flow.hearing(st, "오늘 발표를 맡은", 1500)
        ok("고쳐 적어도 한 덩이", st.past.isEmpty() && st.now.whole == "오늘 발표를 맡은", st.now.whole)
        st = Flow.hearing(st, "오늘 발표를 맡게 된", 1800)
        ok("뒤집혀도 받아들인다", st.now.whole == "오늘 발표를 맡게 된", st.now.whole)

        st = Flow.heard(st, "오늘 발표를 맡게 된 장상호입니다", 2000)
        ok("한 마디가 끝나면 올라간다", st.past.size == 1, st.past.size)
        ok("통째로 굳는다", st.past[0].firm == "오늘 발표를 맡게 된 장상호입니다")
        ok("지금 덩이는 빈다", st.now.whole == "")

        st = Flow.heard(st, "", 2100)
        ok("빈 말은 안 쌓인다", st.past.size == 1)

        // 받아 적기가 멈췄다 켜지는 틈
        var br = Flow.hearing(Flow.State(), "말하는 중인데", 100)
        br = Flow.broke(br, 200)
        ok("끊겨도 글자가 안 사라진다", br.past.size == 1 && br.past[0].firm == "말하는 중인데", br.past)
        ok("빈 채로 끊기면 안 쌓인다", Flow.broke(Flow.State(), 300).past.isEmpty())
    }

    private fun gap() {
        println("Flow · 말이 끊긴 자리")

        var st = Flow.hearing(Flow.State(), "먼저 한 사람이 말합니다", 1000)
        // 조금 쉬는 것은 같은 덩이
        st = Flow.hearing(st, "먼저 한 사람이 말합니다 그리고", 2000)
        ok("잠깐 쉬면 같은 덩이", st.past.isEmpty(), st.past.size)

        // 오래 조용하면 끊긴 것으로
        st = Flow.hearing(st, "다른 사람이 받습니다", 2000 + Flow.GAP_MS + 500)
        ok("오래 쉬면 새 덩이", st.past.size == 1, st.past.size)
        ok("앞 덩이가 닫혔다", st.past[0].whole.contains("그리고"), st.past[0].whole)
        ok("새 덩이에 끊김 표", st.now.mark)
        ok("새 말이 지금 덩이에", st.now.whole == "다른 사람이 받습니다")
    }

    private fun rewind() {
        println("Flow · 되짚기")

        var st = Flow.State()
        for (i in 1..8) st = Flow.heard(st, "줄 $i 입니다", i * 1000L)
        ok("여덟 덩이", st.past.size == 8)
        ok("처음에는 지금을 본다", !st.reading)

        st = Flow.back(st)
        ok("되짚기 시작", st.reading, st.look)
        val first = st.look
        st = Flow.back(st)
        ok("더 뒤로", st.look == first - 1, st.look)

        st = Flow.forward(st)
        ok("다시 앞으로", st.look == first)

        // 끝까지 가면 지금을 따라갑니다
        var f = st
        repeat(20) { f = Flow.forward(f) }
        ok("끝에 닿으면 지금으로", !f.reading, f.look)

        ok("탭 한 번에 지금으로", !Flow.live(Flow.State(look = 3)).reading)
        ok("맨 앞에서 더 뒤로 못 간다", Flow.back(Flow.State(look = 0)).look == 0)
        ok("빈 상태에서 되짚어도 안 터진다", !Flow.back(Flow.State()).reading)
        ok("모두 지우기", Flow.clear(st).past.isEmpty())

        // 들고 있는 줄 수를 넘기면 오래된 것부터 버립니다
        var many = Flow.State()
        for (i in 1..(Flow.KEEP + 50)) many = Flow.heard(many, "말 $i", i.toLong())
        ok("들고 있는 수를 지킨다", many.past.size == Flow.KEEP, many.past.size)
        ok("남은 것은 나중 것", many.past.last().firm == "말 ${Flow.KEEP + 50}")
    }

    private fun lens() {
        println("Flow · 렌즈에 흘리기")

        ok("한글은 두 칸", Flow.width("가나") == 4)
        val w = Flow.wrap("한 줄에 다 안 들어가는 꽤 긴 말을 접어 봅니다", 16)
        ok("접힌다", w.size > 1, w)
        ok("폭을 안 넘는다", w.all { Flow.width(it) <= 16 }, w.map { Flow.width(it) })
        ok("긴 낱말도 접는다", Flow.wrap("가".repeat(40), 16).all { Flow.width(it) <= 16 })

        var st = Flow.State()
        for (i in 1..10) st = Flow.heard(st, "줄 $i", i * 1000L)
        val v = Flow.view(st, 6)
        ok("줄 수를 지킨다", v.size == 6, v.size)
        ok("맨 아래가 가장 늦은 말", v.last().contains("10"), v)
        ok("따라가는 중에는 표가 없다", Flow.mark(st) == -1)

        val r = st.copy(look = 2)
        val rv = Flow.view(r, 6)
        ok("되짚으면 고른 줄이 보인다", rv.isNotEmpty())
        val m = Flow.mark(r, 6)
        ok("고른 줄 자리를 알려 준다", m in 0 until rv.size, m)
        ok("고른 줄이 맞다", rv[m].contains("3"), rv)

        // 말이 끊긴 자리에 빈 줄
        var g = Flow.hearing(Flow.State(), "앞사람 말", 1000)
        g = Flow.hearing(g, "뒷사람 말", 1000 + Flow.GAP_MS + 100)
        ok("끊긴 자리에 빈 줄", Flow.view(g, 6).contains(""), Flow.view(g, 6))

        ok("비면 빈 목록", Flow.view(Flow.State()).isEmpty())

        ok("아랫줄 · 듣는 중", Flow.foot(st, true).contains("되짚기"), Flow.foot(st, true))
        ok("아랫줄 · 되짚는 중", Flow.foot(r, true).startsWith("되짚는 중"), Flow.foot(r, true))
        ok("아랫줄 · 멈춤", Flow.foot(st, false).startsWith("멈춤"), Flow.foot(st, false))
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
