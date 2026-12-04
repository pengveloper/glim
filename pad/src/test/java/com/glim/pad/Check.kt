package com.glim.pad

/**
 * 순수 로직만 돌려 보는 확인용 실행기. 안드로이드 SDK 없이 `kotlinc` 만으로 돌아갑니다.
 * 정식 시험은 같은 폴더의 JUnit 쪽이고, 이 파일은 기기도 네트워크도 없는 자리에서 쓰는 도구입니다.
 */
object Check {

    private var pass = 0
    private var fail = 0

    private fun ok(what: String, cond: Boolean, got: Any? = null) {
        if (cond) pass++ else { fail++; println("  FAIL  $what" + if (got != null) "  (받은 값: $got)" else "") }
    }

    fun run(): Int {
        pass = 0; fail = 0
        wire(); http(); pairing(); net(); qr()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (run() > 0) kotlin.system.exitProcess(1)
    }

    private fun wire() {
        println("Wire — 휴대폰이 보내는 조작 읽기")
        val W = 480; val H = 640

        val one = Wire.parse("t 240 310", W, H)
        ok("누름 하나", one == listOf(Wire.Act.Tap(240, 310)), one)

        val many = Wire.parse("t 1 2\ns 10 20 30 40 200\nk back\nd up\nc\ne", W, H)
        ok("묶음을 순서대로", many.size == 6, many.size)
        ok("쓸기", many[1] == Wire.Act.Swipe(10, 20, 30, 40, 200), many[1])
        ok("전체 동작", many[2] == Wire.Act.Global("back"), many[2])
        ok("방향", many[3] == Wire.Act.Pad("up"), many[3])
        ok("비움", many[4] == Wire.Act.Clear)
        ok("확인", many[5] == Wire.Act.Enter)

        // 화면 밖 좌표는 안으로 당깁니다
        val out = Wire.parse("t 9999 -5", W, H).first() as Wire.Act.Tap
        ok("오른쪽 밖은 끝으로", out.x == W - 1, out.x)
        ok("음수는 0으로", out.y == 0, out.y)

        // 쓸기 시간 범위
        val fast = Wire.parse("s 0 0 1 1 1", W, H).first() as Wire.Act.Swipe
        ok("너무 짧은 쓸기는 올려 줍니다", fast.ms == Wire.MS_MIN, fast.ms)
        val slow = Wire.parse("s 0 0 1 1 99999", W, H).first() as Wire.Act.Swipe
        ok("너무 긴 쓸기는 잘라 줍니다", slow.ms == Wire.MS_MAX, slow.ms)
        val noMs = Wire.parse("s 0 0 1 1", W, H)
        ok("시간을 안 주면 기본값", noMs.size == 1 && (noMs[0] as Wire.Act.Swipe).ms == 160L, noMs)

        // 글자
        val t = Wire.parse("x %EC%95%88%EB%85%95+%ED%95%98%EC%84%B8%EC%9A%94", W, H).first() as Wire.Act.Text
        ok("퍼센트로 감싼 한글", t.text == "안녕 하세요", t.text)
        ok("감싸지 않은 글도", (Wire.parse("x hello", W, H).first() as Wire.Act.Text).text == "hello")
        ok("빈 글은 버립니다", Wire.parse("x ", W, H).isEmpty())
        ok("아주 긴 글은 자릅니다",
            (Wire.parse("x " + "가".repeat(5000), W, H).first() as Wire.Act.Text).text.length == Wire.TEXT_MAX)

        // 틀린 줄은 버리고 나머지는 살립니다
        val mixed = Wire.parse("t abc def\nk 없는동작\nq\nt 5 5", W, H)
        ok("틀린 줄만 버립니다", mixed == listOf(Wire.Act.Tap(5, 5)), mixed)
        ok("빈 줄은 넘깁니다", Wire.parse("\n\n\nt 1 1\n\n", W, H).size == 1)
        ok("빈 몸통", Wire.parse("", W, H).isEmpty())

        // 묶음 수 제한
        ok("한 번에 받는 수를 막습니다", Wire.parse("t 1 1\n".repeat(500), W, H, max = 200).size == 200)

        // 모르는 전체 동작·방향은 받지 않습니다
        ok("모르는 전체 동작은 버립니다", Wire.parse("k reboot", W, H).isEmpty())
        ok("모르는 방향은 버립니다", Wire.parse("d diagonal", W, H).isEmpty())

        // 사람이 읽을 설명
        ok("설명", Wire.describe(Wire.Act.Global("home")) == "홈", Wire.describe(Wire.Act.Global("home")))
        ok("설명(글자)", Wire.describe(Wire.Act.Text("가나다")) == "글자 3자")

        // 퍼센트 풀기의 모서리
        ok("잘린 퍼센트는 글자 그대로", Wire.unescape("abc%") == "abc%", Wire.unescape("abc%"))
        ok("퍼센트가 없으면 그대로", Wire.unescape("plain") == "plain")
        ok("더하기는 빈칸", Wire.unescape("a+b") == "a b")
    }

    private fun http() {
        println("Http — 요청 읽기와 답 만들기")

        val r = Http.parse(listOf("GET /?k=ABC123 HTTP/1.1", "Host: 192.168.0.12:8723", "Content-Length: 12"))
        ok("요청을 읽습니다", r != null)
        ok("방법", r!!.method == "GET", r.method)
        ok("길", r.path == "/", r.path)
        ok("주소의 열쇠", r.key() == "ABC123", r.key())
        ok("머리글은 소문자로 모읍니다", r.headers["host"] == "192.168.0.12:8723")
        ok("몸통 길이", r.contentLength == 12, r.contentLength)

        val h = Http.parse(listOf("POST /e HTTP/1.1", "X-Glim-Key: ZZZ"))
        ok("머리글의 열쇠", h!!.key() == "ZZZ", h.key())

        ok("빈 요청은 거릅니다", Http.parse(emptyList()) == null)
        ok("모양이 아니면 거릅니다", Http.parse(listOf("GARBAGE")) == null)
        ok("모르는 방법은 거릅니다", Http.parse(listOf("DELETE / HTTP/1.1")) == null)
        ok("아주 긴 주소는 거릅니다", Http.parse(listOf("GET /" + "a".repeat(3000) + " HTTP/1.1")) == null)

        val q = Http.params("a=1&b=%ED%95%9C&c&=x")
        ok("물음표 뒤 읽기", q["a"] == "1" && q["b"] == "한" && q["c"] == "", q)

        val res = String(Http.text(404, "없습니다"), Charsets.UTF_8)
        ok("상태 줄", res.startsWith("HTTP/1.1 404 Not Found"), res.lineSequence().first())
        ok("길이 머리글", res.contains("Content-Length: " + "없습니다".toByteArray(Charsets.UTF_8).size))
        ok("저장하지 않게", res.contains("Cache-Control: no-store"))
        ok("종류 추측 막기", res.contains("X-Content-Type-Options: nosniff"))
        ok("몸통이 뒤에", res.endsWith("없습니다"))

        ok("꺾쇠 감싸기", Http.esc("<a href=\"x\">&") == "&lt;a href=&quot;x&quot;&gt;&amp;", Http.esc("<a href=\"x\">&"))
    }

    private fun pairing() {
        println("Pairing — 짝짓기 열쇠")

        val k = Pairing.newKey(java.util.Random(7))
        ok("길이", k.length == Pairing.LENGTH, k)
        ok("헷갈리는 글자를 안 씁니다", k.all { it in Pairing.ALPHABET }, k)
        ok("0 과 O, 1 과 l 이 없습니다", Pairing.ALPHABET.none { it in "0O1Il" })

        // 같은 씨앗이면 같은 값 → 섞는 게 실제로 도는지 봅니다
        ok("씨앗이 같으면 같습니다", Pairing.newKey(java.util.Random(7)) == k)
        ok("씨앗이 다르면 다릅니다", Pairing.newKey(java.util.Random(8)) != k)

        ok("맞는 열쇠", Pairing.matches(k, k))
        ok("틀린 열쇠", !Pairing.matches(k, "AAAAAAAA"))
        ok("짧은 열쇠", !Pairing.matches(k, k.dropLast(1)))
        ok("긴 열쇠", !Pairing.matches(k, k + "A"))
        ok("없는 열쇠", !Pairing.matches(k, null))
        ok("빈 기대값은 늘 거절", !Pairing.matches("", ""))

        ok("주소", Pairing.url("192.168.0.12", 8723, "ABCD2345") == "http://192.168.0.12:8723/?k=ABCD2345",
            Pairing.url("192.168.0.12", 8723, "ABCD2345"))
        ok("받아 적는 모양", Pairing.pretty("ABCD2345") == "ABCD-2345", Pairing.pretty("ABCD2345"))
    }

    private fun net() {
        println("Net — 휴대폰이 찾아올 주소 고르기")

        ok("Wi-Fi 를 고릅니다", Net.pick(listOf(
            Net.Addr("lo", "127.0.0.1", loopback = true),
            Net.Addr("dummy0", "10.9.9.9"),
            Net.Addr("wlan0", "192.168.0.12"),
        )) == "192.168.0.12")

        ok("집 안 대역이 먼저", Net.pick(listOf(
            Net.Addr("wlan0", "203.0.113.5"),
            Net.Addr("eth0", "192.168.1.7"),
        )) == "192.168.1.7")

        ok("꺼진 자리는 뺍니다", Net.pick(listOf(
            Net.Addr("wlan0", "192.168.0.12", up = false),
            Net.Addr("eth0", "10.0.0.5"),
        )) == "10.0.0.5")

        ok("스스로 붙인 주소는 뺍니다", Net.pick(listOf(Net.Addr("wlan0", "169.254.3.4"))) == null)
        ok("IPv6 는 뺍니다", Net.pick(listOf(Net.Addr("wlan0", "fe80::1"))) == null)
        ok("쓸 게 없으면 null", Net.pick(emptyList()) == null)

        ok("IPv4 판별", Net.isV4("1.2.3.4") && !Net.isV4("1.2.3") && !Net.isV4("300.1.1.1") && !Net.isV4("a.b.c.d"))
        ok("집 안 대역", Net.isPrivate("10.1.1.1") && Net.isPrivate("192.168.5.5") && Net.isPrivate("172.20.1.1"))
        ok("172.32 는 집 안이 아닙니다", !Net.isPrivate("172.32.1.1"))
        ok("공인 주소", !Net.isPrivate("8.8.8.8"))
    }

    private fun qr() {
        println("Qr — 짝짓기 QR")

        val url = Pairing.url("192.168.0.12", 8723, "ABCD2345")
        val m = Qr.make(url)
        val v = Qr.version(url)
        ok("크기가 4v+17", m.size == v * 4 + 17, m.size)
        ok("가로세로가 같습니다", m.all { it.size == m.size })

        // 찾기 무늬 세 개
        var good = true
        val n = m.size
        for ((r0, c0) in listOf(0 to 0, 0 to n - 7, n - 7 to 0)) {
            for (r in 0 until 7) for (c in 0 until 7) {
                val want = (r == 0 || r == 6 || c == 0 || c == 6) || (r in 2..4 && c in 2..4)
                if (m[r0 + r][c0 + c] != want) good = false
            }
        }
        ok("찾기 무늬 세 개", good)
        ok("늘 검은 칸", m[n - 8][8])

        var timing = true
        for (i in 8 until n - 8) if (m[6][i] != (i % 2 == 0) || m[i][6] != (i % 2 == 0)) timing = false
        ok("시간 무늬", timing)

        ok("짧은 글은 버전 1", Qr.version("A") == 1, Qr.version("A"))
        ok("한글은 글자당 세 바이트", Qr.version("가".repeat(50)) > Qr.version("a".repeat(50)))
        ok("너무 길면 알려 줍니다", try { Qr.make("x".repeat(5000)); false } catch (e: Exception) { true })

        // 덮개를 지정하면 그것만 씁니다 → 같은 글이라도 모눈이 달라집니다
        ok("덮개를 지정할 수 있습니다",
            !Qr.make(url, 0).contentDeepEquals(Qr.make(url, 1)))
    }
}
