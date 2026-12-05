package com.glim.talk

/**
 * 두 사람이 서로 다른 말을 쓸 때, 안경이 가운데에 섭니다.
 *
 * 휴대폰 통역 앱은 화면을 상대에게 내밀었다 거둬들였다 해야 합니다. 그 동작 때문에
 * 대화가 한 박자씩 끊기고, 눈을 맞추지 못합니다. 안경을 쓰면 상대 말이 **상대 얼굴 위에**
 * 뜨므로 눈을 떼지 않고 이야기할 수 있습니다. 이게 안경이 통역에서 이기는 유일한 점이라,
 * 여기서는 그것만 잘하게 만듭니다.
 *
 * 그래서 두 가지를 분명히 둡니다.
 *
 *   들을 때  상대 말을 받아 적어 번역해 **렌즈에** 띄웁니다. 소리는 내지 않습니다
 *   말할 때  내 말을 번역해 **소리로** 내보냅니다. 렌즈에는 내가 한 말을 띄웁니다
 *
 * 누가 말할 차례인지는 사람이 탭으로 정합니다. 소리로 가르려고 해 봐야 시끄러운
 * 자리에서는 틀리고, 틀리면 대화가 엉킵니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Talk {

    /** 한 줄에 들어가는 칸. 한글은 두 칸입니다. */
    const val COLS = 36

    /** 한 화면에 올리는 줄. */
    const val LINES = 6

    /** 주고받은 말을 이만큼만 들고 있습니다. 대화는 흘러가는 것이라 쌓아 둘 까닭이 없습니다. */
    const val KEEP = 20

    /** 어느 쪽이 한 말인지. */
    enum class Who { ME, THEM }

    data class Said(val who: Who, val heard: String, val turned: String = "", val at: Long = 0)

    // ---- 말 ----

    /** 다룰 수 있는 말. 안경에서 고를 수 있게 짧게 추립니다. */
    data class Tongue(val code: String, val name: String, val speech: String)

    val TONGUES = listOf(
        Tongue("ko", "한국어", "ko-KR"),
        Tongue("en", "English", "en-US"),
        Tongue("ja", "日本語", "ja-JP"),
        Tongue("zh", "中文", "zh-CN"),
        Tongue("es", "Español", "es-ES"),
        Tongue("vi", "Tiếng Việt", "vi-VN"),
        Tongue("th", "ไทย", "th-TH"),
        Tongue("fr", "Français", "fr-FR"),
        Tongue("de", "Deutsch", "de-DE"),
        Tongue("ru", "Русский", "ru-RU"),
    )

    fun tongue(code: String): Tongue = TONGUES.firstOrNull { it.code == code } ?: TONGUES[0]

    /** 다음 말로 돌립니다. 안경에서는 목록을 펼치는 것보다 돌리는 쪽이 빠릅니다. */
    fun nextTongue(code: String): String {
        val i = TONGUES.indexOfFirst { it.code == code }
        return TONGUES[(if (i < 0) 0 else i + 1) % TONGUES.size].code
    }

    // ---- 모델에 줄 지시 ----

    /**
     * 번역만 시킵니다. 설명도 머리말도 붙이지 말라고 못 박습니다 — 렌즈에 "다음은
     * 번역입니다" 가 뜨면 한 줄을 버리는 셈이고, 시야 25도에서 한 줄은 큽니다.
     */
    fun orders(from: Tongue, to: Tongue): String =
        "You translate speech between two people talking face to face. " +
            "Translate the ${from.name} text the user gives you into ${to.name}. " +
            "Output only the translation — no quotes, no explanation, no notes, no romanisation, " +
            "no label such as 'Translation:'. Keep it short and natural for speech. " +
            "If the text is already in ${to.name}, repeat it unchanged."

    /**
     * 모델이 지시를 어기고 꾸밈을 붙여 보낼 때가 있습니다. 걷어 냅니다.
     * 렌즈 한 줄은 비싸서, 버릴 수 있는 것은 버립니다.
     */
    fun tidy(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s
        // "Translation:" · "번역:" 같은 머리말
        s = s.replace(Regex("^\\s*(translation|번역|translated)\\s*[::]\\s*", RegexOption.IGNORE_CASE), "")
        // 코드 담
        s = s.removePrefix("```").removeSuffix("```").trim()
        // 통째로 감싼 따옴표. 안에 또 따옴표가 있으면 손대지 않습니다.
        for (q in listOf('"' to '"', '“' to '”', '\'' to '\'', '「' to '」')) {
            if (s.length >= 2 && s.first() == q.first && s.last() == q.second &&
                s.substring(1, s.length - 1).none { it == q.first || it == q.second }
            ) {
                s = s.substring(1, s.length - 1).trim()
            }
        }
        return s.trim()
    }

    // ---- 주고받은 말 ----

    fun put(log: List<Said>, s: Said): List<Said> = (log + s).takeLast(KEEP)

    /** 가장 늦게 한 말을 고쳐 넣습니다. 번역이 뒤늦게 도착할 때 씁니다. */
    fun turn(log: List<Said>, turned: String): List<Said> {
        if (log.isEmpty()) return log
        return log.dropLast(1) + log.last().copy(turned = turned)
    }

    // ---- 렌즈 ----

    fun cols(c: Char): Int {
        val k = c.code
        return when {
            k in 0x1100..0x115F -> 2
            k in 0x2E80..0xA4CF -> 2
            k in 0xAC00..0xD7A3 -> 2
            k in 0xF900..0xFAFF -> 2
            k in 0xFE30..0xFE6F -> 2
            k in 0xFF00..0xFF60 -> 2
            k in 0xFFE0..0xFFE6 -> 2
            else -> 1
        }
    }

    fun width(s: String): Int = s.sumOf { cols(it) }

    fun wrap(text: String, max: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            if (para.isBlank()) continue
            var line = StringBuilder()
            var w = 0
            for (word in para.split(' ').filter { it.isNotEmpty() }) {
                val ww = width(word)
                if (ww > max) {
                    if (line.isNotEmpty()) { out.add(line.toString()); line = StringBuilder(); w = 0 }
                    var b = StringBuilder(); var bw = 0
                    for (c in word) {
                        val cw = cols(c)
                        if (bw + cw > max) { out.add(b.toString()); b = StringBuilder(); bw = 0 }
                        b.append(c); bw += cw
                    }
                    if (b.isNotEmpty()) { line = b; w = bw }
                    continue
                }
                val add = if (line.isEmpty()) ww else ww + 1
                if (w + add > max) { out.add(line.toString()); line = StringBuilder(word); w = ww }
                else { if (line.isNotEmpty()) line.append(' '); line.append(word); w += add }
            }
            if (line.isNotEmpty()) out.add(line.toString())
        }
        return out
    }

    /**
     * 렌즈에 올릴 줄들. **가장 늦게 한 말이 아래**에 오게 쌓습니다. 대화는 아래로
     * 흐르는 것이 눈에 익고, 새 말을 찾으려 위를 훑지 않아도 됩니다.
     *
     * 번역이 본문이고 받아 적은 원문은 작게 한 줄만 둡니다. 상대 얼굴을 보면서 읽어야
     * 하므로 글이 많으면 안 됩니다.
     */
    fun view(log: List<Said>, rows: Int = LINES, max: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (s in log.reversed()) {
            val mark = if (s.who == Who.THEM) "▸ " else "· "
            val body = s.turned.ifBlank { s.heard }
            val ls = wrap(body, max - 2).map { mark + it }
            // 거꾸로 쌓다가 자리가 모자라면 거기서 멈춥니다.
            if (out.size + ls.size > rows) {
                out.addAll(0, ls.takeLast(maxOf(0, rows - out.size)))
                break
            }
            out.addAll(0, ls)
            if (out.size >= rows) break
        }
        return out
    }

    /** 아랫줄에 쓸 한 줄. 지금 누구 말을 기다리는지. */
    fun foot(mine: String, theirs: String, listening: Boolean, who: Who): String {
        val a = tongue(mine).name
        val b = tongue(theirs).name
        return if (listening) {
            if (who == Who.THEM) "$b 듣는 중 · 탭: 멈춤" else "$a 듣는 중 · 탭: 멈춤"
        } else {
            "$a ↔ $b · 탭: 상대 말 듣기 · 길게: 내가 말하기"
        }
    }
}
