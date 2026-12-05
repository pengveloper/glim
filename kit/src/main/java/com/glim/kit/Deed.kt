package com.glim.kit

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 휴대폰에 시킬 일 하나 — 일정 넣기, 연락처 넣기, 와이파이 붙기, 알람, 길 찾기, 전화, 링크 열기, 글 복사.
 *
 * 안경이 포스터를 보고 "일정에 넣어줘" 를 들으면, 모델이 이 꼴의 JSON 하나를 냅니다.
 * 그것을 그대로 믿지 않습니다. 날짜가 달력에 있는 날인지, 주소가 http 로 시작하는지,
 * 와이파이 비밀번호가 길이에 맞는지 여기서 다시 봅니다. 안경은 사람에게 카드로 보여 주고
 * 끄덕임을 받은 다음에야 휴대폰에 보내고, 휴대폰도 받은 것을 같은 자로 한 번 더 잽니다.
 *
 * 할 수 없는 일은 일부러 넣지 않았습니다: 돈 보내기, 메시지 보내기, 전화 걸기(전화 앱만 엽니다).
 */
object Deed {

    enum class Kind(val key: String, val say: String) {
        EVENT("event", "일정"), CONTACT("contact", "연락처"), WIFI("wifi", "와이파이"), ALARM("alarm", "알람"), TIMER("timer", "타이머"),
        MAP("map", "길 찾기"), CALL("call", "전화"), LINK("link", "링크"), COPY("copy", "복사"),
    }

    data class One(val kind: Kind, val f: Map<String, String>) {
        operator fun get(k: String): String = f[k].orEmpty()
    }

    sealed interface Parsed {
        data class Ok(val deed: One) : Parsed
        /** 모델이 할 일을 못 정했거나, 정한 것이 말이 안 될 때. */
        data class No(val why: String) : Parsed
    }

    /** @param today "2026-12-06 (일) 15:40" 같은 지금. 포스터의 "이번 주 토요일" 을 풀려면 있어야 합니다. */
    fun system(today: String): String = """
너는 안경 카메라 사진과 그 사람이 한 말을 보고, 휴대폰이 할 일 하나를 정한다. 반드시 JSON 한 개로만 답하고 설명을 붙이지 않는다.
지금은 $today.
할 수 있는 일과 꼴:
{"do":"event","title":"…","start":"2026-12-14T19:00","end":"2026-12-14T21:00","place":"…"}  일정. 시각이 없으면 start 에 날짜만. 연도가 안 적혀 있으면 오늘 이후 가장 가까운 날
{"do":"contact","name":"…","phone":"…","email":"…","org":"…","role":"…"}  명함
{"do":"wifi","ssid":"…","pass":"…"}  와이파이 안내문
{"do":"alarm","time":"07:30","label":"…"}
{"do":"timer","seconds":300,"label":"…"}
{"do":"map","place":"…"}  가는 길. 가게 이름이나 주소
{"do":"call","phone":"…"}
{"do":"link","url":"https://…"}  적힌 주소나 QR
{"do":"copy","text":"…"}  보이는 글을 그대로 옮김
말이 없으면 사진에 가장 어울리는 일을 고른다(포스터는 event, 명함은 contact, 와이파이 안내는 wifi, 간판은 map).
사진에 보이는 글자만 쓰고 지어내지 않는다. 모르는 칸은 뺀다. 정할 수 없으면 {"do":"none","why":"한 줄 까닭"}.
""".trim()

    fun ask(said: String): String = if (said.isBlank()) "말은 없었다. 사진에 가장 어울리는 일을 정해 줘." else "한 말: \"${said.trim()}\""

    /** 카드를 보고 말로 고칠 때. 사진은 다시 보내지 않습니다. */
    fun fix(d: One, said: String): String = "앞서 정한 일: ${write(d)}\n고칠 말: \"${said.trim()}\"\n고친 JSON 하나만 답해."

    fun today(now: LocalDateTime): String =
        "%d-%02d-%02d (%s) %02d:%02d".format(now.year, now.monthValue, now.dayOfMonth, day(now.dayOfWeek), now.hour, now.minute)

    private fun day(d: DayOfWeek): String = "월화수목금토일"[d.value - 1].toString()

    // ---- 읽고 다시 재기 ----

    private val KINDS = Kind.values().associateBy { it.key } + mapOf(
        "calendar" to Kind.EVENT, "schedule" to Kind.EVENT, "일정" to Kind.EVENT, "연락처" to Kind.CONTACT, "card" to Kind.CONTACT,
        "와이파이" to Kind.WIFI, "알람" to Kind.ALARM, "타이머" to Kind.TIMER, "navigate" to Kind.MAP, "길" to Kind.MAP, "지도" to Kind.MAP,
        "dial" to Kind.CALL, "전화" to Kind.CALL, "url" to Kind.LINK, "open" to Kind.LINK, "링크" to Kind.LINK, "복사" to Kind.COPY, "text" to Kind.COPY,
    )

    private fun str(o: Map<String, Any?>, k: String): String = when (val v = o[k]) {
        is String -> v.trim()
        is Double -> if (v == Math.floor(v)) v.toLong().toString() else v.toString()
        else -> ""
    }

    /** "2026-12-14T19:00", "2026-12-14 19:00:00", "2026-12-14" 를 받습니다. 달력에 없는 날이면 null. */
    fun moment(s: String): Pair<LocalDate, LocalTime?>? {
        val m = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:[T ](\\d{1,2}):(\\d{2})(?::\\d{2})?)?").find(s.trim()) ?: return null
        return try {
            val date = LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            val time = if (m.groupValues[4].isEmpty()) null else LocalTime.of(m.groupValues[4].toInt(), m.groupValues[5].toInt())
            date to time
        } catch (e: Exception) { null }
    }

    private fun stamp(p: Pair<LocalDate, LocalTime?>): String =
        "%d-%02d-%02d".format(p.first.year, p.first.monthValue, p.first.dayOfMonth) + (p.second?.let { "T%02d:%02d".format(it.hour, it.minute) } ?: "")

    private fun phone(s: String): String = s.filter { it.isDigit() || it == '+' || it == '-' || it == ' ' }.trim().replace(Regex("\\s+"), " ")

    /** 주소의 머리. 틀린 주소면 빈 글. */
    fun host(url: String): String {
        val m = Regex("^https?://([^/?#\\s]+)", RegexOption.IGNORE_CASE).find(url.trim()) ?: return ""
        return m.groupValues[1].substringAfterLast('@').substringBefore(':').lowercase()
    }

    /** 모델의 답(또는 안경이 보낸 줄)을 읽어 말이 되는지 봅니다. */
    fun parse(reply: String?): Parsed {
        val text = reply.orEmpty()
        val a = text.indexOf('{'); val b = text.lastIndexOf('}')
        val o = (if (a >= 0 && b > a) Json.obj(text.substring(a, b + 1)) else null) ?: return Parsed.No("답을 알아듣지 못했습니다")
        val what = str(o, "do").lowercase()
        if (what == "none" || what.isEmpty()) return Parsed.No(str(o, "why").ifEmpty { "할 일을 정하지 못했습니다" }.take(60))
        val kind = KINDS[what] ?: return Parsed.No("할 수 없는 일입니다: ${what.take(20)}")
        val f = LinkedHashMap<String, String>()
        fun put(k: String, v: String) { if (v.isNotBlank()) f[k] = v }
        when (kind) {
            Kind.EVENT -> {
                val title = str(o, "title").take(80)
                val start = moment(str(o, "start")) ?: return Parsed.No("날짜를 읽지 못했습니다")
                if (title.isEmpty()) return Parsed.No("무슨 일정인지 알 수 없습니다")
                put("title", title); put("start", stamp(start))
                // 끝이 처음보다 앞이면 버립니다. 하루 종일인 일정에는 끝 시각을 붙이지 않습니다.
                moment(str(o, "end"))?.let { e ->
                    val ok = start.second != null && e.second != null && LocalDateTime.of(e.first, e.second).isAfter(LocalDateTime.of(start.first, start.second))
                    if (ok) put("end", stamp(e))
                }
                put("place", str(o, "place").take(80))
            }
            Kind.CONTACT -> {
                put("name", str(o, "name").take(40)); put("phone", phone(str(o, "phone")).take(24))
                str(o, "email").let { if (Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(it)) put("email", it.take(60)) }
                put("org", str(o, "org").take(40)); put("role", str(o, "role").take(40))
                if (f["name"] == null && f["org"] == null) return Parsed.No("이름을 읽지 못했습니다")
                if (f["phone"] == null && f["email"] == null) return Parsed.No("전화번호도 메일도 읽지 못했습니다")
            }
            Kind.WIFI -> {
                val ssid = str(o, "ssid"); val pass = str(o, "pass").ifEmpty { str(o, "password") }
                if (ssid.isEmpty() || ssid.toByteArray(Charsets.UTF_8).size > 32) return Parsed.No("와이파이 이름을 읽지 못했습니다")
                if (pass.isNotEmpty() && pass.length !in 8..63) return Parsed.No("비밀번호가 여덟 자보다 짧거나 너무 깁니다. 다시 봐 주세요")
                put("ssid", ssid); put("pass", pass)
            }
            Kind.ALARM -> {
                val m = Regex("^(\\d{1,2}):(\\d{2})").find(str(o, "time")) ?: return Parsed.No("몇 시인지 읽지 못했습니다")
                val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
                if (h > 23 || mi > 59) return Parsed.No("없는 시각입니다")
                put("time", "%02d:%02d".format(h, mi)); put("label", str(o, "label").take(40))
            }
            Kind.TIMER -> {
                val secs = str(o, "seconds").toDoubleOrNull()?.toInt() ?: str(o, "minutes").toDoubleOrNull()?.let { (it * 60).toInt() }
                    ?: return Parsed.No("얼마 동안인지 읽지 못했습니다")
                if (secs !in 1..86_400) return Parsed.No("타이머는 하루까지입니다")
                put("seconds", secs.toString()); put("label", str(o, "label").take(40))
            }
            Kind.MAP -> put("place", str(o, "place").take(80)).also { if (f["place"] == null) return Parsed.No("어디인지 읽지 못했습니다") }
            Kind.CALL -> {
                val p = phone(str(o, "phone"))
                if (p.count { it.isDigit() } < 3) return Parsed.No("전화번호를 읽지 못했습니다")
                put("phone", p.take(24))
            }
            Kind.LINK -> {
                val url = str(o, "url")
                // http 와 https 만. 다른 꼴의 주소는 휴대폰에서 무엇을 열지 알 수 없습니다.
                if (host(url).isEmpty() || url.any { it.isWhitespace() }) return Parsed.No("열 수 있는 주소가 아닙니다")
                put("url", url.take(500))
            }
            Kind.COPY -> put("text", str(o, "text").take(4000)).also { if (f["text"] == null) return Parsed.No("옮길 글이 없습니다") }
        }
        return Parsed.Ok(One(kind, f))
    }

    /** 안경에서 휴대폰으로 보내는 한 줄. [parse] 로 되읽힙니다. */
    fun write(d: One): String = Json.write(linkedMapOf<String, Any?>("do" to d.kind.key) + d.f)

    // ---- 사람에게 보여 주기 ----

    /** @param warn 한 번 더 보라고 할 것. 없으면 빈 글. */
    data class Card(val head: String, val big: String, val title: String, val lines: List<String>, val warn: String)

    private fun clock(t: LocalTime): String = (if (t.hour < 12) "오전 " else "오후 ") + (if (t.hour % 12 == 0) 12 else t.hour % 12) + ":%02d".format(t.minute)

    fun card(d: One, now: LocalDateTime): Card = when (d.kind) {
        Kind.EVENT -> {
            val s = moment(d["start"])!!; val e = moment(d["end"])
            val date = "${s.first.monthValue}/${s.first.dayOfMonth} (${day(s.first.dayOfWeek)})"
            val past = (if (s.second == null) s.first.atTime(23, 59) else LocalDateTime.of(s.first, s.second)).isBefore(now)
            val far = s.first.isAfter(now.toLocalDate().plusYears(2))
            Card("일정", date, d["title"], listOfNotNull(
                s.second?.let { clock(it) + (e?.second?.let { t -> " ~ " + clock(t) } ?: "") } ?: "하루 종일",
                d["place"].ifEmpty { null },
                if (s.first.year != now.year) "${s.first.year}년" else null,
            ), if (past) "이미 지난 날짜입니다" else if (far) "이 년 넘게 남은 날짜입니다" else "")
        }
        Kind.CONTACT -> Card("연락처", d["name"].ifEmpty { d["org"] }, listOf(d["org"], d["role"]).filter { it.isNotEmpty() && it != d["name"].ifEmpty { d["org"] } }.joinToString(" · "),
            listOf(d["phone"], d["email"]).filter { it.isNotEmpty() }, "")
        Kind.WIFI -> Card("와이파이", d["ssid"], if (d["pass"].isEmpty()) "비밀번호 없음" else "비밀번호 " + "•".repeat((d["pass"].length - 4).coerceAtLeast(0)) + d["pass"].takeLast(4),
            listOf("휴대폰이 이 와이파이를 기억합니다."), "")
        Kind.ALARM -> Card("알람", clock(LocalTime.parse(d["time"])), d["label"], emptyList(), "")
        Kind.TIMER -> Card("타이머", Lens.clock(d["seconds"].toLong()), d["label"], emptyList(), "")
        Kind.MAP -> Card("길 찾기", "", d["place"], listOf("휴대폰 지도에서 엽니다."), "")
        Kind.CALL -> Card("전화", "", d["phone"], listOf("전화 앱만 엽니다. 걸지는 않습니다."), "")
        Kind.LINK -> {
            val h = host(d["url"])
            val odd = h.startsWith("xn--") || h.contains(".xn--") || Regex("^[\\d.]+$").matches(h) || d["url"].substringAfter("://").substringBefore('/').contains('@')
            Card("링크", "", h, Lens.wrap(d["url"], Lens.COLS).take(3), if (odd) "주소가 낯섭니다. 맞는지 보세요" else "")
        }
        Kind.COPY -> Card("복사", "", "${d["text"].length}자를 휴대폰에 복사", Lens.wrap(d["text"]).take(4), "")
    }

    /** 지난 일 목록의 한 줄. */
    fun line(d: One): String = d.kind.say + " · " + when (d.kind) {
        Kind.EVENT -> d["title"]; Kind.CONTACT -> d["name"].ifEmpty { d["org"] }; Kind.WIFI -> d["ssid"]; Kind.ALARM -> d["time"]
        Kind.TIMER -> Lens.clock(d["seconds"].toLong()); Kind.MAP -> d["place"]; Kind.CALL -> d["phone"]; Kind.LINK -> host(d["url"])
        Kind.COPY -> d["text"].replace(Regex("\\s+"), " ").take(20)
    }
}
