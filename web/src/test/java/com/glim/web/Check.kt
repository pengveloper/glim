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
        wrap(); pages(); addr(); queue()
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
}
