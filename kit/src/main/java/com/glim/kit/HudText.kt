package com.glim.kit

/** 렌즈 머리줄·아래 독에 쓸 낱말 풀기. 안드로이드에 기대지 않습니다. */
object HudText {

    data class Head(val text: String, val alert: Boolean, val live: Boolean)

    /** "▲ 기본 대화", "● 기본 대화", "◆ 보고 묻기", "🎬 …" 처럼 앞에 붙은 기호를 떼어 표지로 바꿉니다. */
    fun head(h: String): Head {
        var s = h.trim(); var alert = false; var live = false
        while (s.isNotEmpty()) {
            val cp = s.codePointAt(0)
            val n = Character.charCount(cp)
            val sym = cp == '●'.code || cp == '◆'.code || cp == '▲'.code || cp == '✉'.code || cp == '◇'.code || cp >= 0x1F000
            if (!sym) break
            if (cp == '▲'.code) alert = true
            if (cp == '●'.code) live = true
            s = s.substring(n).let { if (it.startsWith('\uFE0F')) it.substring(1) else it }.trimStart()
        }
        return Head(s, alert, live)
    }

    // ---- 손짓 표식 ----

    enum class Gesture { TAP, HOLD, FWD, PREV, SWIPE, BACK, NOD, SHAKE, NONE }
    data class Chip(val g: Gesture, val label: String)

    private val RULES = listOf(
        "앞으로 쓸기: " to Gesture.FWD, "뒤로 쓸기: " to Gesture.PREV,
        "길게 누르기: " to Gesture.HOLD, "길게: " to Gesture.HOLD, "길게 " to Gesture.HOLD,
        "톡톡: " to Gesture.HOLD, "톡톡 " to Gesture.HOLD, "두 번 톡: " to Gesture.HOLD,
        "뒤로 가기: " to Gesture.BACK, "뒤로: " to Gesture.BACK, "뒤로 " to Gesture.BACK,
        "탭: " to Gesture.TAP, "탭 " to Gesture.TAP, "톡: " to Gesture.TAP, "톡 " to Gesture.TAP,
        "끄덕: " to Gesture.NOD, "끄덕 " to Gesture.NOD, "가로젓기: " to Gesture.SHAKE, "가로젓기 " to Gesture.SHAKE, "도리: " to Gesture.SHAKE,
        "쓸기: " to Gesture.SWIPE, "쓸기 " to Gesture.SWIPE, "› " to Gesture.FWD, "‹ " to Gesture.PREV,
    )
    private val TAIL = Regex("^(.*\\S)\\s+(톡|탭)$")

    /** "탭: 찍고 묻기" → (탭 표식, "찍고 묻기"). 손짓이 없는 말("잠시만요")은 NONE — 누르는 단추가 아니라 안내로 그립니다. */
    fun chip(raw: String): Chip {
        val s = raw.trim()
        if (s == "뒤로") return Chip(Gesture.BACK, "뒤로")
        if (s == "톡" || s == "탭") return Chip(Gesture.TAP, "확인")
        for ((p, g) in RULES) if (s.startsWith(p)) return Chip(g, s.substring(p.length).trim().ifEmpty { "뒤로" })
        TAIL.find(s)?.let { return Chip(Gesture.TAP, it.groupValues[1]) }
        return Chip(Gesture.NONE, s)
    }

    fun chips(foot: String): List<Chip> = foot.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }.map(::chip)

}
