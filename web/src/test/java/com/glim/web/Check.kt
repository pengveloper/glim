package com.glim.web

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
        wrap(); pages(); addr(); queue(); paper(); files()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (run() > 0) kotlin.system.exitProcess(1)
    }

    private val SAMPLE = Reader.Doc(
        title = "안경 앱 만들기",
        url = "https://x-docs.rokid.com/guide",
        site = "x-docs.rokid.com",
        blocks = listOf(
            Reader.Block.Head("시작하기"),
            Reader.Block.Para("안경은 Android 12 를 기반으로 돌고, 앱은 APK 하나로 넣습니다. 자세한 것은 설치 안내[1]를 보세요."),
            Reader.Block.Item("화면은 폭 480 입니다"),
            Reader.Block.Item("검은색은 투명하게 보입니다"),
            Reader.Block.Head("입력"),
            Reader.Block.Para("관자놀이 터치패드와 음성, 그리고 반지를 씁니다."),
            Reader.Block.Code("adb install -r app.apk"),
        ),
        links = listOf(Reader.Link(1, "설치 안내", "https://x-docs.rokid.com/install")),
    )

    private fun wrap() {
        println("Reader — 렌즈 폭으로 다시 흘리기")

        ok("한글은 두 칸", Reader.cols('가') == 2 && Reader.cols('a') == 1)
        ok("폭 재기", Reader.width("가a") == 3)

        val w = Reader.wrap("안경은 Android 12 를 기반으로 돌고, 앱은 APK 하나로 넣습니다.", 20)
        ok("모든 줄이 폭 안에", w.all { Reader.width(it) <= 20 }, w)
        ok("앞뒤 빈칸이 없습니다", w.none { it != it.trim() }, w)
        ok("글자를 잃지 않습니다",
            w.joinToString("").replace(" ", "") ==
                "안경은 Android 12 를 기반으로 돌고, 앱은 APK 하나로 넣습니다.".replace(" ", ""), w)

        val long = Reader.wrap("a".repeat(100), 12)
        ok("한 줄보다 긴 낱말은 그때만 끊습니다", long.size == 9 && long.all { it.length <= 12 }, long.size)

        val ko = Reader.wrap("빈칸없이붙여쓴아주긴한국어문장을렌즈폭에맞춰끊어야합니다", 12)
        ok("빈칸 없는 한국어도 칸에 맞춰 끊습니다", ko.all { Reader.width(it) <= 12 } && ko.size > 1, ko)

        ok("빈 글은 빈 목록", Reader.wrap("").isEmpty())
        ok("여러 줄", Reader.wrap("첫 줄\n둘째 줄", 20).size == 2)
    }

    private fun pages() {
        println("Reader — 쪽 나누기")

        val ps = Reader.paginate(SAMPLE, cols = 36, per = 7)
        ok("쪽이 생깁니다", ps.isNotEmpty(), ps.size)
        ok("쪽 번호가 이어집니다", ps.mapIndexed { i, p -> p.at == i + 1 }.all { it })
        ok("모든 쪽이 같은 총수를 압니다", ps.all { it.of == ps.size })
        ok("한 쪽이 정해진 줄을 넘지 않습니다", ps.all { it.lines.size <= 7 }, ps.map { it.lines.size })
        ok("빈 쪽이 없습니다", ps.none { it.lines.isEmpty() })
        ok("쪽 끝이 빈 줄로 끝나지 않습니다", ps.none { it.lines.last().kind == Reader.Kind.GAP })
        ok("제목이 쪽 맨 아래에 혼자 남지 않습니다",
            ps.none { it.lines.size > 1 && it.lines.last().kind == Reader.Kind.HEAD })

        val all = ps.flatMap { it.lines }.filter { it.kind != Reader.Kind.GAP }.joinToString(" ") { it.text }
        ok("본문이 다 들어 있습니다", all.contains("Android 12") && all.contains("반지"), all.take(60))
        ok("목록에 점이 붙습니다", ps.flatMap { it.lines }.any { it.kind == Reader.Kind.ITEM && it.text.startsWith("· ") })
        ok("코드는 코드로", ps.flatMap { it.lines }.any { it.kind == Reader.Kind.CODE && it.text.contains("adb") })

        ok("링크를 번호로 찾습니다", Reader.link(SAMPLE, 1)?.href == "https://x-docs.rokid.com/install")
        ok("없는 번호는 null", Reader.link(SAMPLE, 9) == null)
        val onPage = ps.firstOrNull { p -> p.lines.any { it.text.contains("[1]") } }
        ok("쪽에 뜬 링크만 추립니다", onPage != null && Reader.linksOn(SAMPLE, onPage).size == 1)

        ok("읽는 시간", Reader.minutes(SAMPLE) >= 1, Reader.minutes(SAMPLE))

        val empty = Reader.paginate(Reader.Doc("빈 글", "https://a.b", emptyList()))
        ok("본문이 없어도 쪽 하나", empty.size == 1 && empty[0].lines.isEmpty())
    }

    private fun addr() {
        println("Addr — 말한 것을 주소로")

        ok("전체 주소", Addr.read("https://example.com/a") == Addr.What.Open("https://example.com/a"))
        ok("http 도", Addr.read("http://a.b") == Addr.What.Open("http://a.b"))
        ok("꼬리가 있으면 주소", Addr.read("x-docs.rokid.com") == Addr.What.Open("https://x-docs.rokid.com"))
        ok("길까지 붙은 것", Addr.read("example.com/a/b") == Addr.What.Open("https://example.com/a/b"))
        ok("localhost", Addr.read("localhost:8080") == Addr.What.Open("https://localhost:8080"))

        val f = Addr.read("로키드 글래스 개발 문서")
        ok("빈칸이 있으면 찾습니다", f is Addr.What.Find, f)
        ok("찾는 말을 담습니다", (f as Addr.What.Find).words == "로키드 글래스 개발 문서")
        ok("한글을 감쌉니다", f.url.startsWith(Addr.SEARCH) && !f.url.contains("로키드"), f.url.take(50))

        ok("점 없는 한 낱말은 찾습니다", Addr.read("로키드") is Addr.What.Find)
        ok("파일", Addr.read("/sdcard/Download/a.pdf") == Addr.What.File("/sdcard/Download/a.pdf"))
        ok("file 주소", Addr.read("file:///sdcard/a.html") == Addr.What.File("/sdcard/a.html"))
        ok("빈 글은 null", Addr.read("  ") == null)

        ok("사이트 이름", Addr.site("https://www.example.com/a/b") == "example.com", Addr.site("https://www.example.com/a/b"))

        ok("절대 주소는 그대로", Addr.resolve("https://a.b/x/", "https://c.d/y") == "https://c.d/y")
        ok("슬래시로 시작", Addr.resolve("https://a.b/x/y", "/z") == "https://a.b/z", Addr.resolve("https://a.b/x/y", "/z"))
        ok("같은 자리", Addr.resolve("https://a.b/x/y.html", "z.html") == "https://a.b/x/z.html",
            Addr.resolve("https://a.b/x/y.html", "z.html"))
        ok("위로 올라가기", Addr.resolve("https://a.b/x/y/z.html", "../w.html") == "https://a.b/x/w.html",
            Addr.resolve("https://a.b/x/y/z.html", "../w.html"))
        ok("스킴 없는 //", Addr.resolve("https://a.b/x", "//c.d/y") == "https://c.d/y")
    }

    private fun queue() {
        println("Queue — 읽기 대기열")

        val text = Queue.write(SAMPLE)
        val back = Queue.read(text)
        ok("되읽힙니다", back != null)
        ok("제목", back!!.title == SAMPLE.title, back.title)
        ok("주소", back.url == SAMPLE.url)
        ok("사이트", back.site == SAMPLE.site)
        ok("링크", back.links == SAMPLE.links, back.links)
        ok("덩이 수", back.blocks.size == SAMPLE.blocks.size, "${back.blocks.size} / ${SAMPLE.blocks.size}")
        ok("덩이 종류와 글이 같습니다", back.blocks == SAMPLE.blocks, back.blocks.take(2))

        val pagesBefore = Reader.paginate(SAMPLE)
        val pagesAfter = Reader.paginate(back)
        ok("쪽도 그대로", pagesBefore == pagesAfter)

        ok("빈 글은 null", Queue.read("") == null)
        ok("모르는 줄은 넘깁니다", Queue.read("???\n#t 제목\np 본문")?.title == "제목")

        val n = Queue.nameOf("https://x-docs.rokid.com/guide?a=1")
        ok("파일 이름", n.endsWith(".glim") && !n.contains('/') && !n.contains('?'), n)
        ok("아주 긴 주소도 짧게", Queue.nameOf("https://a.b/" + "x".repeat(500)).length <= 85)

        val many = (1..50).map { Queue.Item("u$it", "t$it", 1, it.toLong()) }
        ok("오래된 것부터 버립니다", Queue.trim(many, 40).size == 40)
        ok("남은 것은 최근 것", Queue.trim(many, 40).minOf { it.at } == 11L, Queue.trim(many, 40).minOf { it.at })
        ok("적으면 그대로", Queue.trim(many.take(5), 40).size == 5)
    }

    // ---- 문서 되흘리기 ----

    private fun paper() {
        println("Paper · 종이 글 되흘리기")

        // 숫자가 다른 꼬리글도 같은 줄로 봅니다
        ok("숫자는 # 으로", Paper.norm("- 12 -") == "- # -", Paper.norm("- 12 -"))
        ok("연이은 숫자도 하나로", Paper.norm("2026년 3월") == "#년 #월", Paper.norm("2026년 3월"))

        ok("맨숫자는 쪽 번호", Paper.pageNo("12"))
        ok("꾸민 쪽 번호", Paper.pageNo("- 7 -"))
        ok("몇 쪽 중 몇 쪽", Paper.pageNo("3 / 40"))
        ok("한글 쪽 번호", Paper.pageNo("12쪽"))
        ok("로마 숫자", Paper.pageNo("iv"))
        ok("본문은 쪽 번호가 아니다", !Paper.pageNo("2026년 예산 계획"))
        ok("긴 줄은 쪽 번호가 아니다", !Paper.pageNo("12345678901234"))

        val pages = listOf(
            "로키드 안내서\n\n첫 쪽 제목입니다\n\n이 글은 종이 폭에 맞춰 줄이\n끊겨 있습니다. 그래서 한 문단이\n세 줄로 갈라져 있습니다.\n- 1 -",
            "로키드 안내서\n\n두 번째 문단도 마찬가지로 줄이\n끊겨 있습니다.\n- 2 -",
            "로키드 안내서\n\n세 번째 쪽입니다.\n- 3 -",
        )
        val head = Paper.running(pages)
        ok("머리글을 찾는다", "로키드 안내서" in head, head)
        ok("꼬리글도 찾는다", "- # -" in head, head)
        ok("쪽이 둘이면 찾지 않는다", Paper.running(pages.take(2)).isEmpty())

        val doc = Paper.fromPages(pages, "안내서", "/sdcard/Download/guide.pdf")
        val text = doc.blocks.joinToString(" | ") {
            when (it) {
                is Reader.Block.Head -> "H:" + it.text
                is Reader.Block.Para -> "P:" + it.text
                is Reader.Block.Item -> "I:" + it.text
                is Reader.Block.Quote -> "Q:" + it.text
                is Reader.Block.Code -> "C:" + it.text
            }
        }
        ok("머리글이 본문에 안 섞인다", !text.contains("로키드 안내서"), text)
        ok("쪽 번호가 안 섞인다", !text.contains("- 1 -"), text)
        ok("제목을 가려낸다", text.contains("H:첫 쪽 제목입니다"), text)
        ok("끊긴 줄을 한 문단으로 잇는다",
            text.contains("P:이 글은 종이 폭에 맞춰 줄이 끊겨 있습니다. 그래서 한 문단이 세 줄로 갈라져 있습니다."), text)
        ok("문서 이름이 들어간다", doc.site == "guide.pdf", doc.site)
        ok("쪽이 나뉜다", Reader.paginate(doc).isNotEmpty())

        // 잘린 낱말 붙이기
        val cut = Paper.fromPages(
            listOf("The quick brown fox jumps over the lazy dog and then infor-\nmation flows onward through the field.\n\n\n"),
            "t", "a.pdf")
        ok("줄 끝에서 잘린 낱말을 붙인다",
            (cut.blocks.first() as Reader.Block.Para).text.contains("information flows"),
            cut.blocks.first())

        // 한글끼리는 빈칸 없이
        val b = StringBuilder("종이 폭에 맞춰 줄이")
        Paper.join(b, "끊겼습니다")
        ok("한글은 빈칸을 넣어 잇는다", b.toString() == "종이 폭에 맞춰 줄이 끊겼습니다", b.toString())
        val ja = StringBuilder("日本語の文")
        Paper.join(ja, "章です")
        ok("한자·가나는 빈칸 없이", ja.toString() == "日本語の文章です", ja.toString())
        val e = StringBuilder("hello")
        Paper.join(e, "world")
        ok("영어는 빈칸을 넣는다", e.toString() == "hello world", e.toString())
        val mix = StringBuilder("한글")
        Paper.join(mix, "English")
        ok("섞이면 빈칸을 넣는다", mix.toString() == "한글 English", mix.toString())
        ok("빈칸 없이 이을 글자 가리기",
            Paper.noSpace('文') && Paper.noSpace('の') && !Paper.noSpace('글') && !Paper.noSpace('a'))

        ok("대문자만인 줄은 제목", Paper.isHead("CHAPTER ONE"))
        ok("끝맺으면 제목이 아니다", !Paper.isHead("This is a sentence."))
        ok("짧은 줄은 제목", Paper.isHead("머리말"))

        // 마크다운
        val md = Paper.fromText(
            "# 큰 제목\n\n본문 한 줄.\n\n- 첫째\n- 둘째\n\n> 따온 글\n\n```\nfun main() {}\n```\n",
            "노트", "/sdcard/Download/note.md")
        val kinds = md.blocks.map { it::class.simpleName }
        ok("마크다운 제목", kinds.firstOrNull() == "Head", kinds)
        ok("목록을 가려낸다", kinds.count { it == "Item" } == 2, kinds)
        ok("따온 글", kinds.contains("Quote"), kinds)
        ok("코드 담", kinds.contains("Code"), kinds)
        ok("코드 안의 글은 그대로",
            md.blocks.filterIsInstance<Reader.Block.Code>().first().text.contains("fun main()"))
        ok("가로줄은 버린다", Paper.fromText("가\n\n---\n\n나", "t", "a.md").blocks.size == 2)

        ok("빈 글도 터지지 않는다", Paper.fromText("", "t", "a.txt").blocks.isEmpty())
        ok("빈 쪽도 터지지 않는다", Paper.fromPages(emptyList(), "t", "a.pdf").blocks.isEmpty())

        ok("확장자를 뗀 제목", Paper.titleOf("2026_예산_계획.pdf") == "2026 예산 계획", Paper.titleOf("2026_예산_계획.pdf"))
        ok("확장자가 없으면 그대로", Paper.titleOf("README") == "README")
    }

    // ---- 문서 고르기 ----

    private fun files() {
        println("Files · 받아 둔 문서 고르기")

        ok("PDF", Files.kindOf("a.pdf") == Files.Kind.PDF)
        ok("HTML", Files.kindOf("a.HTM") == Files.Kind.HTML)
        ok("글", Files.kindOf("a.md") == Files.Kind.TEXT)
        ok("모르는 것은 null", Files.kindOf("a.mp4") == null)
        ok("MIME 이 이긴다", Files.kindOf("a.bin", "application/pdf") == Files.Kind.PDF)
        ok("MIME 에 붙은 꼬리를 떼고 본다",
            Files.kindOf("a.bin", "text/plain; charset=utf-8") == Files.Kind.TEXT)
        ok("확장자가 없고 MIME 도 모르면 null", Files.kindOf("noext") == null)

        ok("바이트", Files.size(900) == "900 B", Files.size(900))
        ok("킬로바이트", Files.size(2048) == "2 KB", Files.size(2048))
        ok("메가바이트", Files.size(2_621_440) == "2.5 MB", Files.size(2_621_440))
        ok("큰 것은 소수점 없이", Files.size(300L * 1048576) == "300 MB", Files.size(300L * 1048576))

        val raw = listOf(
            Files.Item("새.pdf", "/a/새.pdf", Files.Kind.PDF, 100, 300),
            Files.Item(".숨은.pdf", "/a/.숨은.pdf", Files.Kind.PDF, 100, 400),
            Files.Item("빈.pdf", "/a/빈.pdf", Files.Kind.PDF, 0, 500),
            Files.Item("옛.txt", "/a/옛.txt", Files.Kind.TEXT, 100, 100),
            Files.Item("새.pdf", "/a/새.pdf", Files.Kind.PDF, 100, 300),
        )
        val list = Files.tidy(raw)
        ok("숨은 파일을 버린다", list.none { it.name.startsWith('.') })
        ok("빈 파일을 버린다", list.none { it.bytes == 0L })
        ok("같은 경로는 하나로", list.count { it.path == "/a/새.pdf" } == 1)
        ok("새 것부터", list.first().name == "새.pdf", list.map { it.name })
        ok("개수 자르기", Files.tidy((1..80).map {
            Files.Item("f$it", "/p/$it", Files.Kind.TEXT, 1, it.toLong())
        }, 60).size == 60)

        val many = (1..14).map { Files.Item("f$it", "/p/$it", Files.Kind.TEXT, 1, it.toLong()) }
        val pg = Files.pages(many)
        ok("쪽 수", pg.size == 3, pg.size)
        ok("한 쪽에 여섯 개", pg[0].size == Files.PER)
        ok("마지막 쪽은 남은 만큼", pg[2].size == 2, pg[2].size)
        ok("비어도 쪽 하나", Files.pages(emptyList()).size == 1)

        val sorted = Files.tidy(many)
        ok("첫 쪽 1번은 가장 새 것", Files.at(sorted, 0, 1)?.path == "/p/14", Files.at(sorted, 0, 1)?.path)
        ok("둘째 쪽 1번", Files.at(sorted, 1, 1)?.path == sorted[6].path)
        ok("없는 번호는 null", Files.at(sorted, 2, 5) == null)
        ok("0번은 null", Files.at(sorted, 0, 0) == null)
        ok("쪽 수를 넘으면 null", Files.at(sorted, 9, 1) == null)

        ok("꼬리말", Files.Item("a.pdf", "/a", Files.Kind.PDF, 2048).tail() == "PDF · 2 KB",
            Files.Item("a.pdf", "/a", Files.Kind.PDF, 2048).tail())
        ok("크기를 모르면 종류만", Files.Item("a.pdf", "/a", Files.Kind.PDF, 1).tail() == "PDF · 1 B")

        val long = "아주아주_긴_이름을_가진_문서_파일_이름입니다_정말로.pdf"
        val f = Files.fold(long, 24)
        ok("긴 이름을 줄인다", Reader.width(f) <= 24, "${Reader.width(f)} · $f")
        ok("가운데를 접는다", f.contains("…") && f.endsWith("로.pdf"), f)
        ok("짧은 이름은 그대로", Files.fold("a.pdf", 24) == "a.pdf")
        ok("폭이 없으면 빈 글", Files.fold("a.pdf", 1) == "")
    }
}
