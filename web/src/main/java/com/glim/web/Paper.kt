package com.glim.web

/**
 * 받아 둔 문서를 읽기 엔진이 쓸 글감으로 되흘립니다.
 *
 * PDF 는 종이에 맞춰 줄이 끊긴 글입니다. 그 줄을 그대로 렌즈에 올리면 서른여섯 칸 폭에서
 * 두 줄씩 토막나고, 쪽마다 같은 머리글이 끼어들고, 쪽 번호가 문장 사이에 박힙니다.
 * 그래서 줄을 한 번 풀어 문단으로 되돌린 뒤에 다시 나눕니다.
 *
 * 여기서 하는 일:
 *
 *   - 쪽마다 되풀이되는 머리글·꼬리글을 찾아 버립니다(숫자만 다른 줄도 같은 줄로 봅니다)
 *   - 종이 폭에 맞춰 끊긴 줄을 문단으로 다시 잇습니다
 *   - 줄 끝에서 잘린 낱말(`infor-` + `mation`)을 붙입니다
 *   - 제목·목록·따온 글을 가려냅니다
 *   - 한글끼리 이을 때는 빈칸을 넣지 않습니다. 넣으면 낱말이 벌어집니다
 *
 * 추출 자체(PDF 에서 글자 뽑기, 파일 읽기)는 안드로이드 쪽에 있고, 여기는 뽑아 온 글만
 * 다룹니다. 그래서 기기 없이 시험합니다.
 */
object Paper {

    /** 되풀이되는 머리글·꼬리글을 찾을 때 쪽 위아래로 살펴보는 줄 수. */
    private const val EDGE = 3

    /** 종이 한 쪽에서 가장 긴 줄의 몇 할까지를 "꽉 찬 줄"로 볼지. 그보다 짧으면 문단이 끝난 줄. */
    private const val FULL = 0.76

    // ---- 들어오는 문 ----

    /**
     * PDF 처럼 쪽으로 나뉘어 들어온 글. [pages] 는 쪽 하나가 글 한 덩이입니다.
     * 쪽이 여럿이라야 머리글·꼬리글을 가려낼 수 있어 이 문으로 받습니다.
     */
    fun fromPages(pages: List<String>, title: String, url: String): Reader.Doc {
        val junk = running(pages)
        val lines = ArrayList<String>()
        for (p in pages) {
            val keep = p.split('\n').map { it.trimEnd() }
            val n = keep.size
            for ((i, raw) in keep.withIndex()) {
                val edge = i < EDGE || i >= n - EDGE
                val s = raw.trim()
                if (edge && s.isNotEmpty() && norm(s) in junk) continue
                if (edge && pageNo(s)) continue
                lines.add(raw)
            }
            // 쪽이 바뀌는 자리는 문단이 끊겼는지 알 수 없습니다. 빈 줄로 두지 않고
            // 이어 붙일 수 있게 둡니다. 문단 끝은 줄 길이로 따로 가립니다.
            lines.add("\u0000")
        }
        return build(lines, title, url, paged = true)
    }

    /** `.txt` · `.md` 처럼 쪽이 없는 글. 마크다운 표시가 있으면 그대로 살립니다. */
    fun fromText(text: String, title: String, url: String): Reader.Doc =
        build(text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trimEnd() },
            title, url, paged = false)

    // ---- 머리글·꼬리글 ----

    /** 숫자를 모두 `#` 으로 바꿉니다. "12쪽"과 "13쪽"을 같은 줄로 보려는 것입니다. */
    internal fun norm(s: String): String = buildString {
        var digit = false
        for (c in s.trim()) {
            if (c.isDigit()) { if (!digit) append('#'); digit = true } else { append(c); digit = false }
        }
    }

    /** 쪽 번호만 있는 줄. "12", "- 12 -", "12 / 340", "iv" 따위. */
    internal fun pageNo(s: String): Boolean {
        val t = s.trim().trim('-', '—', '–', '·', '[', ']', '(', ')', '.', ' ')
        if (t.isEmpty() || t.length > 11) return false
        if (t.all { it.isDigit() }) return true
        if (Regex("^\\d+\\s*[/of]{1,2}\\s*\\d+$").matches(t)) return true
        if (Regex("^\\d+\\s*(쪽|페이지|page|p\\.?)$", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("^(page|p\\.?)\\s*\\d+$", RegexOption.IGNORE_CASE).matches(t)) return true
        return Regex("^[ivxlc]{1,7}$").matches(t.lowercase())
    }

    /**
     * 쪽 위아래에서 되풀이되는 줄을 찾습니다. 쪽이 셋 이상일 때만 봅니다. 둘뿐이면
     * 우연히 같은 줄이 두 번 나온 것과 가릴 수 없습니다.
     */
    internal fun running(pages: List<String>): Set<String> {
        if (pages.size < 3) return emptySet()
        val count = HashMap<String, Int>()
        for (p in pages) {
            val ls = p.split('\n').map { it.trim() }
            val seen = HashSet<String>()
            val n = ls.size
            for ((i, s) in ls.withIndex()) {
                if (s.isEmpty() || s.length > 90) continue
                if (i >= EDGE && i < n - EDGE) continue
                val k = norm(s)
                if (seen.add(k)) count[k] = (count[k] ?: 0) + 1
            }
        }
        val need = maxOf(3, (pages.size * 0.6).toInt())
        return count.filterValues { it >= need }.keys
    }

    // ---- 줄을 문단으로 ----

    private val BULLET = Regex("^\\s*([•·▪◦‣∙*\\-–—]|\\d{1,3}[.)]|[가-힣][.)]|\\([0-9a-zA-Z]{1,3}\\))\\s+")
    private val NUMHEAD = Regex("^\\s*\\d{1,2}(\\.\\d{1,2}){0,3}\\.?\\s+\\S")
    private val ENDS = charArrayOf('.', '!', '?', '。', '！', '？', ':', ';', '…', '”', '"', '\'', ')', ']')

    private fun blocksOf(raw: List<String>, paged: Boolean): List<Reader.Block> {
        val wide = raw.filter { it.isNotBlank() && it != "\u0000" }
            .map { Reader.width(it.trim()) }
        val full = if (wide.isEmpty()) 0 else (wide.sorted()[(wide.size * 0.9).toInt().coerceAtMost(wide.size - 1)] * FULL).toInt()

        val out = ArrayList<Reader.Block>()
        var buf = StringBuilder()
        var kind = Kind.PARA
        var fence = false

        fun flush() {
            val t = buf.toString().trim()
            buf = StringBuilder()
            if (t.isEmpty()) return
            out.add(
                when (kind) {
                    Kind.HEAD -> Reader.Block.Head(t)
                    Kind.ITEM -> Reader.Block.Item(t)
                    Kind.QUOTE -> Reader.Block.Quote(t)
                    Kind.CODE -> Reader.Block.Code(t)
                    Kind.PARA -> Reader.Block.Para(t)
                }
            )
            kind = Kind.PARA
        }

        for (line in raw) {
            // 쪽이 바뀐 자리. 문단을 끊지 않고 넘어갑니다.
            if (line == "\u0000") continue

            val s = line.trim()

            if (!paged && s.startsWith("```")) {
                flush(); fence = !fence; if (fence) kind = Kind.CODE
                continue
            }
            if (fence) { buf.append(line).append('\n'); continue }

            if (s.isEmpty()) { flush(); continue }

            // 마크다운 제목과 따온 글은 글에 적혀 있는 대로 믿습니다.
            if (!paged && s.startsWith("#")) {
                flush(); kind = Kind.HEAD; buf.append(s.trimStart('#').trim()); flush(); continue
            }
            if (!paged && s.startsWith(">")) {
                if (kind != Kind.QUOTE) flush()
                kind = Kind.QUOTE; join(buf, s.trimStart('>').trim()); continue
            }
            if (!paged && Regex("^(-{3,}|={3,}|\\*{3,})$").matches(s)) { flush(); continue }
            if (!paged && line.startsWith("    ") && kind != Kind.ITEM && buf.isEmpty()) {
                flush(); kind = Kind.CODE; buf.append(line.removePrefix("    ")).append('\n'); continue
            }

            val bullet = BULLET.find(s)
            if (bullet != null) {
                flush(); kind = Kind.ITEM
                join(buf, s.removeRange(0, bullet.value.length).trim())
                if (!paged || short(s, full)) flush()
                continue
            }

            // 번호가 붙은 짧은 줄은 소제목으로 봅니다. "3.2 머리말" 같은 것입니다.
            if (NUMHEAD.containsMatchIn(s) && short(s, full) && !s.endsWithAny(ENDS)) {
                flush(); kind = Kind.HEAD; buf.append(s); flush(); continue
            }
            // 짧고 끝맺는 표가 없는 줄, 전부 대문자인 줄도 소제목입니다.
            if (buf.isEmpty() && short(s, full) && isHead(s)) {
                flush(); kind = Kind.HEAD; buf.append(s); flush(); continue
            }

            join(buf, s)
            // 종이 폭을 채우지 못한 줄에서 문단이 끝납니다.
            if (short(s, full)) flush()
        }
        flush()
        return out
    }

    private fun build(raw: List<String>, title: String, url: String, paged: Boolean): Reader.Doc =
        Reader.Doc(title = title, url = url, blocks = blocksOf(raw, paged), site = siteOf(url))

    private enum class Kind { HEAD, PARA, ITEM, QUOTE, CODE }

    private fun short(s: String, full: Int): Boolean = full <= 0 || Reader.width(s.trim()) < full

    private fun String.endsWithAny(cs: CharArray): Boolean = isNotEmpty() && last() in cs

    /** 제목처럼 보이는지. 끝맺는 표가 없고, 대문자만이거나 아주 짧은 줄. */
    internal fun isHead(s: String): Boolean {
        if (s.endsWithAny(ENDS)) return false
        if (s.length < 2) return false
        val letters = s.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        if (letters.all { it.isUpperCase() } && letters.length >= 3) return true
        if (Reader.width(s) <= 26 && s.count { it == ' ' } <= 6) return true
        return false
    }

    /**
     * 줄을 이어 붙입니다. 줄 끝에서 잘린 낱말(`infor-` + `mation`)은 하이픈을 빼고 붙이고,
     * 그 밖에는 빈칸을 넣습니다. 한자·가나끼리 만나는 자리만 빈칸 없이 붙입니다.
     */
    internal fun join(buf: StringBuilder, add: String) {
        if (add.isEmpty()) return
        if (buf.isEmpty()) { buf.append(add); return }
        val prev = buf.last()
        // 잘린 낱말: 앞이 `-` 로 끝나고 뒤가 소문자로 시작하면 하이픈을 빼고 붙입니다.
        if (prev == '-' && add.first().isLowerCase()) {
            buf.setLength(buf.length - 1); buf.append(add); return
        }
        if (prev == '\n' || prev == ' ') { buf.append(add); return }
        if (noSpace(prev) && noSpace(add.first())) { buf.append(add); return }
        buf.append(' ').append(add)
    }

    /**
     * 줄을 이을 때 빈칸을 넣지 않아도 되는 글자인지 — 한자와 가나입니다.
     *
     * 한글은 뺍니다. 한글 글은 낱말 사이의 빈칸에서 줄이 끊기므로, 빈칸 없이 붙이면
     * "줄이" 와 "끊겨" 가 "줄이끊겨" 로 붙어 버립니다. 한자·가나는 낱말 사이에 빈칸이
     * 없어 줄 가운데서 그냥 끊기므로, 거기에 빈칸을 넣으면 글이 벌어집니다.
     */
    internal fun noSpace(c: Char): Boolean {
        val k = c.code
        return k in 0x3040..0x30FF ||   // 가나
            k in 0x3400..0x4DBF ||      // 한자 확장 A
            k in 0x4E00..0x9FFF ||      // 한자
            k in 0xF900..0xFAFF ||      // 한자 호환
            k in 0x3000..0x303F ||      // 중일 문장 부호
            k in 0xFF01..0xFF60         // 전각 부호
    }

    // ---- 이름 ----

    private fun siteOf(url: String): String {
        val n = url.substringAfterLast('/')
        return if (n.isBlank()) "문서" else n
    }

    /** 파일 이름에서 제목을 만듭니다. 확장자와 밑줄을 걷어 냅니다. */
    fun titleOf(name: String): String {
        var t = name.substringBeforeLast('.', name)
        t = t.replace('_', ' ').replace('+', ' ').trim()
        return if (t.isBlank()) name else t
    }
}
