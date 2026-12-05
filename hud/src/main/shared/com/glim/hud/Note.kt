package com.glim.hud

/**
 * 알림 한 개와, 그걸 휴대폰에서 안경으로 보내는 글꼴.
 *
 * 알림은 휴대폰에 옵니다. 안경은 다른 기기라 스스로 알 길이 없으므로, 휴대폰 쪽 앱이
 * 읽어서 보내 줍니다. 보내는 글은 줄 단위입니다 — JSON 보다 짧고, 중간이 잘려도 어디까지
 * 왔는지 알 수 있고, 눈으로 읽힙니다.
 *
 *   #n <열쇠>
 *   a <꾸러미 이름>
 *   l <앱 이름>
 *   t <제목>
 *   b <본문>
 *   w <시각 ms>
 *   r 1            답장할 수 있음
 *   p 1            중요 알림
 *   .              끝
 *
 * 한 줄에 하나씩이라 본문에 줄바꿈이 있으면 `b` 를 여러 줄로 보냅니다.
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Note {

    /** 알림 하나. [key] 는 휴대폰 쪽에서 이 알림을 다시 집을 때 쓰는 이름표입니다. */
    data class Item(
        val key: String,
        val app: String,
        val label: String,
        val title: String,
        val body: String,
        val at: Long = 0,
        val canReply: Boolean = false,
        val big: Boolean = false,
    )

    // ---- 보내기 ----

    fun write(n: Item): String = buildString {
        append("#n ").append(one(n.key)).append('\n')
        append("a ").append(one(n.app)).append('\n')
        if (n.label.isNotBlank()) append("l ").append(one(n.label)).append('\n')
        if (n.title.isNotBlank()) append("t ").append(one(n.title)).append('\n')
        for (line in n.body.split('\n')) {
            if (line.isNotBlank()) append("b ").append(one(line)).append('\n')
        }
        if (n.at > 0) append("w ").append(n.at).append('\n')
        if (n.canReply) append("r 1\n")
        if (n.big) append("p 1\n")
        append(".\n")
    }

    /** 여러 개를 한 번에. */
    fun writeAll(ns: List<Item>): String = ns.joinToString("") { write(it) }

    // ---- 읽기 ----

    /** 글 하나에서 알림들을 꺼냅니다. 깨진 토막은 버리고 나머지는 살립니다. */
    fun read(text: String): List<Item> {
        val out = ArrayList<Item>()
        var key = ""; var app = ""; var label = ""; var title = ""
        val body = StringBuilder()
        var at = 0L; var reply = false; var big = false

        fun flush() {
            if (key.isNotBlank() && app.isNotBlank()) {
                out.add(Item(key, app, label, title, body.toString().trim(), at, reply, big))
            }
            key = ""; app = ""; label = ""; title = ""
            body.setLength(0); at = 0L; reply = false; big = false
        }

        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line == ".") { flush(); continue }
            val tag = line.substringBefore(' ')
            val v = line.substringAfter(' ', "")
            when (tag) {
                "#n" -> { flush(); key = v }
                "a" -> app = v
                "l" -> label = v
                "t" -> title = v
                "b" -> { if (body.isNotEmpty()) body.append('\n'); body.append(v) }
                "w" -> at = v.toLongOrNull() ?: 0L
                "r" -> reply = v == "1"
                "p" -> big = v == "1"
                else -> {}   // 모르는 줄은 넘깁니다. 나중에 늘려도 옛 안경이 안 깨집니다.
            }
        }
        flush()
        return out
    }

    /** 줄바꿈과 앞뒤 빈칸을 없앱니다. 한 줄에 하나라는 약속을 지키려는 것입니다. */
    internal fun one(s: String): String =
        s.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim()

    // ---- 안경에서 휴대폰으로 ----

    /** 안경이 휴대폰에 시키는 일. */
    sealed interface Do {
        data class Reply(val key: String, val text: String) : Do
        data class Drop(val key: String) : Do
        data class Open(val key: String) : Do
        /** 다른 Glim 앱이 휴대폰에 시키는 일. [line] 은 그 앱과 휴대폰만 아는 꼴이고 여기서는 열어 보지 않습니다. */
        data class Act(val id: String, val line: String) : Do
    }

    fun writeDo(d: Do): String = when (d) {
        is Do.Reply -> "reply ${d.key} ${esc(d.text)}"
        is Do.Drop -> "drop ${d.key}"
        is Do.Open -> "open ${d.key}"
        is Do.Act -> "act ${d.id} ${esc(d.line)}"
    }

    fun readDo(line: String): Do? {
        val s = line.trim()
        val tag = s.substringBefore(' ')
        val rest = s.substringAfter(' ', "")
        if (rest.isBlank()) return null
        return when (tag) {
            "reply" -> {
                val key = rest.substringBefore(' ')
                val text = unesc(rest.substringAfter(' ', ""))
                if (key.isBlank() || text.isBlank()) null else Do.Reply(key, text)
            }
            "drop" -> Do.Drop(rest.trim())
            "open" -> Do.Open(rest.trim())
            "act" -> {
                val id = rest.substringBefore(' ')
                val line = unesc(rest.substringAfter(' ', ""))
                if (id.isBlank() || line.isBlank()) null else Do.Act(id, line)
            }
            else -> null
        }
    }

    fun readDos(text: String): List<Do> = text.split('\n').mapNotNull { readDo(it) }

    /** 안경이 휴대폰에 "지금 자리가 필요하다" 고 알리는 줄. 명령 줄 사이에 섞여 갑니다. */
    const val WANT_LOC = "!loc"

    fun wantsLoc(text: String): Boolean = text.split('\n').any { it.trim() == WANT_LOC }

    /** 휴대폰이 보내는 자리: "위도 경도 오차(m) 나이(ms)". 시계가 서로 달라서 시각 대신 나이를 보냅니다. */
    fun writeLoc(lat: Double, lon: Double, acc: Double, ageMs: Long): String =
        "%.6f %.6f %.0f %d".format(java.util.Locale.US, lat, lon, acc, ageMs.coerceAtLeast(0))

    /**
     * 받은 자리를 안경 시계로 옮깁니다: "위도 경도 오차 시각(ms)".
     * 말이 안 되는 값이면 null.
     */
    fun readLoc(body: String, now: Long): String? {
        val p = body.trim().split(' ')
        if (p.size < 4) return null
        val lat = p[0].toDoubleOrNull() ?: return null
        val lon = p[1].toDoubleOrNull() ?: return null
        val acc = p[2].toDoubleOrNull() ?: return null
        val age = p[3].toLongOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || (lat == 0.0 && lon == 0.0)) return null
        if (acc < 0 || age < 0 || age > 10 * 60_000L) return null
        return "%.6f %.6f %.0f %d".format(java.util.Locale.US, lat, lon, acc, now - age)
    }

    /**
     * 답장 글에는 빈칸도 한글도 들어갑니다. 줄 단위 글꼴이라 퍼센트로 감쌉니다.
     * UTF-8 바이트를 그대로 감싸므로 어떤 글자든 지나갑니다.
     */
    internal fun esc(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c in 0x30..0x39 || c in 0x41..0x5A || c in 0x61..0x7A || c == 0x2D || c == 0x5F || c == 0x2E) {
                append(c.toChar())
            } else {
                append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
            }
        }
    }

    internal fun unesc(s: String): String {
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { out.write(v); i += 3; continue }
            }
            out.write(c.code and 0xFF)
            i++
        }
        return out.toString("UTF-8")
    }
}
