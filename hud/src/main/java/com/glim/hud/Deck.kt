package com.glim.hud

/**
 * 렌즈에 쌓이는 알림 뭉치 — 묶고, 줄이고, 때가 되면 치웁니다.
 *
 * 단톡방에서 메시지 다섯 개가 연달아 오면, 눈앞에 카드가 다섯 번 뜨는 게 아니라 한 장이
 * "5개" 로 바뀌어야 합니다. 기존 HUD 커넥터는 알림을 그대로 흘려 보내서 대화가 시작되면
 * 아무것도 못 합니다. 여기서는 같은 앱의 같은 상대를 한 장으로 묶습니다.
 *
 * 카드는 스스로 사라집니다. 안경에서 알림을 손으로 지우는 일은 번거롭습니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Deck {

    /** 한 화면에 올리는 줄. 아래쪽은 고개를 내려야 보이므로 넉넉히 두지 않습니다. */
    const val LINES = 5

    /** 한 줄에 들어가는 칸. 한글은 두 칸입니다. */
    const val COLS = 36

    /** 카드 하나가 스스로 사라지기까지(ms). */
    const val LIVE_MS = 25_000L

    /** 쌓아 두는 카드 수. 이보다 많으면 오래된 것부터 버립니다. */
    const val KEEP = 12

    /**
     * 묶인 카드 하나.
     *
     * @param last  가장 늦게 온 알림
     * @param count 이 카드에 묶인 알림 수
     */
    data class Card(
        val group: String,
        val last: Note.Item,
        val count: Int = 1,
        val at: Long = 0,
    ) {
        val app: String get() = last.app
        val who: String get() = last.label.ifBlank { last.app.substringAfterLast('.') }
    }

    /**
     * 묶는 이름. 같은 앱의 같은 제목(대개 상대 이름이나 방 이름)은 한 장입니다.
     * 제목이 없으면 앱 하나로 묶습니다.
     */
    fun groupOf(n: Note.Item): String =
        if (n.title.isBlank()) n.app else n.app + "\u0000" + n.title

    /** 새 알림을 넣습니다. 같은 묶음이 있으면 갈아 끼우고 수를 올립니다. */
    fun put(cards: List<Card>, n: Note.Item, now: Long): List<Card> {
        val g = groupOf(n)
        val old = cards.firstOrNull { it.group == g }
        val fresh = Card(g, n, (old?.count ?: 0) + 1, now)
        // 새 카드가 맨 앞으로. 눈앞에는 가장 늦게 온 것이 떠야 합니다.
        return (listOf(fresh) + cards.filter { it.group != g }).take(KEEP)
    }

    /** 시간이 다 된 카드를 치웁니다. */
    fun sweep(cards: List<Card>, now: Long, live: Long = LIVE_MS): List<Card> =
        cards.filter { now - it.at < live }

    /** 한 장을 손으로 치웁니다. */
    fun drop(cards: List<Card>, group: String): List<Card> = cards.filter { it.group != group }

    // ---- 렌즈에 그리기 ----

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

    /** 폭에 맞춰 자릅니다. 넘치면 뒤에 … 를 붙입니다. */
    fun clip(s: String, max: Int = COLS): String {
        if (width(s) <= max) return s
        val b = StringBuilder()
        var w = 0
        for (c in s) {
            val cw = cols(c)
            if (w + cw > max - 1) break
            b.append(c); w += cw
        }
        return b.toString() + "…"
    }

    /** 폭에 맞춰 줄을 접습니다. */
    fun wrap(s: String, max: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (para in s.split('\n')) {
            var line = StringBuilder()
            var w = 0
            for (word in para.split(' ')) {
                val ww = width(word)
                if (ww > max) {
                    // 한 낱말이 한 줄보다 길면 글자 단위로 끊습니다.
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
        return if (out.isEmpty()) listOf("") else out
    }

    /** 카드 한 장을 렌즈에 올릴 줄들로. 제목 한 줄, 본문 나머지. */
    fun lines(c: Card, max: Int = COLS, rows: Int = LINES): List<String> {
        val out = ArrayList<String>()
        val head = buildString {
            append(c.last.title.ifBlank { c.who })
            if (c.count > 1) append(" (${c.count})")
        }
        out.add(clip(head, max))
        for (l in wrap(c.last.body, max)) {
            if (out.size >= rows) break
            out.add(l)
        }
        return out
    }

    /** 여러 장을 목록으로. 뒤에 쌓인 것들을 훑을 때 씁니다. */
    fun list(cards: List<Card>, pick: Int, max: Int = COLS, rows: Int = LINES): List<String> {
        if (cards.isEmpty()) return listOf("온 알림이 없습니다.")
        val from = (pick / rows) * rows
        return cards.drop(from).take(rows).mapIndexed { i, c ->
            val mark = if (from + i == pick) "▸ " else "  "
            val n = if (c.count > 1) " (${c.count})" else ""
            mark + clip(c.who + " · " + c.last.title.ifBlank { c.last.body } + n, max - 2)
        }
    }
}
