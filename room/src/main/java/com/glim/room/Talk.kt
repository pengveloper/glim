package com.glim.room

import com.glim.kit.Json

/**
 * 대화방 서버와 주고받는 글. 방과 맥락은 서버가 쥐고, 안경은 말을 보내고 흘러오는 답을 띄우기만 합니다.
 *
 * 보내는 글: 사용자 지정 에이전트 규격 그대로 {message_id, agent_id, user_id, message:[…], metadata}
 * 받는 글:   "event:message\ndata:{type:'answer', answer_stream, is_finish, glim:{room}}" 이 이어집니다.
 */
object Talk {

    const val DEFAULT_BASE = "https://glim-rooms.jason-jang-ko.workers.dev"

    fun ask(id: String, user: String, text: String, image: String? = null, now: String = ""): String {
        val msg = ArrayList<Map<String, Any?>>()
        msg.add(mapOf("role" to "user", "type" to "text", "text" to text, "image_url" to null))
        if (image != null) msg.add(mapOf("role" to "user", "type" to "image", "text" to "", "image_url" to image))
        return Json.write(mapOf("message_id" to id, "agent_id" to "glim-apk", "user_id" to user, "message" to msg,
            "metadata" to mapOf("language" to "ko-KR", "current_time" to now)))
    }

    /** 흘러온 한 조각에서 알아낸 것. */
    data class Bit(val text: String = "", val photo: Boolean = false, val done: Boolean = false, val room: String = "")

    /** "data:{…}" 한 줄을 읽습니다. 그 밖의 줄(event:, 살아 있다는 표시)은 빈 것. */
    fun line(raw: String): Bit {
        val l = raw.trim()
        if (!l.startsWith("data:")) return Bit()
        val o = Json.obj(l.substring(5).trim()) ?: return Bit()
        val type = Json.str(o, "type")
        val photo = type == "tool_call" && Json.str(o, "tool_call.command") == "take_photo"
        val text = if (type == "answer") Json.str(o, "answer_stream") else ""
        return Bit(text, photo, Json.at(o, "is_finish") == true, Json.str(o, "glim.room"))
    }

    /** 흘러온 조각들을 모읍니다. */
    class Reply {
        val text = StringBuilder()
        var photo = false
        var room = ""
        var done = false
        fun feed(raw: String): Boolean {
            val b = line(raw)
            if (b.text.isNotEmpty()) text.append(b.text)
            if (b.photo) photo = true
            if (b.room.isNotEmpty()) room = b.room
            if (b.done) done = true
            return b.text.isNotEmpty()
        }
    }

    data class Pair(val id: String, val code: String, val poll: String, val minutes: Int)

    fun pairStart(body: String?): Pair? {
        val o = Json.obj(body) ?: return null
        val code = Json.str(o, "code")
        if (!Regex("\\d{6}").matches(code)) return null
        return Pair(Json.str(o, "id"), code, Json.str(o, "poll"), ((Json.at(o, "minutes") as? Number)?.toInt() ?: 10))
    }

    /** @return 받은 열쇠, 기다리면 "", 끝났으면 null. */
    fun pairPoll(body: String?): String? {
        val o = Json.obj(body) ?: return ""
        return when (Json.str(o, "state")) {
            "ready" -> Json.str(o, "key").takeIf { it.startsWith("gla_") }
            "wait" -> ""
            else -> null
        }
    }

    fun spaced(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code

    /** 주소를 고쳐 씁니다. 끝의 빗금을 떼고 https 만 받습니다. */
    fun base(s: String?): String? {
        val t = s.orEmpty().trim().trimEnd('/')
        return if (Regex("https://[A-Za-z0-9.-]+(:\\d+)?").matches(t)) t else null
    }
}
