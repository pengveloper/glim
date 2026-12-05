package com.glim.timer

/**
 * 말로 타이머 — "라면 삼 분", "한 시간 반 뒤에 빨래".
 *
 * 요리할 때 손은 젖어 있고, 타이머는 여러 개가 한꺼번에 돕니다. 휴대폰 타이머는
 * 한 번에 하나만 편하고, 이름을 붙이기도 번거롭습니다. 여기서는 말하면 이름과 시간이
 * 같이 들어가고, 렌즈에 남은 시간이 죽 떠 있습니다.
 *
 * 한국어로 시간을 말하는 꼴은 여러 가지입니다. 숫자로("3분"), 한자어로("삼십 분"),
 * 고유어로("세 시간", "스무 분"), 반을 붙여서("한 시간 반"). 받아 적기가 어느 꼴로
 * 줄지 모르므로 다 읽습니다.
 */
object Says {

    private val SINO = mapOf('영' to 0, '공' to 0, '일' to 1, '이' to 2, '삼' to 3, '사' to 4, '오' to 5, '육' to 6, '칠' to 7, '팔' to 8, '구' to 9)
    private val NATIVE_ONES = listOf("하나" to 1, "한" to 1, "둘" to 2, "두" to 2, "셋" to 3, "세" to 3, "석" to 3, "넷" to 4, "네" to 4, "넉" to 4,
        "다섯" to 5, "여섯" to 6, "일곱" to 7, "여덟" to 8, "아홉" to 9)
    private val NATIVE_TENS = listOf("열" to 10, "스물" to 20, "스무" to 20, "서른" to 30, "마흔" to 40, "쉰" to 50)

    /** "30", "삼십", "서른다섯", "한" 을 수로. 수가 아니면 null. */
    fun number(s: String): Int? {
        val t = s.trim()
        if (t.isEmpty()) return null
        t.toIntOrNull()?.let { return it }
        native(t)?.let { return it }
        return sino(t)
    }

    private fun native(t: String): Int? {
        var rest = t; var total = 0; var any = false
        NATIVE_TENS.firstOrNull { rest.startsWith(it.first) }?.let { total += it.second; rest = rest.removePrefix(it.first); any = true }
        NATIVE_ONES.firstOrNull { rest.startsWith(it.first) }?.let { total += it.second; rest = rest.removePrefix(it.first); any = true }
        return if (any && rest.isEmpty()) total else null
    }

    private fun sino(t: String): Int? {
        var total = 0; var cur = 0; var any = false
        for (c in t) {
            when {
                c in SINO -> { cur = SINO[c]!!; any = true }
                c == '십' -> { total += (if (cur == 0) 1 else cur) * 10; cur = 0; any = true }
                c == '백' -> { total += (if (cur == 0) 1 else cur) * 100; cur = 0; any = true }
                else -> return null
            }
        }
        return if (any) total + cur else null
    }

    private const val NUM = "[0-9]+|[영공일이삼사오육칠팔구십백하나한둘두셋세석넷네넉다섯여일곱덟아홉열스물무서른마흔쉰]+"
    private val TIME = Regex("($NUM)\\s*(시간|분|초)(\\s*반)?")
    private val HALF_HOUR = Regex("반\\s*시간")

    /** 타이머를 말하는 데 따라붙는 말. 이름이 아닙니다. */
    private val FILLER = listOf("타이머", "알람", "뒤에", "후에", "있다가", "이따가", "알려줘", "알려", "주세요", "줘", "맞춰", "설정",
        "해줘", "해", "시작", "동안", "짜리", "뒤", "후", "좀", "만", "재", "재줘", "울려")

    data class Ask(val seconds: Int, val label: String)

    /** 말에서 시간과 이름을 뽑습니다. 시간이 없으면 null. */
    fun timer(said: String): Ask? {
        var secs = 0
        var found = false
        var rest = said
        for (m in TIME.findAll(said)) {
            val n = number(m.groupValues[1]) ?: continue
            val unit = when (m.groupValues[2]) { "시간" -> 3600; "분" -> 60; else -> 1 }
            secs += n * unit
            if (m.groupValues[3].isNotBlank()) secs += unit / 2
            found = true
            rest = rest.replace(m.value, " ")
        }
        HALF_HOUR.find(rest)?.let { secs += 1800; found = true; rest = rest.replace(it.value, " ") }
        if (!found || secs <= 0 || secs > 24 * 3600) return null
        val words = rest.split(Regex("\\s+")).map { it.trim { c -> !c.isLetterOrDigit() } }
            .filter { it.isNotEmpty() && it !in FILLER }
            .map { w -> if (w.length > 1 && w.last() in "을를은는" ) w.dropLast(1) else w }
        return Ask(secs, words.joinToString(" ").take(12))
    }

    enum class Verb { CLEAR_ALL, CANCEL }

    /** 지우라는 말인지. 이름이 같이 있으면 그 이름도. */
    fun command(said: String): Pair<Verb, String>? {
        val t = said.trim()
        val cancel = listOf("취소", "지워", "꺼", "그만", "삭제", "없애").any { t.contains(it) }
        if (!cancel) return null
        if (listOf("다 ", "전부", "모두", "모든", "싹").any { t.contains(it) }) return Verb.CLEAR_ALL to ""
        val name = t.split(Regex("\\s+")).filter { w -> listOf("취소", "지워", "꺼", "그만", "삭제", "없애", "타이머", "줘", "해").none { w.startsWith(it) } }
            .joinToString(" ")
        return Verb.CANCEL to name
    }

    /** 남은 시간을 말로. 소리로 알려 줄 때 씁니다. */
    fun span(secs: Int): String {
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        return listOfNotNull(if (h > 0) "${h}시간" else null, if (m > 0) "${m}분" else null, if (s > 0 || secs == 0) "${s}초" else null).joinToString(" ")
    }
}
