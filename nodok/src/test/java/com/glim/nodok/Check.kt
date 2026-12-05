package com.glim.nodok

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Ask · 묻고 답하는 약속")
        val r = Ask.head(listOf("POST /ask?k=ABC234&t=120 HTTP/1.1", "Host: 192.168.0.9:8725", "Content-Length: 31", "User-Agent: curl/8"))
        ok("요청을 읽는다", r != null && r.method == "POST" && r.path == "/ask" && r.length == 31, r)
        same("열쇠", r!!.query["k"], "ABC234")
        same("기다릴 시간", Ask.wait(r), 120)
        same("안 주면 일 분", Ask.wait(Ask.head(listOf("GET /ask?k=x HTTP/1.1"))!!), 60)
        same("너무 길게는 안 기다린다", Ask.wait(Ask.head(listOf("GET /ask?t=99999 HTTP/1.1"))!!), 600)
        ok("이상한 요청은 받지 않는다", Ask.head(listOf("DELETE /ask HTTP/1.1")) == null && Ask.head(emptyList()) == null && Ask.head(listOf("GET")) == null)
        ok("본문 길이에 한도", Ask.head(listOf("POST /ask HTTP/1.1", "content-length: 99999999"))!!.length == Ask.BODY_MAX)

        same("주소 속 한글", Ask.decode("%EB%B0%B0%ED%8F%AC%ED%95%A0%EA%B9%8C%EC%9A%94%3F"), "배포할까요?")
        same("더하기는 빈칸", Ask.decode("a+b"), "a b")
        same("깨진 퍼센트는 그대로", Ask.decode("100%"), "100%")
        same("섞인 것", Ask.decode("%EA%B0%80+b%zz"), "가 b%zz")

        val g = Ask.head(listOf("GET /ask?k=ABC234&q=%EC%98%AC%EB%A6%B4%EA%B9%8C%EC%9A%94 HTTP/1.1"))!!
        same("주소로 온 물음", Ask.question(g, ""), "올릴까요")
        same("본문으로 온 물음", Ask.question(r, "  운영 서버에\n올릴까요?  "), "운영 서버에 올릴까요?")
        same("주소의 것이 먼저", Ask.question(g, "다른 것"), "올릴까요")
        ok("빈 물음은 없다", Ask.question(r, "   ") == null)
        ok("긴 물음은 자른다", Ask.question(r, "가".repeat(500))!!.length == Ask.TEXT_MAX)

        ok("열쇠가 맞는다", Ask.matches("ABC234", "ABC234") && Ask.matches("ABC234", "abc234"))
        ok("틀리면 아니다", !Ask.matches("ABC234", "ABC235") && !Ask.matches("ABC234", "ABC23") && !Ask.matches("ABC234", null) && !Ask.matches("", ""))
        var i = 0
        val k = Ask.key { i++ % it }
        ok("열쇠는 여섯 자, 헷갈리는 글자 없이", k.length == 6 && k.none { it in "0O1IL" }, k)

        same("답 낱말", listOf(true, false, null).map { Ask.word(it) }, listOf("yes", "no", "timeout"))
        val resp = String(Ask.response(200, "yes"), Charsets.UTF_8)
        ok("답의 꼴", resp.startsWith("HTTP/1.1 200 OK\r\n") && resp.endsWith("\r\n\r\nyes\n") && resp.contains("Content-Length: 4"), resp)
        ok("기다리다 끝난 답", String(Ask.response(408, "timeout")).startsWith("HTTP/1.1 408 Request Timeout"))
        same("주소", Ask.url("192.168.0.21", "ABC234"), "http://192.168.0.21:8725/ask?k=ABC234")
        same("지난 답 줄", listOf(true, false, null).map { Ask.line("올릴까요", it).take(1) }, listOf("✓", "✗", "·"))

        // 문 자체도 돌려 봅니다: 물으면 기다리고, 답하면 돌아옵니다.
        val p = Door.Pending("될까요", "pc")
        Thread { Thread.sleep(60); p.answer(true) }.start()
        same("답이 오면 깨어난다", p.await(5), true)
        same("답이 없으면 null", Door.Pending("x", "pc").await(0), null)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
