package com.glim.quote

import com.glim.kit.Lens
import com.glim.kit.Serve

/**
 * 밑줄 — 책에서 마음에 든 문장을 그 자리에서 모읍니다.
 *
 * 종이책에 밑줄을 그어도 다시 찾아보지는 않습니다. 옮겨 적으려면 책을 덮고 휴대폰을
 * 들어야 하는데, 그러면 읽던 흐름이 끊깁니다. 여기서는 그 문장을 보고 탭하면
 * 글로 옮겨져 쌓이고, 나중에 휴대폰이나 PC 에서 한꺼번에 꺼냅니다.
 */
object Lines {

    const val MAX = 500

    data class Line(val text: String, val book: String, val at: Long)

    val SYSTEM = "너는 책 사진에서 글을 옮겨 적는다. 사진 한가운데에 있는 문장을, 문장이 시작하는 데부터 끝나는 데까지 " +
        "한두 문장만 그대로 옮긴다. 밑줄이나 형광펜이 그어진 데가 있으면 그 부분만 옮긴다. 줄이 바뀌는 자리는 이어 붙인다. " +
        "글자를 고치거나 덧붙이지 말고, 설명이나 따옴표도 붙이지 않는다. 흐려서 읽을 수 없으면 '읽을 수 없음' 이라고만 답한다."

    const val ASK = "가운데 문장을 옮겨 적어 줘."

    /** 모델이 준 글을 다듬습니다. 읽지 못했으면 null. */
    fun tidy(reply: String): String? {
        var t = reply.trim().trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', '*').trim()
        if (t.isEmpty() || t.replace(" ", "").startsWith("읽을수없")) return null
        // 줄 끝의 붙임표로 끊긴 낱말을 잇고, 줄바꿈은 빈칸으로.
        t = t.replace(Regex("-\\s*\\n\\s*"), "").replace(Regex("\\s*\\n\\s*"), " ").replace(Regex("[ \\t]+"), " ")
        return if (t.length < 2) null else t.take(600)
    }

    fun add(all: List<Line>, text: String, book: String, now: Long): List<Line> {
        if (all.firstOrNull()?.text == text) return all   // 같은 문장을 두 번 찍은 것
        return (listOf(Line(text, book.trim(), now)) + all).take(MAX)
    }

    fun drop(all: List<Line>, i: Int): List<Line> = if (i in all.indices) all.filterIndexed { k, _ -> k != i } else all

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")
    private fun unesc(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { sb.append(when (s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> s[i + 1] }); i += 2 }
            else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }

    fun write(all: List<Line>): String = all.joinToString("\n") { "${it.at}\t${esc(it.book)}\t${esc(it.text)}" }

    fun read(s: String?): List<Line> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        val at = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val text = unesc(p.getOrNull(2).orEmpty())
        if (text.isBlank()) null else Line(text, unesc(p.getOrNull(1).orEmpty()), at)
    }

    /** 책별로 묶습니다. 늦게 읽은 책이 앞에. 책 이름이 없는 것은 한데 모읍니다. */
    fun byBook(all: List<Line>): List<Pair<String, List<Line>>> {
        val out = LinkedHashMap<String, ArrayList<Line>>()
        for (l in all) out.getOrPut(l.book.ifBlank { "책 이름 없음" }) { ArrayList() }.add(l)
        return out.map { it.key to it.value.reversed() }
    }

    /** 메모 앱이나 블로그에 그대로 붙일 수 있는 글. */
    fun markdown(all: List<Line>): String {
        val sb = StringBuilder()
        for ((book, lines) in byBook(all)) {
            sb.append("## ").append(book).append("\n\n")
            for (l in lines) sb.append("> ").append(l.text).append("\n\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun html(all: List<Line>, book: String, key: String): String {
        val sb = StringBuilder()
        sb.append("<form method=post action='/book?k=").append(key).append("'><input name=book placeholder='지금 읽는 책 이름' value=\"")
            .append(Serve.esc(book)).append("\"><button>이 책으로 모으기</button></form>")
        if (all.isEmpty()) sb.append("<p><small>아직 모은 문장이 없습니다. 책의 문장을 보고 탭하세요.</small></p>")
        for ((b, lines) in byBook(all)) {
            sb.append("<h1>").append(Serve.esc(b)).append(" <small>").append(lines.size).append("</small></h1><ul>")
            for (l in lines) sb.append("<li>").append(Serve.esc(l.text)).append("</li>")
            sb.append("</ul>")
        }
        sb.append("<p><a href='/md?k=").append(key).append("'>마크다운으로 받기</a></p>")
        return Serve.page("Glim 밑줄 ${all.size}개", sb.toString())
    }

    fun pages(l: Line): List<List<String>> = Lens.pages(Lens.wrap(l.text), Lens.LINES).ifEmpty { listOf(emptyList()) }
}
