package com.glim.caption

/**
 * 말을 받아 적어 렌즈에 흘립니다 — 번역하지 않고 그대로.
 *
 * 해외 안경에서는 라이브 캡션이 가장 많이 쓰이는 기능인데 한국어판이 없습니다.
 * 라이브 통역과 다른 앱입니다. 통역은 **다른 말**을 옮기는 것이고, 자막은 **같은 말**을
 * 글로 보는 것입니다. 쓰는 자리가 다릅니다 — 시끄러운 식당, 마스크 쓴 상대, 웅얼거리는
 * 강연, 잘 안 들리는 귀.
 *
 * 어려운 자리는 셋입니다.
 *
 * **끊기지 않게 이어 듣기.** 안드로이드 받아 적기는 한 마디가 끝나면 스스로 멈춥니다.
 * 강연은 삼십 분을 이어집니다. 멈출 때마다 다시 켜야 하는데, 그 사이에 들린 말은
 * 사라집니다. 그래서 중간 결과를 계속 받아 두고, 다시 켜지는 틈을 글로 메웁니다.
 *
 * **중간 결과가 뒤집히는 것.** 받아 적기는 말하는 중에 앞서 적은 것을 고칩니다.
 * "그래서 제가" 가 "그래서 제가 어제" 가 되었다가 "그래서 제주도" 가 되기도 합니다.
 * 그걸 그대로 렌즈에 흘리면 글자가 춤춰서 읽을 수가 없습니다. 그래서 **굳은 부분**과
 * **아직 흔들리는 부분**을 갈라, 굳은 것만 위로 올려 쌓습니다.
 *
 * **지난 줄 되짚기.** 한 줄을 놓치면 되짚어야 하는데, 그 사이에도 말은 이어집니다.
 * 되짚는 동안 새 말은 뒤에 쌓아 두고, 돌아오면 따라잡습니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Flow {

    /** 한 줄에 들어가는 칸. 한글은 두 칸입니다. */
    const val COLS = 36

    /** 한 화면에 올리는 줄. */
    const val LINES = 6

    /** 들고 있는 줄 수. 되짚기는 이만큼까지만 됩니다. */
    const val KEEP = 300

    /**
     * 이만큼 조용하면 말한 사람이 바뀌었거나 문단이 끊긴 것으로 봅니다(ms).
     * 더 짧게 잡으면 숨 고르는 자리마다 줄이 끊깁니다.
     */
    const val GAP_MS = 2500L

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

    /**
     * 한 덩이의 말. [firm] 은 더 안 바뀔 것으로 본 부분, [loose] 는 아직 흔들리는 부분입니다.
     */
    data class Said(val firm: String, val loose: String = "", val at: Long = 0, val mark: Boolean = false) {
        val whole: String get() = (firm + " " + loose).trim()
    }

    data class State(
        /** 지나간 덩이들. 오래된 것이 앞입니다. */
        val past: List<Said> = emptyList(),
        /** 지금 듣고 있는 덩이. */
        val now: Said = Said(""),
        /** 되짚어 보는 자리. -1 이면 맨 끝(지금)을 봅니다. */
        val look: Int = -1,
        val lastAt: Long = 0,
    ) {
        val reading: Boolean get() = look >= 0
    }

    /**
     * 굳은 부분을 찾습니다.
     *
     * 받아 적기가 고치는 것은 거의 늘 **마지막 몇 낱말**입니다. 앞쪽은 한 번 적히면
     * 그대로 남습니다. 그래서 마지막 [soft] 낱말만 흔들리는 것으로 두고 나머지를
     * 올려 보냅니다. 둘로 가르는 자리는 낱말 사이입니다 — 글자 가운데서 자르면
     * 한글이 깨져 보입니다.
     */
    fun split(said: String, soft: Int = 2): Pair<String, String> {
        val words = said.trim().split(' ').filter { it.isNotEmpty() }
        if (words.size <= soft) return "" to words.joinToString(" ")
        val cut = words.size - soft
        return words.take(cut).joinToString(" ") to words.drop(cut).joinToString(" ")
    }

    /**
     * 중간 결과가 들어왔습니다.
     *
     * 오래 조용했으면 앞 덩이를 닫고 새 덩이를 엽니다 — 말한 사람이 바뀌었거나
     * 문단이 끊긴 자리입니다.
     */
    fun hearing(st: State, said: String, now: Long): State {
        val quiet = st.lastAt > 0 && now - st.lastAt > GAP_MS
        val base = if (quiet && st.now.whole.isNotBlank()) close(st, now).copy(lastAt = now) else st
        val (firm, loose) = split(said)
        return base.copy(
            now = Said(firm, loose, base.now.at.takeIf { it > 0 } ?: now, quiet),
            lastAt = now,
        )
    }

    /** 한 마디가 끝났습니다. 통째로 굳혀 올립니다. */
    fun heard(st: State, said: String, now: Long): State {
        val t = said.trim()
        if (t.isBlank()) return st.copy(lastAt = now)
        return close(st.copy(now = Said(t, "", st.now.at.takeIf { it > 0 } ?: now, st.now.mark)), now)
    }

    /** 지금 덩이를 지나간 것으로 넘깁니다. */
    internal fun close(st: State, now: Long): State {
        val t = st.now.whole
        if (t.isBlank()) return st.copy(now = Said(""))
        val past = (st.past + st.now.copy(firm = t, loose = "")).takeLast(KEEP)
        return st.copy(past = past, now = Said(""), lastAt = now)
    }

    /** 받아 적기가 멈췄다 다시 켜지는 틈. 지금 덩이를 닫아 글자가 사라지지 않게 합니다. */
    fun broke(st: State, now: Long): State = close(st, now)

    // ---- 되짚기 ----

    /** 한 덩이 뒤로. */
    fun back(st: State): State {
        val all = lines(st)
        if (all.isEmpty()) return st
        val cur = if (st.look < 0) all.size else st.look
        return st.copy(look = (cur - 1).coerceAtLeast(0))
    }

    /** 한 덩이 앞으로. 끝까지 가면 다시 지금을 따라갑니다. */
    fun forward(st: State): State {
        if (st.look < 0) return st
        val all = lines(st)
        val next = st.look + 1
        return if (next >= all.size) st.copy(look = -1) else st.copy(look = next)
    }

    /** 되짚기를 그만두고 지금으로. */
    fun live(st: State): State = st.copy(look = -1)

    /** 모두 지웁니다. 다음 자리로 옮길 때 씁니다. */
    fun clear(st: State): State = State()

    // ---- 렌즈 ----

    /** 지나간 덩이와 지금 덩이를 한 줄씩으로 편 것. */
    internal fun lines(st: State, max: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (s in st.past) {
            if (s.mark && out.isNotEmpty()) out.add("")   // 말이 끊긴 자리에 빈 줄
            out.addAll(wrap(s.firm, max))
        }
        if (st.now.whole.isNotBlank()) {
            if (st.now.mark && out.isNotEmpty()) out.add("")
            out.addAll(wrap(st.now.whole, max))
        }
        return out
    }

    /**
     * 렌즈에 올릴 줄들.
     *
     * 말이 이어지는 동안에는 **맨 아래**가 지금입니다. 새 말이 아래에서 올라오고 위로
     * 밀려 올라갑니다. 되짚는 중에는 고른 자리가 가운데 옵니다.
     */
    fun view(st: State, rows: Int = LINES, max: Int = COLS): List<String> {
        val all = lines(st, max)
        if (all.isEmpty()) return emptyList()
        if (st.look < 0) return all.takeLast(rows)
        val top = (st.look - rows / 2).coerceIn(0, maxOf(0, all.size - rows))
        return all.drop(top).take(rows)
    }

    /** 되짚는 중일 때, 보이는 줄 가운데 몇 번째가 고른 줄인지. 아니면 -1. */
    fun mark(st: State, rows: Int = LINES, max: Int = COLS): Int {
        if (st.look < 0) return -1
        val all = lines(st, max)
        val top = (st.look - rows / 2).coerceIn(0, maxOf(0, all.size - rows))
        return st.look - top
    }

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

    /** 아랫줄. 얼마나 받아 적었는지와 지금 무엇을 하는지. */
    fun foot(st: State, listening: Boolean): String {
        val n = lines(st).count { it.isNotBlank() }
        return when {
            st.reading -> "되짚는 중 ${st.look + 1} / $n · 탭: 지금으로"
            listening -> "$n 줄 · 뒤로 쓸기: 되짚기 · 길게: 멈춤"
            else -> "멈춤 · 탭: 다시 듣기"
        }
    }
}
