package com.glim.cue

/**
 * 대본을 렌즈 쪽으로 나누고, **지금 어디를 읽고 있는지** 말소리로 따라갑니다.
 *
 * 기존 프롬프터는 속도를 미리 정해 놓고 글을 밀어 올립니다. 그러면 쓰는 사람이 글을
 * 쫓아가거나 글을 기다리게 됩니다. 무대에서 한 번 어긋나면 되돌릴 수가 없습니다.
 *
 * 여기서는 거꾸로 합니다. 말한 낱말을 받아 적어 대본의 어디쯤인지 찾고, 그 자리에
 * 맞춰 글을 올립니다. 말을 멈추면 글도 멈추고, 한 문단을 건너뛰면 글도 건너뜁니다.
 * 안경은 입 앞에 마이크가 다섯 개 있어 이게 됩니다.
 *
 * 받아 적기는 자주 틀립니다. 그래서 낱말을 **그대로** 맞추지 않습니다. 조사가 다르거나
 * 끝이 뭉개져도 같은 낱말로 보고, 여러 낱말이 이어서 맞을 때만 자리를 옮깁니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Cue {

    /** 한 줄에 들어가는 칸. 한글은 두 칸입니다. */
    const val COLS = 34

    /** 한 화면에 올리는 줄. 읽는 줄 하나와 다음 줄들. */
    const val LINES = 5

    /** 자리를 옮기려면 이만큼은 이어서 맞아야 합니다. 하나만 맞는 것은 우연입니다. */
    const val NEED = 2

    /** 앞으로 이만큼까지 찾아봅니다. 한 번에 이보다 많이 건너뛰지는 않습니다. */
    const val AHEAD = 50

    /** 뒤로는 이만큼까지만. 같은 낱말이 되풀이될 때 뒤로 끌려가지 않게 합니다. */
    const val BACK = 6

    // ---- 대본 다듬기 ----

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
     * 맞춰 보려고 낱말을 민둥하게 만듭니다. 문장 부호와 빈칸을 떼고 소문자로.
     * 받아 적은 글에는 쉼표도 따옴표도 없습니다.
     */
    fun bare(w: String): String = buildString {
        for (c in w.lowercase()) {
            if (c.isLetterOrDigit()) append(c)
        }
    }

    /**
     * 두 낱말이 같은 것으로 볼 만한지.
     *
     * 한국어는 조사가 붙습니다 — 대본의 "회의를" 을 받아 적기가 "회의" 로 내놓는 일이
     * 흔합니다. 그래서 둘 중 하나가 다른 하나로 시작하고 두 글자 이상이면 같게 봅니다.
     * 한 글자짜리는 우연히 맞을 일이 너무 많아 그대로 맞을 때만 봅니다.
     */
    fun same(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        if (a.length < 2 || b.length < 2) return false
        return a.startsWith(b) || b.startsWith(a)
    }

    /** 대본을 낱말로 가릅니다. 맞춰 보는 데 쓰는 민둥한 꼴입니다. */
    fun words(script: String): List<String> =
        script.split(Regex("\\s+")).map { bare(it) }.filter { it.isNotEmpty() }

    // ---- 줄과 쪽 ----

    /**
     * 한 줄과, 그 줄이 대본의 몇 번째 낱말부터 몇 번째까지인지.
     * 지금 읽는 낱말이 어느 줄인지 찾는 데 씁니다.
     */
    data class Line(val text: String, val from: Int, val to: Int)

    /**
     * 대본을 렌즈 폭에 맞춰 줄로 나눕니다. 낱말 번호도 함께 셉니다.
     * 빈 낱말(문장 부호만 있는 토막)은 세지 않습니다 — [words] 와 셈이 맞아야 합니다.
     */
    fun lines(script: String, max: Int = COLS): List<Line> {
        val out = ArrayList<Line>()
        var n = 0
        for (para in script.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if (para.isBlank()) { out.add(Line("", n, n)); continue }
            var buf = StringBuilder()
            var w = 0
            var from = n
            for (raw in para.split(Regex("\\s+")).filter { it.isNotBlank() }) {
                val counts = bare(raw).isNotEmpty()
                val ww = width(raw)
                val add = if (buf.isEmpty()) ww else ww + 1
                if (w + add > max && buf.isNotEmpty()) {
                    out.add(Line(buf.toString(), from, n))
                    buf = StringBuilder(); w = 0; from = n
                }
                if (buf.isNotEmpty()) { buf.append(' '); w += 1 }
                buf.append(raw); w += ww
                if (counts) n++
            }
            if (buf.isNotEmpty()) out.add(Line(buf.toString(), from, n))
        }
        if (out.isEmpty()) out.add(Line("", 0, 0))
        return out
    }

    /** [at] 번째 낱말이 몇 번째 줄인지. */
    fun lineOf(lines: List<Line>, at: Int): Int {
        for ((i, l) in lines.withIndex()) if (at < l.to) return i
        return maxOf(0, lines.size - 1)
    }

    /**
     * 렌즈에 올릴 줄들. 읽는 줄을 **위에서 둘째**에 둡니다. 맨 위에 두면 다음 줄만
     * 보이고 방금 읽은 줄이 안 보여 말이 꼬였을 때 되짚을 수가 없습니다.
     *
     * @return 올릴 줄들과, 그중 몇 번째가 읽는 줄인지
     */
    fun view(lines: List<Line>, at: Int, rows: Int = LINES): Pair<List<Line>, Int> {
        if (lines.isEmpty()) return emptyList<Line>() to 0
        val cur = lineOf(lines, at)
        var top = cur - 1
        if (top < 0) top = 0
        if (top + rows > lines.size) top = maxOf(0, lines.size - rows)
        return lines.drop(top).take(rows) to (cur - top)
    }

    // ---- 따라가기 ----

    /**
     * 말한 낱말을 보고 대본에서 지금 자리를 찾습니다.
     *
     * @param script 대본 낱말(민둥한 꼴)
     * @param heard  방금 받아 적은 낱말(민둥한 꼴). 뒤쪽이 최근입니다
     * @param from   지금 자리 — 여기까지는 읽은 것으로 봅니다
     * @return 새 자리. 못 찾으면 [from] 그대로
     */
    fun locate(
        script: List<String>, heard: List<String>, from: Int,
        ahead: Int = AHEAD, back: Int = BACK,
    ): Int {
        if (script.isEmpty() || heard.isEmpty()) return from
        val lo = maxOf(0, from - back)
        val hi = minOf(script.size, from + ahead)

        var best = from
        var bestScore = 0
        // p 는 "여기까지 읽었다" 는 자리입니다. 그 앞 몇 낱말이 방금 들은 것과 맞는지 봅니다.
        for (p in lo..hi) {
            val len = minOf(4, heard.size, p)
            if (len == 0) continue
            var score = 0
            for (i in 1..len) {
                if (same(script[p - i], heard[heard.size - i])) score++ else break
            }
            // 점수가 같으면 더 멀리 간 자리를 고릅니다. 프롬프터는 앞으로 가야 합니다.
            if (score > bestScore || (score == bestScore && score > 0 && p > best)) {
                best = p; bestScore = score
            }
        }
        val need = if (heard.size == 1) 1 else NEED
        return if (bestScore >= need) best else from
    }

    /**
     * 받아 적기가 주는 글에서 마지막 몇 낱말만 꺼냅니다. 앞쪽은 이미 쓴 것이라
     * 다시 맞춰 봐야 자리만 헷갈립니다.
     */
    fun tail(said: String, n: Int = 6): List<String> {
        val ws = words(said)
        return if (ws.size <= n) ws else ws.subList(ws.size - n, ws.size)
    }

    /** 다 읽었는지. 끝 낱말 가까이 오면 마칩니다. */
    fun done(script: List<String>, at: Int): Boolean = script.isNotEmpty() && at >= script.size

    /** 얼마나 읽었는지, 백 분율. 아랫줄에 띄웁니다. */
    fun percent(script: List<String>, at: Int): Int =
        if (script.isEmpty()) 0 else (at.coerceIn(0, script.size) * 100 / script.size)

    /**
     * 남은 말이 몇 초쯤인지. 한국어를 또박또박 읽으면 1분에 300 낱말쯤입니다.
     * 발표 시간을 가늠하는 데 씁니다.
     */
    fun secondsLeft(script: List<String>, at: Int, perMinute: Int = 300): Int {
        val left = (script.size - at).coerceAtLeast(0)
        return left * 60 / perMinute.coerceAtLeast(1)
    }

    fun clock(seconds: Int): String {
        val m = seconds / 60
        val s = seconds % 60
        return "$m:" + if (s < 10) "0$s" else "$s"
    }
}
