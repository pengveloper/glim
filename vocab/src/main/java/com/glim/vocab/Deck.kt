package com.glim.vocab

/**
 * 단어장 — 잊을 만할 때 다시 묻습니다.
 *
 * 카드를 다섯 칸에 나눠 둡니다(라이트너 방식). 맞히면 다음 칸으로 가서 더 오래 뒤에
 * 다시 나오고, 틀리면 첫 칸으로 돌아옵니다. 아는 것은 덜 보고 모르는 것을 더 봅니다.
 *
 * 안경에서는 고개로 답합니다. 끄덕이면 "안다", 가로저으면 "모른다". 버스 손잡이를
 * 잡고 있어도, 설거지를 하면서도 됩니다.
 */
object Deck {

    private const val DAY = 86_400_000L
    /** 칸마다 다시 묻기까지의 사이. 첫 칸은 십 분 — 방금 틀린 것은 금방 다시 봅니다. */
    val WAIT = longArrayOf(10 * 60_000L, 1 * DAY, 3 * DAY, 7 * DAY, 16 * DAY)

    /** @param box 0..4. @param due 이때부터 다시 묻습니다. */
    data class Card(val front: String, val back: String, val box: Int = 0, val due: Long = 0, val seen: Int = 0, val missed: Int = 0)

    /** 지금 물어볼 차례인 것들. 오래 기다린 것, 아래 칸의 것부터. */
    fun due(all: List<Card>, now: Long): List<Card> = all.filter { it.due <= now }.sortedWith(compareBy<Card> { it.box }.thenBy { it.due })

    fun answer(c: Card, knew: Boolean, now: Long): Card {
        val box = if (knew) (c.box + 1).coerceAtMost(WAIT.size - 1) else 0
        return c.copy(box = box, due = now + WAIT[box], seen = c.seen + 1, missed = c.missed + if (knew) 0 else 1)
    }

    fun replace(all: List<Card>, c: Card): List<Card> = all.map { if (it.front == c.front) c else it }

    /** 새 낱말을 더합니다. 이미 있는 낱말은 그대로 둡니다(배운 정도를 지우지 않게). */
    fun merge(all: List<Card>, more: List<Pair<String, String>>, now: Long): List<Card> {
        val have = all.map { it.front.lowercase() }.toHashSet()
        val add = more.filter { it.first.isNotBlank() && it.second.isNotBlank() && have.add(it.first.trim().lowercase()) }
            .map { Card(it.first.trim(), it.second.trim(), due = now) }
        return all + add
    }

    fun write(all: List<Card>): String = all.joinToString("\n") { listOf(it.front, it.back, it.box, it.due, it.seen, it.missed).joinToString("\t") { f -> f.toString().replace('\t', ' ').replace('\n', ' ') } }

    fun read(s: String?): List<Card> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 2 || p[0].isBlank()) null
        else Card(p[0], p[1], p.getOrNull(2)?.toIntOrNull()?.coerceIn(0, WAIT.size - 1) ?: 0, p.getOrNull(3)?.toLongOrNull() ?: 0,
            p.getOrNull(4)?.toIntOrNull() ?: 0, p.getOrNull(5)?.toIntOrNull() ?: 0)
    }

    /** 칸마다 몇 장인지. */
    fun boxes(all: List<Card>): List<Int> = (0 until WAIT.size).map { b -> all.count { it.box == b } }

    /** 다음 카드가 나올 때까지. */
    fun nextIn(all: List<Card>, now: Long): String {
        val t = all.minOfOrNull { it.due } ?: return ""
        val ms = t - now
        return when {
            ms <= 0 -> "지금"
            ms < 3_600_000L -> "${(ms + 59_999) / 60_000}분 뒤"
            ms < DAY -> "${ms / 3_600_000L}시간 뒤"
            else -> "${ms / DAY}일 뒤"
        }
    }

    /** 처음 켰을 때 넣어 두는 낱말. 이름표 앱에서 모은 낱말이 여기에 더해집니다. */
    val STARTER = listOf(
        "umbrella" to "우산", "receipt" to "영수증", "stairs" to "계단", "elevator" to "엘리베이터", "pharmacy" to "약국",
        "intersection" to "교차로", "crosswalk" to "횡단보도", "sidewalk" to "인도", "faucet" to "수도꼭지", "outlet" to "콘센트",
        "charger" to "충전기", "stapler" to "스테이플러", "drawer" to "서랍", "shelf" to "선반", "pillow" to "베개",
        "blanket" to "담요", "kettle" to "주전자", "chopsticks" to "젓가락", "ladle" to "국자", "cutting board" to "도마",
        "refrigerator" to "냉장고", "trash can" to "쓰레기통", "broom" to "빗자루", "detergent" to "세제", "hanger" to "옷걸이",
        "mirror" to "거울", "curtain" to "커튼", "ceiling" to "천장", "wallet" to "지갑", "backpack" to "배낭",
    )
}
