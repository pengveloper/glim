package com.glim.memo

import com.glim.kit.Lens
import java.util.Calendar

/**
 * 말로 메모 — 생각난 그 자리에서.
 *
 * 메모가 사라지는 까닭은 적기까지 걸리는 시간입니다. 휴대폰을 꺼내 잠금을 풀고 앱을
 * 여는 동안 절반은 날아갑니다. 여기서는 탭하고 말하면 끝입니다.
 *
 * 모은 메모는 안경 안에만 있고, 같은 Wi-Fi 의 휴대폰이나 PC 에서 주소로 열어
 * 가져갈 수 있습니다. 거기서 글로 넣을 수도 있습니다.
 */
object Memo {

    const val MAX = 300

    data class Note(val at: Long, val text: String)

    /** 한 줄에 하나: "시각<탭>글". 글 속의 줄바꿈과 탭, 역슬래시는 감쌉니다. */
    fun write(all: List<Note>): String = all.joinToString("\n") { "${it.at}\t" + esc(it.text) }

    fun read(s: String?): List<Note> = s.orEmpty().split('\n').mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab <= 0) return@mapNotNull null
        val at = line.substring(0, tab).toLongOrNull() ?: return@mapNotNull null
        val text = unesc(line.substring(tab + 1))
        if (text.isBlank()) null else Note(at, text)
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")
    private fun unesc(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); else -> sb.append(s[i + 1]) }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    /** 새 메모를 맨 앞에. 빈 글은 넣지 않고, 너무 많으면 오래된 것부터 버립니다. */
    fun add(all: List<Note>, text: String, now: Long): List<Note> {
        val t = text.trim().replace(Regex("[ \\t]+"), " ")
        if (t.isEmpty()) return all
        return (listOf(Note(now, t)) + all).take(MAX)
    }

    fun drop(all: List<Note>, i: Int): List<Note> = if (i in all.indices) all.filterIndexed { k, _ -> k != i } else all

    private fun day(ms: Long, zone: java.util.TimeZone): Long {
        val c = Calendar.getInstance(zone); c.timeInMillis = ms
        return c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR)
    }

    /** 오늘 · 어제 · 그저께 · 3월 14일. */
    fun dayName(ms: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val a = Calendar.getInstance(zone); a.timeInMillis = ms
        val b = Calendar.getInstance(zone); b.timeInMillis = now
        for (c in listOf(a, b)) { c.set(Calendar.HOUR_OF_DAY, 12); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0) }
        val days = Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
        return when (days) {
            0 -> "오늘"; 1 -> "어제"; 2 -> "그저께"
            else -> "${a.get(Calendar.MONTH) + 1}월 ${a.get(Calendar.DAY_OF_MONTH)}일" +
                (if (a.get(Calendar.YEAR) != b.get(Calendar.YEAR)) " (${a.get(Calendar.YEAR)})" else "")
        }
    }

    /** 오후 3:05. */
    fun clock(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone); c.timeInMillis = ms
        val h = c.get(Calendar.HOUR_OF_DAY)
        return (if (h < 12) "오전 " else "오후 ") + (if (h % 12 == 0) 12 else h % 12) + ":%02d".format(c.get(Calendar.MINUTE))
    }

    /** 메모 하나를 렌즈 한 장으로. 길면 쪽을 넘깁니다. */
    fun pages(n: Note): List<List<String>> = Lens.pages(Lens.wrap(n.text), Lens.LINES).ifEmpty { listOf(emptyList()) }

    /** 휴대폰에서 여는 쪽. 날짜별로 묶고, 위에 글로 넣는 칸을 둡니다. */
    fun html(all: List<Note>, now: Long, key: String, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val sb = StringBuilder()
        sb.append("<form method=post action='/add?k=").append(key).append("'><textarea name=text rows=3 placeholder='안경에 넣을 메모'></textarea>")
            .append("<button>안경에 넣기</button></form>")
        if (all.isEmpty()) sb.append("<p><small>아직 메모가 없습니다. 안경에서 탭하고 말해 보세요.</small></p>")
        var last = ""
        for (n in all) {
            val d = dayName(n.at, now, zone)
            if (d != last) { if (last.isNotEmpty()) sb.append("</ul>"); sb.append("<h1>").append(d).append("</h1><ul>"); last = d }
            sb.append("<li>").append(com.glim.kit.Serve.esc(n.text).replace("\n", "<br>"))
                .append(" <time>").append(clock(n.at, zone)).append("</time></li>")
        }
        if (last.isNotEmpty()) sb.append("</ul>")
        sb.append("<p><a href='/text?k=").append(key).append("'>글로만 보기</a></p>")
        return com.glim.kit.Serve.page("Glim 메모 ${all.size}개", sb.toString())
    }

    /** 복사해 가기 좋은 글. */
    fun text(all: List<Note>, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val sb = StringBuilder(); var last = ""
        for (n in all) {
            val d = dayName(n.at, now, zone)
            if (d != last) { if (last.isNotEmpty()) sb.append('\n'); sb.append("## ").append(d).append('\n'); last = d }
            sb.append("- ").append(clock(n.at, zone)).append("  ").append(n.text.replace("\n", " ")).append('\n')
        }
        return sb.toString()
    }
}
