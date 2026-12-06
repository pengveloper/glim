package com.glim.whisper

/**
 * 귓속말의 규칙. 대화를 옆에서 듣다가, 답할 거리가 필요한 순간에 한 줄을 건넵니다.
 *
 * 들은 말은 어디에도 남기지 않습니다. 마지막 몇 마디만 잠깐 들고 있다가 버립니다. 귀띔을 부를지는
 * 여기서 먼저 가리고(물음처럼 들리는가, 방금 부르지 않았는가), 정말 도울 것이 있는지는 모델이 가립니다.
 * 도울 것이 없으면 모델은 '-' 를 돌려주고, 그러면 아무것도 띄우지 않습니다.
 */
object Hint {

    const val KEEP = 6
    const val KEEP_MS = 3 * 60_000L
    const val MIN_GAP_MS = 9_000L
    const val MAX_CHARS = 46
    const val ABOUT_CHARS = 1500

    val SYSTEM = """
        너는 대화를 옆에서 듣고, 사용자가 바로 답하거나 말을 이어 갈 수 있게 귀띔을 한 줄 건넨다.
        - 방금 들린 말이 사실을 묻는 물음이면 그 답을, 낯선 낱말·이름·숫자가 나왔으면 그 뜻이나 사실을 준다.
        - '미리 알려 둔 것'이 있으면 거기서 먼저 찾는다.
        - 스무 자 안팎의 한 줄만 쓴다. 인사, 설명, 따옴표를 쓰지 않는다.
        - 확실하지 않으면 지어내지 않는다.
        - 도울 것이 없거나, 안부·기분·의견·약속처럼 사용자만 답할 수 있는 것이면 - 한 글자만 쓴다.
    """.trimIndent()

    /** 들은 말 가운데 마지막 몇 마디. 오래된 것은 버립니다. */
    class Talk {
        private val lines = ArrayDeque<Pair<Long, String>>()
        fun add(now: Long, said: String) {
            val s = said.trim().replace(Regex("\\s+"), " ")
            if (s.isEmpty()) return
            lines.addLast(now to s)
            while (lines.size > KEEP) lines.removeFirst()
        }
        fun recent(now: Long): List<String> { while (lines.isNotEmpty() && now - lines.first().first > KEEP_MS) lines.removeFirst(); return lines.map { it.second } }
        fun last(): String = lines.lastOrNull()?.second.orEmpty()
        fun clear() = lines.clear()
    }

    private val ASK_WORD = Regex("(뭐|무엇|뭔|무슨|언제|어디|누구|누가|왜|어떻게|어떤|어느|얼마|몇)")
    private val ASK_END = Regex("(나요|가요|까요|을까|일까|할까|될까|죠|지요|는지|인가|던가|래요|어때|어떠세요|어떻습니까|[습입합됩옵갑줍봅랍]니까)[?.!\\s]*$")
    private val FILLER = Regex("^(네|예|아|음|어|응|그래|그렇죠|맞아요|아니요|글쎄요|아 네|아하|오케이)[.!?\\s]*$")

    /** 물음처럼 들리는가. 받아 적은 글에는 물음표가 잘 붙지 않아서 말끝과 묻는 낱말로 봅니다. */
    fun isQuestion(s: String): Boolean {
        val t = s.trim()
        if (t.length < 4) return false
        // "왜냐하면 …거든요" 처럼 묻는 낱말이 들어 있어도 말끝이 풀이면 물음이 아닙니다.
        val telling = Regex("(니까|거든요|는데요|습니다|어요|아요)[.!\\s]*$").containsMatchIn(t)
        return t.endsWith("?") || ASK_END.containsMatchIn(t) || (ASK_WORD.containsMatchIn(t) && !telling)
    }

    /** 귀띔을 부를 만한 말인가. 맞장구와 아주 짧은 말은 뺍니다. */
    fun worth(s: String): Boolean {
        val t = s.trim()
        return t.length >= 6 && !FILLER.matches(t)
    }

    /** 내가 방금 소리로 건넨 귀띔이 다시 들려온 것인가. 그런 말에는 답하지 않습니다. */
    fun echo(said: String, lastHint: String): Boolean {
        fun bare(x: String) = x.replace(Regex("[\\s.,!?]"), "")
        val a = bare(said); val b = bare(lastHint)
        return b.length >= 4 && (a.contains(b) || b.contains(a) && a.length >= 4)
    }

    /** 귀띔을 부르는 문지기. 물음에만, 그리고 방금 부른 뒤에는 잠깐 쉽니다. */
    class Gate(private val minGap: Long = MIN_GAP_MS) {
        private var firedAt = Long.MIN_VALUE / 2
        fun due(now: Long, said: String): Boolean = worth(said) && isQuestion(said) && now - firedAt >= minGap
        fun fired(now: Long) { firedAt = now }
    }

    fun ask(lines: List<String>, about: String): String {
        val talk = lines.takeLast(KEEP).joinToString("\n") { "- $it" }
        val prep = about.trim().take(ABOUT_CHARS)
        return (if (prep.isEmpty()) "" else "미리 알려 둔 것:\n$prep\n\n") + "들린 말(오래된 것부터):\n$talk\n\n마지막 말에 대한 귀띔 한 줄."
    }

    /** 모델의 답에서 귀띔만. 도울 것이 없다는 답이면 null. */
    fun parse(reply: String?): String? {
        var t = reply.orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        t = t.replace(Regex("^(귀띔|힌트|답)\\s*[:：]\\s*"), "").trim().trim('"', '\'', '“', '”', '‘', '’', '*', '`').trim()
        if (t.isEmpty() || t == "-" || t == "—" || t == "없음" || t.startsWith("- ") && t.length <= 3) return null
        t = t.removePrefix("- ").trim()
        if (t.isEmpty() || Regex("^(도울|도움|귀띔할)\\s*(것|게|거)\\s*(이|가)?\\s*없").containsMatchIn(t)) return null
        return if (t.length <= MAX_CHARS) t else t.take(MAX_CHARS - 1).trimEnd() + "…"
    }
}
