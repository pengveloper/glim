package com.glim.bus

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
        msg(); say(); sort(); lens(); setup()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private fun msg() {
        println("Bus · 도착 메시지 풀기")

        // 서울시 API 가 실제로 주는 꼴들
        val a = Bus.readMsg("3분26초후[2번째 전]")
        ok("분과 초", a.seconds == 206, a.seconds)
        ok("몇 정류장 앞인지", a.stops == 2, a.stops)
        ok("오는 중이다", a.state.isEmpty())

        val b = Bus.readMsg("곧 도착")
        ok("곧 도착은 0초", b.seconds == 0, b.seconds)
        ok("곧 도착도 오는 중", b.state.isEmpty())
        ok("곧으로 센다", b.soon)

        val c = Bus.readMsg("곧 도착[1번째 전]")
        ok("곧 도착에도 정류장 수", c.stops == 1, c.stops)

        ok("출발 대기", Bus.readMsg("출발대기").state == "출발 대기")
        ok("운행 끝", Bus.readMsg("운행종료").state == "운행 끝")
        ok("회차 대기", Bus.readMsg("회차대기").state == "회차 대기")
        ok("빈칸이 섞여도", Bus.readMsg("출발 대기").state == "출발 대기")

        val d = Bus.readMsg("12분후[8번째 전]")
        ok("분만 있을 때", d.seconds == 720, d.seconds)
        ok("정류장 수도", d.stops == 8)

        val e = Bus.readMsg("45초후")
        ok("초만 있을 때", e.seconds == 45, e.seconds)
        ok("1분 안쪽은 곧", e.soon)

        ok("빈 글은 정보 없음", Bus.readMsg("").state == "정보 없음")
        ok("null 도", Bus.readMsg(null).state == "정보 없음")

        // 못 알아들으면 원문 그대로. 틀린 숫자를 지어내면 버스를 놓칩니다.
        val f = Bus.readMsg("차고지대기중")
        ok("모르는 글은 그대로", f.state == "차고지대기중", f.state)
        ok("모르는 글은 시간이 없다", f.seconds < 0)

        // 전국 API 는 숫자로 줍니다
        ok("초를 그대로", Bus.fromSeconds(200, 3).seconds == 200)
        ok("음수는 정보 없음", Bus.fromSeconds(-1).state == "정보 없음")
        ok("저상 표시", Bus.fromSeconds(100, 1, low = true).low)
    }

    private fun say() {
        println("Bus · 사람이 읽을 꼴")

        ok("1분 안쪽은 곧", Bus.say(Bus.Coming(seconds = 30)) == "곧")
        ok("정각 1분", Bus.say(Bus.Coming(seconds = 60)) == "1분", Bus.say(Bus.Coming(seconds = 60)))
        ok("초는 버린다", Bus.say(Bus.Coming(seconds = 206)) == "3분", Bus.say(Bus.Coming(seconds = 206)))
        ok("까닭이 있으면 그걸", Bus.say(Bus.Coming(state = "운행 끝")) == "운행 끝")
        ok("없으면 줄표", Bus.say(null) == "―")
        ok("시간을 모르면 줄표", Bus.say(Bus.Coming(seconds = -1)) == "―")

        ok("정류장 수", Bus.stopsSay(Bus.Coming(stops = 3)) == "3정류장")
        ok("모르면 빈 글", Bus.stopsSay(Bus.Coming()) == "")

        ok("혼잡도", Bus.crowdSay(3) == "혼잡" && Bus.crowdSay(1) == "여유")
        ok("모르면 빈 글", Bus.crowdSay(0) == "")

        ok("미터", Bus.metersSay(123) == "120m", Bus.metersSay(123))
        ok("킬로미터", Bus.metersSay(1450) == "1.5km", Bus.metersSay(1450))
        ok("모르면 빈 글", Bus.metersSay(-1) == "")
    }

    private fun line(name: String, sec: Int, state: String = "") =
        Bus.Line(name, first = if (state.isNotEmpty()) Bus.Coming(state = state) else Bus.Coming(seconds = sec))

    private fun sort() {
        println("Bus · 줄 세우기")

        val ls = listOf(
            line("602", 600),
            line("7016", 120),
            line("110B", 0, state = "운행 끝"),
            line("470", 300),
        )
        val s = Bus.sort(ls)
        ok("빨리 오는 것부터", s.map { it.name } == listOf("7016", "470", "602", "110B"), s.map { it.name })
        ok("안 오는 것은 맨 뒤", s.last().name == "110B")

        // 안 오는 것끼리는 이름 순
        val dead = Bus.sort(listOf(line("9", 0, "운행 끝"), line("100", 0, "운행 끝"), line("20", 0, "운행 끝")))
        ok("안 오는 것끼리는 이름 순", dead.map { it.name } == listOf("9", "20", "100"), dead.map { it.name })

        ok("숫자를 자릿수로 맞춘다", Bus.natural("100") < Bus.natural("1100"))
        ok("한 자리가 앞", Bus.natural("9") < Bus.natural("20"))
        ok("글자가 섞여도", Bus.natural("N15").startsWith("N"))
        ok("같은 숫자면 뒤 글자로", Bus.natural("110A") < Bus.natural("110B"))

        val stops = listOf(
            Bus.Stop("1", "11001", "독립문역", 300),
            Bus.Stop("2", "11002", "영천시장", 80),
            Bus.Stop("2", "11002", "영천시장", 80),
            Bus.Stop("3", "11003", "", 10),
            Bus.Stop("4", "11004", "서대문역", -1),
        )
        val n = Bus.near(stops)
        ok("가까운 것부터", n.first().name == "영천시장", n.map { it.name })
        ok("같은 정류소는 하나로", n.count { it.id == "2" } == 1)
        ok("이름 없는 것은 버린다", n.none { it.name.isBlank() })
        ok("거리를 모르면 뒤로", n.last().name == "서대문역", n.map { it.name })
        ok("개수를 자른다", Bus.near((1..20).map { Bus.Stop("$it", "$it", "정류소$it", it) }, 8).size == 8)
    }

    private fun lens() {
        println("Bus · 렌즈에 올리기")

        ok("한글은 두 칸", Bus.width("가나") == 4)
        ok("짧으면 그대로", Bus.clip("602", 10) == "602")
        val long = "아주 긴 정류소 이름입니다"
        ok("길면 자른다", Bus.width(Bus.clip(long, 12)) <= 12, Bus.width(Bus.clip(long, 12)))
        ok("자르면 표를 붙인다", Bus.clip(long, 12).endsWith("…"))

        val l = Bus.Line("7016", "간선", Bus.Coming(seconds = 120, stops = 2, low = true, crowd = 2),
            Bus.Coming(seconds = 600))
        val r = Bus.row(l, 24)
        ok("한 줄 폭을 지킨다", Bus.width(r) == 24, "${Bus.width(r)} · $r")
        ok("노선 이름이 왼쪽", r.startsWith("7016"), r)
        ok("시간이 오른쪽", r.trimEnd().endsWith("10분"), r)
        ok("두 대를 함께", r.contains("2분·10분"), r)

        // 시간이 세로로 줄 맞아야 흘깃 봐도 읽힙니다
        val rows = listOf(
            Bus.row(Bus.Line("7016", first = Bus.Coming(seconds = 120)), 24),
            Bus.row(Bus.Line("602", first = Bus.Coming(seconds = 600)), 24),
        )
        ok("폭이 같다", rows.map { Bus.width(it) }.distinct().size == 1, rows)

        val one = Bus.row(Bus.Line("110B", first = Bus.Coming(state = "운행 끝")), 24)
        ok("안 오는 것도 한 줄", Bus.width(one) == 24, one)

        val lines = (1..12).map { Bus.Line("노선$it", first = Bus.Coming(seconds = it * 60)) }
        val p0 = Bus.page(lines, 0)
        ok("한 쪽에 다섯", p0.size == 5, p0.size)
        ok("고른 것에 표", p0[0].startsWith("▸"), p0[0])
        val p7 = Bus.page(lines, 7)
        ok("고른 것이 보이는 쪽", p7.any { it.startsWith("▸") }, p7)
        ok("비면 알려 준다", Bus.page(emptyList(), 0)[0].contains("없습니다"))

        val sp = Bus.stopPage(listOf(
            Bus.Stop("1", "11001", "독립문역", 80),
            Bus.Stop("2", "11002", "영천시장", 240),
        ), 0, max = 24)
        ok("정류소 줄도 폭을 지킨다", sp.all { Bus.width(it) == 24 }, sp.map { Bus.width(it) })
        ok("거리가 오른쪽", sp[0].trimEnd().endsWith("80m"), sp[0])
        ok("정류소가 없으면 알려 준다", Bus.stopPage(emptyList(), 0)[0].contains("없습니다"))

        ok("아랫줄에 자세한 것",
            Bus.foot(l) == "간선 · 2정류장 · 저상 · 보통", Bus.foot(l))
        ok("없으면 빈 글", Bus.foot(null) == "")
        ok("도착 정보가 없으면 종류만",
            Bus.foot(Bus.Line("602", "지선")) == "지선", Bus.foot(Bus.Line("602", "지선")))
    }

    private fun setup() {
        println("Setup · 열쇠 QR")

        val a = Setup.parse("GLIMB1 key=abc123 where=seoul")
        ok("서울로 읽는다", (a as? Setup.Result.Ok)?.conf?.where == Setup.Where.SEOUL, a)
        ok("열쇠를 읽는다", (a as Setup.Result.Ok).conf.key == "abc123")
        ok("이름표", a.conf.label() == "서울시", a.conf.label())

        val b = Setup.parse("GLIMB1 key=abc where=tago city=25")
        ok("전국으로 읽는다", (b as? Setup.Result.Ok)?.conf?.where == Setup.Where.TAGO, b)
        ok("도시 코드", (b as Setup.Result.Ok).conf.city == "25")
        ok("전국 이름표", b.conf.label() == "전국 · 25", b.conf.label())

        ok("where 가 없으면 서울",
            (Setup.parse("GLIMB1 key=abc") as Setup.Result.Ok).conf.where == Setup.Where.SEOUL)
        ok("한글로 전국이라 써도 된다",
            (Setup.parse("GLIMB1 key=abc where=전국 city=11") as Setup.Result.Ok).conf.where == Setup.Where.TAGO)

        ok("열쇠가 없으면 거절", Setup.parse("GLIMB1 where=seoul") is Setup.Result.Bad)
        ok("전국인데 도시 코드가 없으면 거절",
            Setup.parse("GLIMB1 key=abc where=tago") is Setup.Result.Bad)
        ok("우리 QR 이 아니면 거절", Setup.parse("GLIM1 url=http://a.b") is Setup.Result.Bad)
        ok("빈 QR", Setup.parse("") is Setup.Result.Bad)
        ok("null", Setup.parse(null) is Setup.Result.Bad)

        ok("따옴표로 묶은 값",
            Setup.fields("""a="두 낱말" b=1""")["a"] == "두 낱말",
            Setup.fields("""a="두 낱말" b=1"""))
        ok("열쇠에 들어가는 기호도 지나간다",
            (Setup.parse("GLIMB1 key=aB3%2Fx%2Bz%3D%3D") as Setup.Result.Ok).conf.key == "aB3%2Fx%2Bz%3D%3D")
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}