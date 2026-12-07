package com.glim.room

import com.glim.kit.Json

/**
 * 이음 서버(대화방 서버)와 주고받는 글. 방과 맥락은 서버가 쥐고, 안경은 말을 보내고 흘러오는 답을 띄우기만 합니다.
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

    // ---- 방 목록 · 최근 대화 ----

    data class Room(val id: String, val title: String, val n: Int, val pinned: Boolean)
    data class Rooms(val list: List<Room>, val current: String)

    fun rooms(body: String?): Rooms? {
        val o = Json.obj(body) ?: return null
        val list = Json.list(o, "rooms").mapNotNull { r ->
            val id = Json.str(r, "id"); val title = Json.str(r, "title")
            if (id.isEmpty() || title.isEmpty()) null
            else Room(id, title, (Json.at(r, "n") as? Number)?.toInt() ?: 0, (Json.at(r, "pinned") as? Number)?.toInt() == 1)
        }
        return Rooms(list, Json.str(o, "current"))
    }

    data class Line(val me: Boolean, val text: String)
    data class Recent(val title: String, val summary: String, val lines: List<Line>)

    fun recent(body: String?): Recent? {
        val o = Json.obj(body) ?: return null
        val title = Json.str(o, "room.title")
        val lines = Json.list(o, "turns").mapNotNull { t -> Json.str(t, "text").takeIf { it.isNotBlank() }?.let { Line(Json.str(t, "role") == "user", it) } }
        return Recent(title, Json.str(o, "room.summary"), lines)
    }

    /** 방을 고르면 이 말을 보냅니다. 서버가 같은 길로 방을 바꿉니다. */
    fun switchTo(title: String) = "$title 방으로"

    // ---- 다시 보내기 ----

    /**
     * 실패했을 때 다시 보낼지와 얼마 뒤에 보낼지. 같은 물음 번호로 보내므로 서버는 두 번 적지 않습니다.
     * @param status 0 이하는 닿지 못한 것. @param got 답이 이미 조금이라도 왔는지.
     */
    fun retryAfter(attempt: Int, status: Int, got: Boolean): Long? {
        if (got || attempt >= 2) return null
        val worth = status <= 0 || status == 429 || status in 500..599
        return if (worth) longArrayOf(1500L, 4000L)[attempt] else null
    }

    /** 실패를 사람 말로. */
    fun failSay(status: Int): String = when {
        status <= 0 -> "서버에 닿지 못했습니다. 와이파이나 휴대폰 연결을 확인해 주세요"
        status == 429 -> "잠시 너무 많이 물었습니다. 조금 뒤에 다시 해 주세요"
        status in 500..599 -> "서버가 잠시 답하지 못했습니다"
        status == 400 -> "말을 알아듣지 못했습니다"
        else -> "답을 받지 못했습니다 ($status)"
    }

    /** 휴대폰으로 찍으면 연결 화면이 열리고 숫자가 채워지는 주소. */
    fun pairLink(base: String, code: String) = "$base/#pair=$code"

    /** 짝짓기 화면 설명. QR 옆 좁은 자리에 들어갑니다. */
    /**
     * 연결이 안 될 때 그 까닭을 사람 말로. 예외의 이름(원인까지)과 글로만 판단합니다.
     * @param chain 예외와 그 원인들의 (클래스 이름, 글) 목록.
     */
    fun netWhy(chain: List<kotlin.Pair<String, String>>): String {
        val names = chain.joinToString(" ") { it.first }
        val msgs = chain.joinToString(" ") { it.second }.lowercase()
        return when {
            "UnknownHost" in names -> "주소를 찾지 못함 · 인터넷이 끊겼거나 DNS가 막힘"
            "CertPathValidator" in names || "Certificate" in names || "not yet valid" in msgs || "expired" in msgs -> "보안 인증서 확인 실패 · 안경 날짜·시간이 틀렸을 수 있음"
            "SSL" in names || "ssl" in msgs || "handshake" in msgs -> "보안 연결 실패 · 안경 날짜·시간이나 네트워크를 확인"
            "SocketTimeout" in names || "timed out" in msgs || "timeout" in msgs -> "응답 시간 초과 · 연결이 막혔거나 아주 느림"
            "Cleartext" in names || "cleartext" in msgs -> "암호화되지 않은 연결이 막힘"
            "ConnectException" in names || "NoRouteToHost" in names || "ENETUNREACH" in msgs || "network is unreachable" in msgs -> "연결할 수 없음 · 인터넷에 이어져 있지 않음"
            "SecurityException" in names || "permission" in msgs -> "앱의 인터넷 사용이 막혀 있음"
            chain.isEmpty() -> "알 수 없는 오류"
            else -> chain.first().first.take(30) + (chain.first().second.takeIf { it.isNotBlank() }?.let { " · " + it.take(30) } ?: "")
        }
    }

    /** 안경 시각이 그럴듯한지(인증서 확인에 필요). 연도가 너무 이르면 틀린 것입니다. */
    fun clockOk(year: Int) = year >= 2026

    const val PAIR_HOW = "휴대폰 이음 첫 화면 맨 위에 이 숫자와 단추가 저절로 뜹니다. 숫자가 같으면 누르기만 하면 끝. 타자는 필요 없습니다. 오른쪽 QR을 휴대폰 카메라로 찍어도 됩니다."

    /** 처음 여는 사람에게 보여 줄 세 쪽. */
    val INTRO = listOf(
        Triple("이음은 앱입니다", "앱 목록에서 '이음'을 엽니다(\"Hi Rokid\" 비서와는 따로).\n열면 '띵' 소리와 함께 바로 듣습니다.\n다 말했으면 톡, 그만두려면 뒤로.", "톡 · 다음"),
        Triple("한 방에서 계속", "평소엔 '기본 대화' 한 방에서 이야기합니다.\n다른 방에서 한 이야기도 기억해 답합니다.\n예: \"내 안경 모델명이 뭐였지?\"", "톡 · 다음"),
        Triple("필요할 때만 방", "\"새 방 제주 여행\"으로 프로젝트 방을 열고\n\"기본 방으로\"로 돌아옵니다.\n방 정리는 휴대폰 이음에서 합니다.", "톡 · 다음"),
        Triple("보고 묻기", "궁금한 것을 바라보고 앞으로 쓸기.\n한 장 찍은 뒤 \"이거 뭐야?\"처럼 물으세요.\nClaude 의 사진 부탁도 렌즈에 뜹니다.", "톡 · 시작하기"),
    )

    /** 서버가 받아 적은 글. */
    fun heard(body: String?): String? = Json.obj(body)?.let { o -> (Json.at(o, "text") as? String) }
    fun hearFail(status: Int, body: String?): String = Json.str(Json.obj(body), "error").ifEmpty { if (status <= 0) "받아 적기 서버에 닿지 못했습니다" else "받아 적지 못했습니다 ($status)" }

    /** 밖(Claude 등)에서 온 부탁. kind: photo(사진 부탁) | note(렌즈에 띄울 글) */
    data class Box(val id: String, val kind: String, val why: String, val text: String, val from: String, val seconds: Int = 0)

    fun inbox(body: String?): List<Box>? {
        val o = Json.obj(body) ?: return null
        if (Json.at(o, "items") !is List<*>) return null
        return Json.list(o, "items").mapNotNull { r ->
            val id = Json.str(r, "id"); val kind = Json.str(r, "kind")
            if (id.isEmpty() || kind !in setOf("photo", "note", "video")) null
            else Box(id, kind, Json.str(r, "why"), Json.str(r, "text"), Json.str(r, "from"), ((Json.at(r, "seconds") as? Number)?.toInt() ?: 8).coerceIn(3, 15))
        }
    }

    /** 부탁한 곳 이름. 비었으면 '밖에서'. */
    fun fromName(b: Box) = b.from.ifBlank { "밖에서" }

    /** 찍고 묻기에서 아무 말 없이 끝나면 이 물음으로 보냅니다. */
    const val LOOK_DEFAULT = "이게 뭐야? 보이는 것을 짧게 알려 줘"

    /** 사진을 줄일 때 긴 변의 최대 길이(점). */
    const val PHOTO_SIDE = 1600

    /** 영상 부탁의 한 장 크기(긴 변)와 최대 장 수. 서버의 한도와 맞춥니다. */
    const val FRAME_SIDE = 960
    const val FRAMES_MAX = 15

    /** 영상 올리기 본문: {"frames":[base64…],"said":"…","every":1.0} */
    fun videoBody(frames: List<String>, said: String, every: Double): String =
        "{\"frames\":[" + frames.joinToString(",") { "\"" + it + "\"" } + "],\"said\":" + Json.quote(said) + ",\"every\":" + every + "}"

    /** 원래 크기에서 [PHOTO_SIDE] 안으로 줄이는 배율(2의 거듭제곱). */
    fun sample(w: Int, h: Int, side: Int = PHOTO_SIDE): Int {
        var n = 1
        while (maxOf(w, h) / (n * 2) >= side) n *= 2
        return n
    }

    /**
     * 흘러오는 답을 문장마다 읽어 주려고, [from] 뒤에서 끝난 문장들의 끝 자리를 찾습니다.
     * 끝난 문장이 없으면 [from] 을 그대로 돌려줍니다. 너무 짧은 토막(12자 미만)은 다음 문장과 붙여 읽습니다.
     */
    /** 글을 읽을 토막(문장)으로 나눕니다. 너무 짧은 문장은 다음 것과 붙입니다. */
    fun sentences(text: String, min: Int = 12): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            cur.append(c)
            val stop = c == '\n' || ((c == '.' || c == '!' || c == '?' || c == '。' || c == '…') && (i + 1 >= text.length || text[i + 1] == ' ' || text[i + 1] == '\n'))
            if (stop && cur.trim().length >= min) { out.add(cur.toString().trim()); cur.setLength(0) }
            i++
        }
        val rest = cur.toString().trim()
        if (rest.isNotEmpty()) { if (rest.length < min && out.isNotEmpty()) out[out.size - 1] = out.last() + " " + rest else out.add(rest) }
        return out.filter { it.isNotEmpty() }
    }

    fun sentenceEnd(text: String, from: Int, min: Int = 12): Int {
        var end = from
        var i = from
        while (i < text.length) {
            val c = text[i]
            val stop = c == '\n' || ((c == '.' || c == '!' || c == '?' || c == '。' || c == '…') && (i + 1 >= text.length || text[i + 1] == ' ' || text[i + 1] == '\n'))
            if (stop && i + 1 < text.length && i + 1 - end >= min) end = i + 1
            i++
        }
        return end
    }

    /** 안경에서 생긴 문제 기록: 앱 안에 잠깐 모아 두었다가 서버로 보냅니다. */
    data class Note(val kind: String, val text: String, val at: Long)

    fun notesJson(list: List<Note>, app: String): String =
        "{\"items\":[" + list.joinToString(",") { "{\"kind\":" + Json.quote(it.kind) + ",\"text\":" + Json.quote(it.text.take(1500)) + ",\"app\":" + Json.quote(app) + ",\"at\":" + it.at + "}" } + "]}"

    fun notesRead(s: String?): List<Note> = Json.list(Json.obj(s), "items").mapNotNull { o ->
        val t = Json.str(o, "text"); if (t.isEmpty()) null else Note(Json.str(o, "kind").ifEmpty { "error" }, t, (Json.at(o, "at") as? Number)?.toLong() ?: 0L)
    }

    /** 새 기록을 보태되 마지막 10개만, 같은 글이 잇달아 오면 하나만 남깁니다. */
    fun notesAdd(list: List<Note>, n: Note): List<Note> {
        if (list.lastOrNull()?.let { it.text == n.text && it.kind == n.kind } == true) return list
        return (list + n).takeLast(10)
    }

    /** 편지함 답에 실려 오는 최신 판 번호. */
    fun latestOf(body: String?): String = Json.str(Json.obj(body), "latest")

    /** a 가 b 보다 새 판인가. "0.10.0" > "0.9.1" */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        if (a.isBlank()) return false
        for (k in 0 until 3) { val p = x.getOrElse(k) { 0 }; val q = y.getOrElse(k) { 0 }; if (p != q) return p > q }
        return false
    }

    /** 앱을 닫아 둔 채 기다릴 때, 새로 온 부탁만 골라 알릴 글. 없으면 null. */
    fun waitNotice(items: List<Box>, seen: Set<String>): kotlin.Pair<String, String>? {
        val fresh = items.filter { it.id !in seen }
        val b = fresh.firstOrNull() ?: return null
        val title = when (b.kind) { "photo" -> "📷 ${fromName(b)}의 사진 부탁"; "video" -> "🎬 ${fromName(b)}의 영상 부탁"; else -> "✉ ${fromName(b)}에서 온 글" }
        val text = (if (b.kind == "note") b.text else b.why).take(120) + if (fresh.size > 1) " (외 ${fresh.size - 1}건)" else ""
        return title to text
    }

    /** 연결 점검 결과를 렌즈에 띄울 줄들로. 앞의 ✓ / ✗ / · 로 한눈에 봅니다. */
    /** 서버 목소리로 읽어 달라는 글. */
    fun sayBody(text: String): String = Json.write(mapOf("text" to text))

    /** @param voice 안경 목소리 상태 ("안경", "서버", "없음", "확인 전"). 비우면 줄을 넣지 않습니다. */
    fun checkLines(status: Int, body: String?, mic: Boolean, cam: Boolean, native: Boolean, ver: String, voice: String = ""): List<String> {
        val o = Json.obj(body)
        val out = ArrayList<String>()
        when {
            status <= 0 -> { out.add("✗ 서버에 닿지 못함 · 와이파이·휴대폰 연결 확인"); }
            status == 401 -> { out.add("✓ 서버"); out.add("✗ 안경 열쇠가 끊김 · 메뉴 › 다시 짝짓기") }
            status != 200 || o == null -> out.add("✗ 서버가 이상한 답 ($status)")
            else -> {
                out.add("✓ 서버 · 열쇠" + Json.str(o, "label").let { if (it.isNotEmpty()) " ($it)" else "" })
                val m = Json.at(o, "model") as? Map<*, *>
                val set = m?.get("set") == true
                val okm = m?.get("ok")
                out.add(when {
                    !set -> "✗ 모델 없음 · 휴대폰 설정 › 모델에서 넣기"
                    okm == false -> "✗ 모델 실패 · " + (m?.get("error") as? String ?: "").take(40)
                    okm == true -> "✓ 모델 " + (m?.get("name") as? String ?: "") + " · " + ((m?.get("ms") as? Number)?.toLong() ?: 0) / 100 / 10.0 + "초"
                    else -> "· 모델 " + (m?.get("name") as? String ?: "")
                })
                val hear = Json.at(o, "hear") == true
                out.add(if (native) "✓ 받아 적기 (안경)" else if (hear) "✓ 받아 적기 (서버)" else "✗ 받아 적기 없음 · OpenAI 모델이 필요")
                val say = Json.at(o, "say") == true
                when (voice) {
                    "" -> {}
                    "안경" -> out.add("✓ 읽어 주기 (안경 목소리)")
                    "서버", "없음" -> out.add(if (say) "✓ 읽어 주기 (서버 목소리)" else "✗ 읽어 주기 없음 · OpenAI 모델이 필요")
                    else -> out.add("· 읽어 주기 확인 전")
                }
                val lat = Json.str(o, "latest")
                val mine = ver.substringBefore(' ')
                out.add(if (lat.isNotEmpty() && newer(lat, mine)) "· 앱 $mine · 새 판 $lat 있음" else "✓ 앱 $mine (최신)")
            }
        }
        out.add(if (mic) "✓ 마이크" else "✗ 마이크 권한 없음")
        out.add(if (cam) "✓ 카메라" else "✗ 카메라 준비 안 됨")
        return out
    }
}

/** 짝짓기 시작 본문: 이 안경을 알아보는 값. */
fun Talk.devBody(dev: String): String = if (dev.isEmpty()) "{}" else "{\"dev\":" + Json.quote(dev) + "}"
