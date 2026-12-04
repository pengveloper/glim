package com.glim.ask

/**
 * 렌즈에 올릴 카드 한 장과, 그 폭에 맞춰 글을 나누는 일.
 *
 * 도파관 화면은 폭이 480이고 초록 한 색입니다. 글을 흘려 보내면 시야 25도에서 눈이
 * 따라가지 못하므로, 보내기 전에 줄을 다 나눠 두고 쪽으로 넘깁니다.
 * 한글·한자·가나는 로마자의 두 칸을 차지하므로 글자 수가 아니라 칸 수로 셉니다.
 */
object Lens {

    /** 렌즈에 한 번에 띄우는 줄 수. 이보다 길면 쪽으로 나눕니다. */
    const val LINES = 6

    data class Card(
        val head: String,
        val title: String,
        val lines: List<String> = emptyList(),
        val foot: String = "",
        /** 지금 주의를 끌어야 하는 상태(듣는 중, 잘못됨). 윗줄이 밝아집니다. */
        val hot: Boolean = false,
        /** 글이 아직 오는 중이면 끝에 깜빡이는 칸을 붙입니다. */
        val caret: Boolean = false,
        /** 찍은 사진을 함께 보여 줄 때. */
        val showShot: Boolean = false,
        /** 0..1 이면 막대를 그립니다. 음수면 안 그립니다. */
        val bar: Float = -1f,
    )

    /** 한 글자가 차지하는 칸 수. */
    fun cols(c: Char): Int {
        val code = c.code
        return when {
            code in 0x1100..0x115F -> 2            // 한글 자모
            code in 0x2E80..0xA4CF -> 2            // 한자·가나·부수
            code in 0xAC00..0xD7A3 -> 2            // 한글 음절
            code in 0xF900..0xFAFF -> 2            // 한자 호환
            code in 0xFE30..0xFE6F -> 2
            code in 0xFF00..0xFF60 -> 2            // 전각
            code in 0xFFE0..0xFFE6 -> 2
            else -> 1
        }
    }

    fun width(s: String): Int = s.sumOf { cols(it) }

    /**
     * [text]를 한 줄 [maxCols]칸에 맞춰 나눕니다. 낱말 가운데서 끊지 않되,
     * 한 낱말이 한 줄보다 길면 그때만 끊습니다. 글쓴이가 넣은 줄바꿈은 지킵니다.
     */
    fun wrap(text: String, maxCols: Int): List<String> {
        if (maxCols < 2) return listOf(text)
        val out = ArrayList<String>()
        for (para in text.replace("\r\n", "\n").split("\n")) {
            if (para.isBlank()) { out.add(""); continue }
            var cur = StringBuilder()
            for (word in para.trim().split(" ").filter { it.isNotEmpty() }) {
                val join = if (cur.isEmpty()) word else "${cur} $word"
                if (width(join) <= maxCols) { cur = StringBuilder(join); continue }
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur = StringBuilder() }
                var rest = word
                while (width(rest) > maxCols) {
                    var cut = 0
                    var w = 0
                    while (cut < rest.length && w + cols(rest[cut]) <= maxCols) { w += cols(rest[cut]); cut++ }
                    if (cut == 0) cut = 1
                    out.add(rest.substring(0, cut))
                    rest = rest.substring(cut)
                }
                cur = StringBuilder(rest)
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
        }
        // 끝에 붙은 빈 줄은 버립니다.
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out
    }

    /** 나눈 줄을 [LINES]줄씩 쪽으로 묶습니다. */
    fun pages(lines: List<String>, per: Int = LINES): List<List<String>> =
        if (lines.isEmpty()) listOf(emptyList()) else lines.chunked(per)

    /** 답이 오는 중에는 마지막 쪽을 보여 줍니다. 읽는 자리가 저절로 따라옵니다. */
    fun tail(lines: List<String>, per: Int = LINES): List<String> =
        if (lines.size <= per) lines else lines.takeLast(per)

    /** 막대. 렌즈에서는 네모 글자가 선보다 또렷합니다. */
    fun bar(v: Float, cells: Int = 20): String {
        val on = (v.coerceIn(0f, 1f) * cells).toInt()
        return "■".repeat(on) + "□".repeat(cells - on)
    }
}
