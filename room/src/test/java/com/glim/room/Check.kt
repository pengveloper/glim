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
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
