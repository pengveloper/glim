package com.glim.label

/**
 * 이름표 — 보는 것에 외국어 이름을 붙입니다.
 *
 * 낱말은 책상 앞에서 외우는 것보다 그 물건을 보면서 들을 때 훨씬 잘 남습니다.
 * 주전자를 보며 "kettle" 을 듣는 것과, 낱말 목록에서 kettle–주전자를 읽는 것은 다릅니다.
 * 보고 탭하면 이름이 뜨고 소리로 읽어 줍니다. 모은 낱말은 단어장 앱으로 넘어가
 * 잊을 만할 때 다시 나옵니다.
 */
object Tag {

    /** @param code 읽어 줄 때 쓰는 말 꼬리표. */
    enum class Tongue(val say: String, val code: String, val english: String) {
        EN("영어", "en-US", "English"),
        JA("일본어", "ja-JP", "Japanese"),
        ZH("중국어", "zh-CN", "Mandarin Chinese"),
        ES("스페인어", "es-ES", "Spanish"),
        FR("프랑스어", "fr-FR", "French"),
        DE("독일어", "de-DE", "German"),
        VI("베트남어", "vi-VN", "Vietnamese"),
    }

    /** @param word 그 말로 쓴 이름. @param read 한글로 적은 소리. @param mean 우리말 뜻. */
    data class Word(val word: String, val read: String, val mean: String, val tongue: Tongue, val at: Long = 0)

    const val MAX = 400

    fun system(t: Tongue): String =
        "너는 사진 한가운데에 있는 물건 하나의 이름을 알려 준다. 반드시 한 줄로, 이 꼴로만 답한다: " +
            "${t.english} 낱말|한글로 적은 발음|한국어 뜻. 예: kettle|케틀|주전자. " +
            "관사나 설명, 문장, 따옴표는 붙이지 않는다. 가운데에 뚜렷한 물건이 없으면 '없음' 이라고만 답한다."

    const val ASK = "한가운데의 물건은?"

    /** 모델의 답을 낱말로. 꼴이 다르거나 '없음' 이면 null. */
    fun parse(reply: String, t: Tongue, now: Long = 0): Word? {
        val line = reply.trim().lines().firstOrNull { it.contains('|') }?.trim() ?: return null
        val p = line.split('|').map { it.trim().trim('"', '\'', '`', '*', '.', ' ') }
        if (p.size < 3 || p[0].isEmpty() || p[2].isEmpty()) return null
        if (p[0].length > 40 || p[0] == "없음") return null
        return Word(p[0], p[1], p[2], t, now)
    }

    fun write(all: List<Word>): String = all.joinToString("\n") { listOf(it.word, it.read, it.mean, it.tongue.name, it.at).joinToString("\t") }

    fun read(s: String?): List<Word> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 4 || p[0].isBlank()) return@mapNotNull null
        val t = Tongue.values().firstOrNull { it.name == p[3] } ?: return@mapNotNull null
        Word(p[0], p[1], p[2], t, p.getOrNull(4)?.toLongOrNull() ?: 0)
    }

    /** 새 낱말을 맨 앞에. 같은 말의 같은 낱말이 있으면 앞으로 옮기기만 합니다. */
    fun add(all: List<Word>, w: Word): List<Word> =
        (listOf(w) + all.filter { !(it.tongue == w.tongue && it.word.equals(w.word, true)) }).take(MAX)

    /** 단어장에 넘길 꼴: 앞면은 낱말, 뒷면은 뜻과 소리. */
    fun card(w: Word): Pair<String, String> = w.word to (w.mean + (if (w.read.isNotBlank()) " (${w.read})" else ""))
}
