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

    fun ask(id: String, user: String, text: String, image: String? = null, now: String = "", frames: List<String> = emptyList()): String {
        val msg = ArrayList<Map<String, Any?>>()
        msg.add(mapOf("role" to "user", "type" to "text", "text" to text, "image_url" to null))
        if (image != null) msg.add(mapOf("role" to "user", "type" to "image", "text" to "", "image_url" to image))
        for (f in frames.take(CLIP_MAX)) msg.add(mapOf("role" to "user", "type" to "image", "text" to "", "image_url" to f))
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

    const val PAIR_HOW = "휴대폰 이음을 열면 이 숫자와 단추가 저절로 뜹니다. 숫자가 같으면 누르기만 하면 끝."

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

    // ---- 영상으로 묻기 · 들은 것 묻기 ----
    const val CLIP_SECS = 8
    const val CLIP_MAX = 8
    const val CLIP_SIDE = 640
    const val CLIP_DEFAULT = "영상에서 무슨 일이 일어나고 있는지 짧게 알려 줘"
    const val EAR_SECS = 15
    const val EAR_DEFAULT = "방금 들린 것이 무엇인지 짧게 알려 줘. 외국어면 한국어로 옮겨 주고, 노래 가사 같으면 어떤 노래인지 짐작해 줘"

    /** 영상으로 묻기: 사진 여러 장이 이어진 장면이라는 것을 앞에 밝혀 둡니다. */
    fun clipAsk(n: Int, said: String): String =
        "[안경 카메라로 ${n}초 동안 1초마다 찍은 사진 ${n}장입니다. 순서대로 이어진 장면으로 보세요.]\n" + said.trim().ifEmpty { CLIP_DEFAULT }

    /** 들은 것 묻기: 받아 적은 소리와(휴대폰 소리 자막이 있으면 그것도) 물음을 함께 보냅니다. */
    fun earAsk(secs: Int, heard: String, live: List<String>, q: String): String {
        val b = StringBuilder()
        b.append("[방금 안경 마이크로 ${secs}초 동안 들은 소리를 받아 적은 글]\n")
        b.append(heard.trim().ifEmpty { "(말소리를 알아듣지 못함 — 음악만 있었거나 소리가 작았을 수 있음)" })
        if (live.isNotEmpty()) b.append("\n[같은 때 휴대폰에서 난 소리의 자막]\n").append(live.takeLast(6).joinToString("\n"))
        b.append("\n[물음] ").append(q.trim().ifEmpty { EAR_DEFAULT })
        return b.toString()
    }

    /** 렌즈에서 읽는 설명서. 제목과 본문(쪽은 렌즈 크기에 맞춰 나뉩니다). */
    val GUIDE = listOf(
        "손짓" to "톡: 말하기·고르기\n앞으로 쓸기: 다음, 처음 화면에선 보고 묻기\n뒤로 쓸기: 앞, 처음 화면·듣는 중에는 메뉴\n뒤로 가기: 닫기·그만\n\n톡톡(두 번 톡): 길게 누르기 대신 — 메뉴 열기\n\n로키드 패드는 길게 누르면 안경 비서가 열려서, 이음 메뉴는 뒤로 쓸기나 톡톡으로 엽니다. 쓸려고 손을 댔다가 골라지면 메뉴 › 손짓 확인에서 들어오는 신호를 보고 알려 주세요.",
        "그냥 묻기" to "앱을 열면 띵 소리와 함께 듣습니다. 말이 멈추면 저절로 보내고, 다 말했으면 톡 해도 됩니다. 답은 렌즈에 뜨면서 소리로 읽어 줍니다. 다 읽은 뒤에도 잠깐 더 들으니 이어서 물으면 됩니다.\n\n\"새 방 제주 여행\", \"여행 방으로\", \"기억해 둬 …\"처럼 말로 방을 다룹니다.",
        "보고 묻기" to "궁금한 것을 바라보고 앞으로 쓸면 한 장 찍습니다. 이어서 \"이거 뭐야?\", \"영어로 읽어 줘\", \"얼마쯤 해?\"처럼 물으세요. 말이 없으면 \"이게 뭐야\"로 묻습니다.",
        "영상으로 묻기" to "메뉴 › 영상으로 묻기. 8초 동안 1초마다 한 장씩 찍으면서 그동안 하는 말도 듣습니다. 보여 주면서 \"지금 뭐 하는 거야?\", \"이거 어떻게 조립해?\"처럼 물으세요. 톡 하면 일찍 끝내고 묻습니다. 말이 없으면 무슨 장면인지 알려 줍니다.",
        "들은 것 묻기" to "메뉴 › 들은 것 묻기. 안경 마이크로 최대 15초 동안 주변 소리(틀어 둔 영상, 안내 방송, 옆 사람 말)를 듣고 받아 적습니다. 톡 하면 일찍 끝냅니다. 그다음 \"방금 뭐라고 했어?\", \"이 노래 뭐야?\"처럼 물으세요.\n\n가사 없는 음악은 곡을 알아내기 어렵습니다. 휴대폰 소리 자막이 켜져 있으면 그 자막도 함께 봅니다.",
        "보면서 번역" to "메뉴 › 보면서 번역. 카메라가 켜진 채로, 고개를 멈출 때마다 보이는 글자(간판, 메뉴판, 화면 자막)를 한국어로 옮겨 띄웁니다. 같은 장면은 다시 읽지 않습니다.\n톡: 멈춤·이어서 · 앞으로 쓸기: 다시 읽기 · 뒤로: 닫기",
        "휴대폰 소리 자막" to "휴대폰에서 트는 영상·통화 소리를 몇 초씩 받아 적어 한국어 자막으로 띄웁니다.\n\n처음 한 번\n휴대폰에 HUD 커넥터 앱을 깝니다. 이음 웹사이트 › 안경 화면의 \"glim-relay.apk 받기\"를 누르고 휴대폰에서 바로 설치합니다(안경 앱과 달리 Hi Rokid 를 거치지 않습니다).\n\n쓸 때마다\n1) 휴대폰 이음 웹사이트 › 첫 화면 위 안경 한 줄 › \"휴대폰 소리 → 안경 자막\"\n2) 들리는 말을 고르고 \"휴대폰 소리 번역 켜기\"\n3) HUD 커넥터가 열리면 마이크 허용, \"화면 녹화·전송\" 창에서 전체 화면을 고르고 시작\n4) 휴대폰에서 영상을 틉니다\n5) 안경: 메뉴 › 휴대폰 소리 자막\n\n잘 안 되면\nHUD 커넥터 화면에 \"N토막 보냄\"이 늘지 않으면 소리가 안 들어오는 것입니다. 유튜브 앱 대신 Chrome 에서 틀어 보세요. 넷플릭스처럼 소리를 막는 앱도 있습니다. 끌 때는 휴대폰 알림의 끄기.",
        "마이크 맞추기" to "말해도 빈 글로 받아 적히면 메뉴 › 설정 › 마이크 맞추기. \"하나, 둘, 셋…\" 천천히 세는 동안 여덟 가지 방법을 들어 보고 가장 또렷한 것을 골라 둡니다. 결과 화면에서 길게 누르면 처음 값으로 돌아갑니다.",
        "문제가 생기면" to "메뉴 › 점검 › 전체 점검으로 서버·모델·스피커·마이크·카메라를 한 번에 봅니다. 결과는 휴대폰 이음 › 안경 화면의 기록에도 남습니다. 기록 복사로 붙여 보내 주면 원인을 찾기 쉽습니다.\n\n렌즈에 다시 숫자가 뜨면 휴대폰에서 연결이 끊긴 것이니 다시 이어 주세요.",
    )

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
