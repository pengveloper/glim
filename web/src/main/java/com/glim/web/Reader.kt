package com.glim.web

/**
 * 읽기 엔진 — 긴 글을 렌즈 폭에 맞춰 미리 다 나눠 두고 쪽으로 넘깁니다.
 *
 * 시야 25도에서 글을 흘려 보내면 눈이 따라가지 못합니다. 기존 안경 브라우저가 가장 불편한
 * 지점이 그것이라, 여기서는 스크롤을 아예 없애고 쪽으로만 넘깁니다. 쪽은 미리 다 계산해 두어
 * 넘기는 데 기다림이 없습니다.
 *
 * 웹이든 안경에 받아 둔 HTML·텍스트·PDF든 이 엔진 하나를 같이 씁니다.
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Reader {

    /** 한 줄에 들어가는 칸. 한글은 두 칸이라 한국어로는 약 열여덟 자입니다. */
    const val COLS = 36

    /** 한 쪽에 올리는 줄. 아래쪽은 고개를 내려야 보이므로 넉넉히 두지 않습니다. */
    const val LINES = 7

    // ---- 글감 ----

    /** 추출한 글 한 편. [blocks] 는 읽는 차례대로입니다. */
    data class Doc(
        val title: String,
        val url: String,
        val blocks: List<Block>,
        /**
         * 본문에서 찾은 링크. 번호는 1부터이고, 본문 글 안에 `자세히[3]` 처럼 박혀 있습니다.
         * 포인터가 없는 기기라 커서를 옮기는 것보다 번호를 말하는 쪽이 빠릅니다.
         */
        val links: List<Link> = emptyList(),
        val site: String = "",
    )

    sealed interface Block {
        data class Head(val text: String) : Block
        data class Para(val text: String, val links: List<Int> = emptyList()) : Block
        data class Item(val text: String, val links: List<Int> = emptyList()) : Block
        data class Quote(val text: String) : Block
        data class Code(val text: String) : Block
    }

    data class Link(val n: Int, val text: String, val href: String)

    // ---- 폭 재기 ----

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
     * 한 줄 [max]칸에 맞춰 나눕니다. 낱말 가운데서 끊지 않되, 한 낱말이 한 줄보다 길면
     * 그때만 끊습니다. 한국어는 낱말 사이 빈칸이 드물어 붙은 글도 칸에 맞춰 끊습니다.
     */
    fun wrap(text: String, max: Int = COLS): List<String> {
        if (max < 2) return listOf(text)
        val out = ArrayList<String>()
        for (para in text.replace("\r\n", "\n").split("\n")) {
            if (para.isBlank()) continue
            var cur = StringBuilder()
            for (word in para.trim().split(' ').filter { it.isNotEmpty() }) {
                val join = if (cur.isEmpty()) word else "$cur $word"
                if (width(join) <= max) { cur = StringBuilder(join); continue }
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur = StringBuilder() }
                var rest = word
                while (width(rest) > max) {
                    var cut = 0; var w = 0
                    while (cut < rest.length && w + cols(rest[cut]) <= max) { w += cols(rest[cut]); cut++ }
                    if (cut == 0) cut = 1
                    out.add(rest.substring(0, cut))
                    rest = rest.substring(cut)
                }
                cur = StringBuilder(rest)
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
        }
        return out
    }

    // ---- 쪽 짜기 ----

    /** 렌즈에 그대로 올라가는 한 줄. [kind] 로 글자 모양을 바꿉니다. */
    data class Line(val text: String, val kind: Kind = Kind.BODY)

    enum class Kind { HEAD, BODY, ITEM, QUOTE, CODE, GAP }

    data class Page(val lines: List<Line>, val at: Int, val of: Int)

    /**
     * 글 한 편을 쪽으로 나눕니다. 제목 줄이 쪽 맨 아래에 혼자 떨어지지 않게 다음 쪽으로 넘깁니다.
     */
    fun paginate(doc: Doc, cols: Int = COLS, per: Int = LINES): List<Page> {
        val lines = ArrayList<Line>()
        for ((i, b) in doc.blocks.withIndex()) {
            if (i > 0) lines.add(Line("", Kind.GAP))
            when (b) {
                is Block.Head -> wrap(b.text, cols).forEach { lines.add(Line(it, Kind.HEAD)) }
                is Block.Para -> wrap(b.text, cols).forEach { lines.add(Line(it, Kind.BODY)) }
                is Block.Item -> wrap("· " + b.text, cols).forEach { lines.add(Line(it, Kind.ITEM)) }
                is Block.Quote -> wrap(b.text, cols).forEach { lines.add(Line(it, Kind.QUOTE)) }
                is Block.Code -> b.text.split("\n").forEach { raw ->
                    // 코드는 끊지 않고 넘치면 그대로 둡니다. 줄이 바뀌면 뜻이 달라집니다.
                    lines.add(Line(if (width(raw) > cols) raw.take(cols) + "…" else raw, Kind.CODE))
                }
            }
        }
        while (lines.isNotEmpty() && lines.first().kind == Kind.GAP) lines.removeAt(0)
        while (lines.isNotEmpty() && lines.last().kind == Kind.GAP) lines.removeAt(lines.size - 1)
        if (lines.isEmpty()) return listOf(Page(emptyList(), 1, 1))

        val pages = ArrayList<List<Line>>()
        var i = 0
        while (i < lines.size) {
            var end = minOf(i + per, lines.size)
            // 쪽 끝이 빈 줄이면 버리고, 제목 한 줄만 남으면 다음 쪽으로 넘깁니다.
            if (end < lines.size && lines[end - 1].kind == Kind.HEAD) {
                var back = end - 1
                while (back > i && lines[back - 1].kind == Kind.HEAD) back--
                if (back > i) end = back
            }
            var slice = lines.subList(i, end).toMutableList()
            while (slice.isNotEmpty() && slice.last().kind == Kind.GAP) slice.removeAt(slice.size - 1)
            if (slice.isEmpty()) { i = end; continue }
            pages.add(slice)
            i = end
        }
        return pages.mapIndexed { n, l -> Page(l, n + 1, pages.size) }
    }

    // ---- 번호로 링크 고르기 ----

    fun link(doc: Doc, n: Int): Link? = doc.links.firstOrNull { it.n == n }

    /** 지금 쪽에 번호가 붙은 링크만 추립니다. */
    fun linksOn(doc: Doc, page: Page): List<Link> {
        val shown = page.lines.joinToString(" ") { it.text }
        return doc.links.filter { shown.contains("[${it.n}]") }
    }

    // ---- 읽는 데 걸리는 시간 ----

    /** 분당 한국어 약 500자, 로마자 약 230낱말로 어림합니다. */
    fun minutes(doc: Doc): Int {
        var k = 0
        var w = 0
        for (b in doc.blocks) {
            val t = when (b) {
                is Block.Head -> b.text; is Block.Para -> b.text; is Block.Item -> b.text
                is Block.Quote -> b.text; is Block.Code -> b.text
            }
            for (c in t) if (cols(c) == 2) k++
            w += t.split(' ').count { it.isNotBlank() && it.none { ch -> cols(ch) == 2 } }
        }
        val mins = k / 500.0 + w / 230.0
        return maxOf(1, Math.round(mins).toInt())
    }
}
