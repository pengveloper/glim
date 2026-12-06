package com.glim.room

import com.glim.kit.Checks
import com.glim.kit.Json

object Check : Checks() {
    fun run(): Int {
        start()
        part("Talk · 보내는 글")
        val a = Json.obj(Talk.ask("m1", "dev1", "렌터카 보험은?", null, "2026-12-06 12:00:00"))
        same("규격", listOf(Json.str(a, "message_id"), Json.str(a, "user_id"), Json.str(a, "agent_id")), listOf("m1", "dev1", "glim-apk"))
        same("물음", Json.list(a, "message").size to Json.str(Json.list(a, "message")[0], "text"), 1 to "렌터카 보험은?")
        val p = Json.obj(Talk.ask("m2", "d", "이게 뭐야", "data:image/jpeg;base64,AAA"))
        same("사진", Json.str(Json.list(p, "message")[1], "image_url"), "data:image/jpeg;base64,AAA")
        ok("따옴표가 깨지지 않는다", Json.obj(Talk.ask("m", "d", "\"따옴표\"\n줄")) != null)

        part("Talk · 받는 글")
        same("event 줄은 빈 것", Talk.line("event:message"), Talk.Bit())
        same("살아 있다는 표시", Talk.line(": keepalive"), Talk.Bit())
        same("답 조각", Talk.line("data:{\"role\":\"agent\",\"type\":\"answer\",\"answer_stream\":\"네\",\"is_finish\":false}").text, "네")
        val end = Talk.line("data:{\"type\":\"answer\",\"answer_stream\":\"\",\"is_finish\":true,\"glim\":{\"room\":\"제주 여행\"}}")
        same("끝과 방 이름", end.done to end.room, true to "제주 여행")
        same("사진 부탁", Talk.line("data:{\"type\":\"tool_call\",\"tool_call\":{\"command\":\"take_photo\"},\"is_finish\":false}").photo, true)
        same("깨진 줄", Talk.line("data:{oops"), Talk.Bit())
        val r = Talk.Reply()
        for (l in listOf(": ok", "event:message", "data:{\"type\":\"answer\",\"answer_stream\":\"제주 방에서 \"}", "", "event:message",
            "data:{\"type\":\"answer\",\"answer_stream\":\"이어 갑니다.\"}", "data:{\"type\":\"answer\",\"answer_stream\":\"\",\"is_finish\":true,\"glim\":{\"room\":\"제주\"}}"))
            r.feed(l)
        same("모은 답", listOf(r.text.toString(), r.room, r.done.toString(), r.photo.toString()), listOf("제주 방에서 이어 갑니다.", "제주", "true", "false"))

        part("Talk · 짝짓기 · 주소")
        same("숫자 받기", Talk.pairStart("{\"id\":\"abc\",\"code\":\"123456\",\"poll\":\"glq_x\",\"minutes\":10}"), Talk.Pair("abc", "123456", "glq_x", 10))
        same("숫자가 아니면", Talk.pairStart("{\"code\":\"12a\"}"), null)
        same("기다림", Talk.pairPoll("{\"state\":\"wait\"}"), "")
        same("열쇠", Talk.pairPoll("{\"state\":\"ready\",\"key\":\"gla_k\"}"), "gla_k")
        same("이상한 열쇠", Talk.pairPoll("{\"state\":\"ready\",\"key\":\"x\"}"), null)
        same("끝남", Talk.pairPoll("{\"state\":\"gone\"}"), null)
        same("못 읽으면 다시 기다림", Talk.pairPoll("oops"), "")
        same("띄어 보이기", Talk.spaced("123456"), "123 456")
        same("주소 다듬기", Talk.base(" https://a.workers.dev/ "), "https://a.workers.dev")
        same("http 는 받지 않는다", Talk.base("http://a.dev"), null)
        same("기본 주소는 맞는 꼴", Talk.base(Talk.DEFAULT_BASE), Talk.DEFAULT_BASE)
        part("Talk · 방 목록 · 최근 대화")
        val rs = Talk.rooms("{\"rooms\":[{\"id\":\"a\",\"title\":\"제주 여행\",\"n\":12,\"pinned\":1},{\"id\":\"b\",\"title\":\"코딩\",\"n\":3,\"pinned\":0},{\"id\":\"\",\"title\":\"x\"}],\"current\":\"b\"}")!!
        same("방 목록", rs.list.map { it.title to it.pinned }, listOf("제주 여행" to true, "코딩" to false))
        same("지금 방", rs.current, "b")
        same("못 읽으면", Talk.rooms("oops"), null)
        val rc = Talk.recent("{\"room\":{\"title\":\"제주\",\"summary\":\"3월\"},\"turns\":[{\"role\":\"user\",\"text\":\"보험은?\"},{\"role\":\"agent\",\"text\":\"자차요\"},{\"role\":\"agent\",\"text\":\" \"}]}")!!
        same("최근 대화", rc.lines, listOf(Talk.Line(true, "보험은?"), Talk.Line(false, "자차요")))
        same("빈 방", Talk.recent("{\"room\":null,\"turns\":[]}")!!.lines.size, 0)
        same("방 바꾸는 말", Talk.switchTo("제주 여행"), "제주 여행 방으로")

        part("Talk · 다시 보내기")
        same("닿지 못하면 1.5초 뒤", Talk.retryAfter(0, -1, false), 1500L)
        same("두 번째는 4초 뒤", Talk.retryAfter(1, 503, false), 4000L)
        same("세 번째는 없음", Talk.retryAfter(2, -1, false), null)
        same("답이 조금이라도 왔으면 다시 묻지 않는다", Talk.retryAfter(0, -1, true), null)
        same("열쇠 문제는 다시 보내지 않는다", Talk.retryAfter(0, 401, false), null)
        same("한도 초과는 다시", Talk.retryAfter(0, 429, false), 1500L)
        ok("실패를 말로", Talk.failSay(-1).contains("연결") && Talk.failSay(502).contains("서버") && Talk.failSay(418).contains("418"))
        part("Talk · 받아 적기 · 짝짓기 주소 · 쓰는 법")
        same("받아 적은 글", Talk.heard("{\"text\":\"제주 날씨 어때\"}"), "제주 날씨 어때")
        same("빈 말도 글", Talk.heard("{\"text\":\"\"}"), "")
        same("실패 까닭은 서버 말", Talk.hearFail(400, "{\"error\":\"모델이 받아 적기를 하지 않습니다\"}"), "모델이 받아 적기를 하지 않습니다")
        same("닿지 못함", Talk.hearFail(-1, null), "받아 적기 서버에 닿지 못했습니다")
        same("짝짓기 주소", Talk.pairLink("https://a.dev", "123456"), "https://a.dev/#pair=123456")
        ok("QR 에 들어간다", Qr.make(Talk.pairLink(Talk.DEFAULT_BASE, "123456")).size in 21..61)
        same("쓰는 법 네 쪽", Talk.INTRO.size, 4)
        ok("Hi Rokid 와 다르다고 알린다", Talk.INTRO[0].second.contains("Hi Rokid"))
        part("Talk · 받은 편지함 · 사진 줄이기")
        val bx = Talk.inbox("{\"items\":[{\"id\":\"ab12cd34\",\"kind\":\"photo\",\"why\":\"배선 찍어 주세요\",\"from\":\"Claude\"},{\"id\":\"x\",\"kind\":\"weird\"},{\"id\":\"n1\",\"kind\":\"note\",\"text\":\"끝났습니다\",\"from\":\"\"}]}")
        same("부탁 두 개만", bx?.map { it.kind }, listOf("photo", "note"))
        same("부탁 내용", bx?.get(0)?.why, "배선 찍어 주세요")
        same("보낸 곳", bx?.map { Talk.fromName(it) }, listOf("Claude", "밖에서"))
        same("빈 편지함", Talk.inbox("{\"items\":[]}"), emptyList<Talk.Box>())
        same("이상한 답", Talk.inbox("{\"error\":\"x\"}"), null)
        same("작은 사진은 그대로", Talk.sample(1280, 960), 1)
        same("큰 사진은 줄인다", Talk.sample(4032, 3024), 2)
        same("아주 큰 사진", Talk.sample(8000, 6000), 4)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
