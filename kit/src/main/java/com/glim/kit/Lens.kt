package com.glim.kit

/**
 * 렌즈에 올릴 글을 다룹니다 — 폭 재기, 자르기, 접기, 쪽 나누기.
 *
 * 렌즈는 가로 480 화소짜리 초록 한 색이고 글꼴은 고정폭입니다. 한글과 한자는 두 칸을
 * 먹으므로 글자 수가 아니라 칸 수로 셉니다. 모든 앱이 같은 자로 재야 줄이 맞습니다.
 */
object Lens {

    /** 본문 한 줄에 들어가는 칸. */
    const val COLS = 36
    /** 본문에 들어가는 줄. */
    const val LINES = 6

    /** 두 칸을 먹는 글자인지. */
    fun wide(c: Char): Boolean {
        val u = c.code
        return u in 0x1100..0x115F || u in 0x2E80..0xA4CF || u in 0xAC00..0xD7A3 ||
            u in 0xF900..0xFAFF || u in 0xFE30..0xFE4F || u in 0xFF00..0xFF60 || u in 0xFFE0..0xFFE6
    }

    fun width(s: String): Int { var n = 0; for (c in s) n += if (wide(c)) 2 else 1; return n }

    /** 칸에 맞게 자르고 끝에 … 를 붙입니다. */
    fun clip(s: String, cols: Int = COLS): String {
        if (cols <= 0) return ""
        if (width(s) <= cols) return s
        val sb = StringBuilder(); var n = 0
        for (c in s) {
            val w = if (wide(c)) 2 else 1
            if (n + w > cols - 1) break
            sb.append(c); n += w
        }
        return sb.toString().trimEnd() + "…"
    }

    /** 왼쪽 글과 오른쪽 글을 한 줄 양 끝에 둡니다. 모자라면 왼쪽을 자릅니다. */
    fun row(left: String, right: String, cols: Int = COLS): String {
        val r = clip(right, cols)
        val room = cols - width(r) - 1
        if (room <= 0) return r
        val l = clip(left, room)
        return l + " ".repeat(cols - width(l) - width(r)) + r
    }

    fun center(s: String, cols: Int = COLS): String {
        val t = clip(s, cols)
        return " ".repeat((cols - width(t)) / 2) + t
    }

    /**
     * 칸에 맞게 줄을 접습니다. 띄어쓰기에서 끊고, 한 낱말이 한 줄보다 길면 글자에서 끊습니다.
     * 줄바꿈은 지킵니다. 빈 줄 하나는 문단 사이로 남깁니다.
     */
    fun wrap(text: String, cols: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (para in text.replace("\r", "").split('\n')) {
            val words = para.trim().split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) { if (out.isNotEmpty() && out.last().isNotEmpty()) out.add(""); continue }
            var line = StringBuilder(); var n = 0
            for (word in words) {
                var w = word
                while (true) {
                    val ww = width(w)
                    val need = if (n == 0) ww else ww + 1
                    if (n + need <= cols) {
                        if (n > 0) { line.append(' '); n++ }
                        line.append(w); n += ww
                        break
                    }
                    if (n > 0) { out.add(line.toString()); line = StringBuilder(); n = 0; continue }
                    // 한 낱말이 줄보다 깁니다. 들어가는 만큼 끊습니다.
                    var cut = 0; var cw = 0
                    while (cut < w.length) {
                        val x = if (wide(w[cut])) 2 else 1
                        if (cw + x > cols) break
                        cw += x; cut++
                    }
                    if (cut == 0) cut = 1
                    out.add(w.substring(0, cut)); w = w.substring(cut)
                    if (w.isEmpty()) break
                }
            }
            if (n > 0) out.add(line.toString())
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out
    }

    /** 줄들을 쪽으로 나눕니다. 스크롤 대신 쪽을 넘깁니다. */
    fun pages(lines: List<String>, per: Int = LINES): List<List<String>> =
        if (lines.isEmpty()) emptyList() else lines.chunked(per.coerceAtLeast(1))

    /** 진행 막대. 0..1 을 칸 수만큼. */
    fun bar(frac: Double, cols: Int): String {
        val f = if (frac.isNaN()) 0.0 else frac.coerceIn(0.0, 1.0)
        val on = Math.round(f * cols).toInt()
        return "█".repeat(on) + "░".repeat(cols - on)
    }

    /** 쪽 표시. 3/7 처럼. 한 쪽뿐이면 비웁니다. */
    fun pageNo(i: Int, n: Int): String = if (n <= 1) "" else "${i + 1}/$n"

    /** 초를 1:05 또는 1:02:03 으로. */
    fun clock(seconds: Long): String {
        val s = if (seconds < 0) 0 else seconds
        val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
    }

    /** 소수 한 자리까지, 끝의 .0 은 뗍니다. */
    fun num(v: Double, digits: Int = 1): String {
        if (v.isNaN() || v.isInfinite()) return "–"
        val s = "%.${digits}f".format(v)
        return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    }
}
