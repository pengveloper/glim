package com.glim.hud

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
        wire(); rules(); deck()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    private fun note(
        key: String = "k1", app: String = "com.kakao.talk", label: String = "카카오톡",
        title: String = "엄마", body: String = "저녁 뭐 먹을래", at: Long = 1700,
        reply: Boolean = true, big: Boolean = false,
    ) = Note.Item(key, app, label, title, body, at, reply, big)

    private fun wire() {
        println("Note · 휴대폰에서 안경으로")

        val n = note()
        val back = Note.read(Note.write(n))
        ok("한 바퀴 돌아도 같다", back.size == 1 && back[0] == n, back)

        val two = Note.read(Note.writeAll(listOf(n, note(key = "k2", title = "형", body = "콜"))))
        ok("여러 개", two.size == 2, two.size)
        ok("둘째도 온전", two[1].title == "형" && two[1].body == "콜")

        val multi = note(body = "첫 줄\n둘째 줄\n셋째 줄")
        val m = Note.read(Note.write(multi))
        ok("여러 줄 본문", m[0].body == "첫 줄\n둘째 줄\n셋째 줄", m[0].body)

        ok("제목이 없어도 된다", Note.read(Note.write(note(title = "")))[0].title == "")
        ok("답장 못 하는 것", !Note.read(Note.write(note(reply = false)))[0].canReply)
        ok("중요 표시", Note.read(Note.write(note(big = true)))[0].big)

        ok("모르는 줄은 넘긴다",
            Note.read("#n k\na com.x\nzz 뭐지\nt 제목\n.\n").firstOrNull()?.title == "제목")
        ok("꾸러미 없는 토막은 버린다", Note.read("#n k\nt 제목\n.\n").isEmpty())
        ok("빈 글은 빈 목록", Note.read("").isEmpty())
        ok("끝 표가 없어도 마지막을 살린다",
            Note.read("#n k\na com.x\nt 제목\n").size == 1)

        ok("줄바꿈을 지운다", Note.one("가\n나\t다") == "가 나 다", Note.one("가\n나\t다"))

        // 안경 → 휴대폰
        val r = Note.Do.Reply("k1", "지금 갈게요 30분쯤")
        val rr = Note.readDo(Note.writeDo(r))
        ok("답장 명령", rr == r, rr)
        ok("빈칸과 한글이 살아남는다",
            (Note.readDo(Note.writeDo(Note.Do.Reply("k", "안녕 hello 안녕"))) as? Note.Do.Reply)?.text == "안녕 hello 안녕")
        ok("버리기", Note.readDo("drop k1") == Note.Do.Drop("k1"))
        ok("열기", Note.readDo("open k1") == Note.Do.Open("k1"))
        ok("모르는 명령은 null", Note.readDo("dance k1") == null)
        ok("값 없는 명령은 null", Note.readDo("drop") == null)
        ok("여러 줄 명령", Note.readDos("drop a\nopen b\n????\n").size == 2)

        // 다른 앱이 휴대폰에 시키는 일
        val act = Note.Do.Act("ab12", """{"do":"copy","text":"두 줄\\n과 빈 칸"}""")
        ok("시키는 일은 속을 건드리지 않고 지나간다", Note.readDo(Note.writeDo(act)) == act, Note.writeDo(act))
        ok("한 줄에 하나", !Note.writeDo(act).contains('\n') && Note.writeDo(act).startsWith("act ab12 "))
        ok("속이 비면 버린다", Note.readDo("act ab12") == null && Note.readDo("act  ") == null)

        // 휴대폰의 자리 빌려 쓰기
        ok("자리를 묻는 줄은 명령이 아니다", Note.readDos("!loc\ndrop a\n").size == 1)
        ok("자리를 묻는 줄을 알아챈다", Note.wantsLoc("drop a\n!loc\n") && !Note.wantsLoc("drop a\n"))
        val loc = Note.writeLoc(37.5745, 126.959, 12.4, 1500)
        ok("자리 한 줄", loc == "37.574500 126.959000 12 1500", loc)
        ok("안경 시계로 옮긴다", Note.readLoc(loc, 100_000) == "37.574500 126.959000 12 98500", Note.readLoc(loc, 100_000))
        ok("지구 밖은 버린다", Note.readLoc("97.0 126.9 5 0", 1) == null)
        ok("0,0 은 못 잡았다는 뜻", Note.readLoc("0 0 5 0", 1) == null)
        ok("너무 오래된 자리는 버린다", Note.readLoc("37.5 126.9 5 900000", 1_000_000) == null)
        ok("칸이 모자라면 버린다", Note.readLoc("37.5 126.9", 1) == null)
        ok("감싸고 풀기", Note.unesc(Note.esc("가 나/다?라")) == "가 나/다?라")
    }

    private fun rules() {
        println("Rule · 무엇을 띄울까")

        val talk = note()
        val ad = note(key = "a1", app = "com.coupang.mobile", label = "쿠팡", title = "오늘의 특가", body = "최대 70%")

        // 규칙이 없으면: 중요한 것만
        val plain = Rule.Book()
        ok("기본은 중요한 것만", Rule.judge(plain, talk) == Rule.Verdict.HIDE)
        ok("중요하면 띄운다", Rule.judge(plain, talk.copy(big = true)) == Rule.Verdict.SHOW)

        var book = Rule.set(Rule.Book(), Rule.One("com.kakao.talk", Rule.Show.ALL))
        ok("다 띄움", Rule.judge(book, talk) == Rule.Verdict.SHOW)
        ok("규칙 없는 앱은 그대로", Rule.judge(book, ad) == Rule.Verdict.HIDE)

        book = Rule.set(book, Rule.One("com.coupang.mobile", Rule.Show.SOME, listOf("배송", "도착")))
        ok("고른 말이 없으면 안 띄움", Rule.judge(book, ad) == Rule.Verdict.HIDE)
        ok("고른 말이 있으면 띄움",
            Rule.judge(book, ad.copy(body = "상품이 배송 중입니다")) == Rule.Verdict.SHOW)
        ok("제목에 있어도 띄움",
            Rule.judge(book, ad.copy(title = "배송 안내")) == Rule.Verdict.SHOW)
        ok("대소문자를 가리지 않는다",
            Rule.judge(Rule.set(Rule.Book(), Rule.One("x", Rule.Show.SOME, listOf("Sale"))),
                note(app = "x", body = "big SALE today")) == Rule.Verdict.SHOW)

        book = Rule.set(book, Rule.One("com.game", Rule.Show.NONE))
        ok("안 띄움", Rule.judge(book, note(app = "com.game", big = true)) == Rule.Verdict.HIDE)

        // 소리 없이
        val hush = Rule.set(Rule.Book(), Rule.One("com.kakao.talk", Rule.Show.ALL, quiet = true))
        ok("소리 없이", Rule.judge(hush, talk) == Rule.Verdict.SILENT)

        // 조용한 시각 — 23:00~07:00
        val night = Rule.Book(listOf(Rule.One("com.kakao.talk", Rule.Show.ALL)), Rule.Quiet(1380, 420))
        ok("한밤에는 소리 없이", Rule.judge(night, talk, minuteOfDay = 120) == Rule.Verdict.SILENT)
        ok("자정 직전도", Rule.judge(night, talk, minuteOfDay = 1400) == Rule.Verdict.SILENT)
        ok("낮에는 그대로", Rule.judge(night, talk, minuteOfDay = 600) == Rule.Verdict.SHOW)
        ok("한밤이라도 중요하면 띄운다",
            Rule.judge(night, talk.copy(big = true), minuteOfDay = 120) == Rule.Verdict.SHOW)
        ok("자정 안 넘는 구간", Rule.Quiet(540, 1080).covers(600) && !Rule.Quiet(540, 1080).covers(1200))
        ok("경계는 여는 쪽만", Rule.Quiet(540, 1080).covers(540) && !Rule.Quiet(540, 1080).covers(1080))

        // 걸을 때
        val walk = Rule.Book(listOf(Rule.One("com.kakao.talk", Rule.Show.ALL)))
        ok("걸을 때는 가린다", Rule.judge(walk, talk, walking = true) == Rule.Verdict.HIDE)
        ok("걸어도 중요한 것은 띄운다",
            Rule.judge(walk, talk.copy(big = true), walking = true) == Rule.Verdict.SHOW)
        val picked = Rule.Book(listOf(Rule.One("com.kakao.talk", Rule.Show.SOME, listOf("엄마", "급함"))))
        ok("걸어도 고른 말은 띄운다",
            Rule.judge(picked, talk.copy(body = "급함"), walking = true) == Rule.Verdict.SHOW)

        // 글로 주고받기
        val b = Rule.Book(
            listOf(
                Rule.One("com.kakao.talk", Rule.Show.ALL),
                Rule.One("com.coupang.mobile", Rule.Show.SOME, listOf("배송", "도착")),
                Rule.One("com.game", Rule.Show.NONE),
                Rule.One("com.mail", Rule.Show.ALL, quiet = true),
            ),
            Rule.Quiet(1380, 420), Rule.Show.SOME,
        )
        val round = Rule.read(Rule.write(b))
        ok("규칙이 한 바퀴 돌아도 같다", round == b, Rule.write(round))
        ok("빈 글은 기본값", Rule.read("") == Rule.Book())
        ok("주석과 쓰레기를 넘긴다",
            Rule.read("# 메모\n???\napp com.x all\n").rules.size == 1)
        ok("말이 안 되는 시각은 버린다", Rule.read("quiet 99 9999").quiet == null)

        ok("사람이 읽는 줄",
            Rule.say(Rule.One("com.kakao.talk", Rule.Show.ALL), "카카오톡") == "카카오톡 · 다 띄움",
            Rule.say(Rule.One("com.kakao.talk", Rule.Show.ALL), "카카오톡"))
        ok("고른 말도 보인다",
            Rule.say(Rule.One("x", Rule.Show.SOME, listOf("배송"))).contains("배송 들어가면"))
        ok("이름이 없으면 꾸러미 끝만",
            Rule.say(Rule.One("com.kakao.talk", Rule.Show.NONE)) == "talk · 안 띄움",
            Rule.say(Rule.One("com.kakao.talk", Rule.Show.NONE)))
    }

    private fun deck() {
        println("Deck · 묶고 줄이기")

        val a = note(key = "1", title = "엄마", body = "밥 먹었니")
        val b = note(key = "2", title = "엄마", body = "전화 좀")
        val c = note(key = "3", title = "형", body = "콜")

        var cards = Deck.put(emptyList(), a, 1000)
        ok("한 장", cards.size == 1 && cards[0].count == 1)
        cards = Deck.put(cards, b, 1100)
        ok("같은 상대는 한 장으로", cards.size == 1, cards.size)
        ok("수가 올라간다", cards[0].count == 2, cards[0].count)
        ok("늦게 온 것이 보인다", cards[0].last.body == "전화 좀")
        cards = Deck.put(cards, c, 1200)
        ok("다른 상대는 새 장", cards.size == 2)
        ok("새 것이 맨 앞", cards[0].last.title == "형")

        ok("제목이 없으면 앱으로 묶는다",
            Deck.groupOf(note(title = "")) == Deck.groupOf(note(title = "", body = "다른 글")))
        ok("제목이 다르면 다른 묶음", Deck.groupOf(a) != Deck.groupOf(c))

        ok("시간이 다 되면 사라진다", Deck.sweep(cards, 1200 + Deck.LIVE_MS + 1).isEmpty())
        ok("아직이면 남는다", Deck.sweep(cards, 1300).size == 2)
        ok("손으로 치우기", Deck.drop(cards, Deck.groupOf(c)).size == 1)

        val many = (1..20).fold(emptyList<Deck.Card>()) { acc, i ->
            Deck.put(acc, note(key = "$i", title = "사람$i"), i.toLong())
        }
        ok("너무 많으면 버린다", many.size == Deck.KEEP, many.size)
        ok("남은 것은 새 것", many.first().last.title == "사람20")

        // 렌즈 폭
        ok("한글은 두 칸", Deck.width("가나") == 4 && Deck.width("ab") == 2)
        ok("짧으면 그대로", Deck.clip("짧다", 20) == "짧다")
        val long = "아주 긴 제목이 들어와서 한 줄을 넘어가는 경우입니다"
        ok("길면 자른다", Deck.width(Deck.clip(long, 20)) <= 20, Deck.width(Deck.clip(long, 20)))
        ok("자르면 표를 붙인다", Deck.clip(long, 20).endsWith("…"))

        val wrapped = Deck.wrap("한 줄에 다 안 들어가는 꽤 긴 본문을 접어 봅니다", 16)
        ok("접힌다", wrapped.size > 1, wrapped)
        ok("어느 줄도 폭을 안 넘는다", wrapped.all { Deck.width(it) <= 16 }, wrapped.map { Deck.width(it) })
        val oneWord = Deck.wrap("가".repeat(40), 16)
        ok("한 낱말이 길어도 접는다", oneWord.all { Deck.width(it) <= 16 }, oneWord.map { Deck.width(it) })
        ok("빈 글도 한 줄", Deck.wrap("").size == 1)

        val card = Deck.Card(Deck.groupOf(a), a.copy(body = "밥 먹었니 오늘은 집에 몇 시에 오니"), 3, 1000)
        val ls = Deck.lines(card)
        ok("첫 줄은 제목과 수", ls[0] == "엄마 (3)", ls[0])
        ok("줄 수를 지킨다", ls.size <= Deck.LINES, ls.size)
        ok("본문이 들어간다", ls.drop(1).joinToString(" ").contains("밥 먹었니"))

        val listed = Deck.list(cards, 0)
        ok("목록 첫 줄에 표", listed[0].startsWith("▸ "), listed[0])
        ok("나머지는 들여쓰기", listed[1].startsWith("  "))
        ok("비면 안내", Deck.list(emptyList(), 0)[0].contains("없습니다"))
        val manyList = Deck.list(many, 7)
        ok("고른 것이 보이는 쪽을 연다", manyList.any { it.startsWith("▸ ") }, manyList)
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
