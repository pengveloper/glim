package com.glim.recall

/**
 * 찾아줘 — 둘러보는 동안 안경이 대신 찾습니다.
 *
 * 기록에 없는 것은 지금 찾습니다. 무엇을 찾는지 말하고 방을 천천히 둘러보면, 고개가 멈출 때마다
 * 한 장씩 보고, 그것이 보이는 순간 소리와 함께 어느 쪽인지 알려 줍니다.
 */
object Find {

    /** 고개가 이만큼 멈추면 한 장 봅니다. 기억할 때보다 짧게 — 지금은 찾는 중입니다. */
    const val STEADY_MS = 350L
    const val GAP_MS = 1200L

    fun system(target: String): String = "너는 사진에서 '$target' 을(를) 찾는다. 보이면 이 꼴로만 답한다: 있음|자리|무엇 옆이나 위에 있는지. " +
        "자리는 사진을 아홉 칸으로 나눈 것 중 하나: 왼쪽 위, 위, 오른쪽 위, 왼쪽, 가운데, 오른쪽, 왼쪽 아래, 아래, 오른쪽 아래. " +
        "예: 있음|왼쪽 아래|소파 쿠션 사이. 비슷하지만 다른 물건이면 있다고 하지 않는다. 안 보이면 '없음' 이라고만 답한다."

    const val ASK = "보여?"

    private val ARROW = linkedMapOf(
        "왼쪽 위" to "↖", "오른쪽 위" to "↗", "왼쪽 아래" to "↙", "오른쪽 아래" to "↘",
        "왼쪽" to "←", "오른쪽" to "→", "위" to "↑", "아래" to "↓", "가운데" to "●",
    )

    /** @param where 어느 칸인지. @param arrow 그쪽을 가리키는 글자. @param note 무엇 옆에 있는지. */
    data class Seen(val where: String, val arrow: String, val note: String)

    /** 모델의 답을 읽습니다. 안 보였으면 null. */
    fun parse(reply: String): Seen? {
        val line = reply.trim().lines().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        val p = line.split('|').map { it.trim().trim('.', '"', '\'', '*') }
        if (!p[0].replace(" ", "").startsWith("있음")) return null
        val raw = p.getOrNull(1).orEmpty().replace(Regex("\\s+"), " ")
        // 긴 이름부터 맞춰야 "왼쪽 위" 가 "왼쪽" 으로 읽히지 않습니다.
        val where = ARROW.keys.firstOrNull { raw.contains(it) || raw.replace(" ", "").contains(it.replace(" ", "")) } ?: "가운데"
        return Seen(where, ARROW[where]!!, p.getOrNull(2).orEmpty().take(40))
    }

    /** 기록에 남길 한 줄. 다음에 물으면 여기서 답이 나옵니다. */
    fun note(target: String, s: Seen): String = "찾음 | $target" + (if (s.note.isNotEmpty()) " — ${s.note}" else "")

    fun say(target: String, s: Seen): String = "$target 찾았습니다. " + (if (s.where == "가운데") "바로 앞" else s.where) + (if (s.note.isNotEmpty()) ", ${s.note}" else "")
}
