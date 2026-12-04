package com.glim.web

/**
 * 안경에 받아 둔 문서를 고르는 화면의 속셈.
 *
 * 안경에는 파일 고르는 창을 띄울 자리가 없습니다. 시야 25도에 서른여섯 칸인데 경로를
 * 타고 들어가는 트리를 올리면 한 쪽에 서너 줄밖에 안 들어가고, 포인터가 없어 고르지도
 * 못합니다. 그래서 폴더를 보여 주지 않습니다. 읽을 수 있는 문서만 긁어모아 **최근 것부터**
 * 늘어놓고, 번호를 눌러 고릅니다. 깊이가 없으니 길을 잃을 데가 없습니다.
 *
 * 실제로 긁어오는 쪽은 안드로이드에 있고, 여기는 걸러내기·줄 세우기·쪽 나누기만 합니다.
 */
object Files {

    /** 한 쪽에 올리는 문서 수. 번호 하나에 한 줄입니다. */
    const val PER = 6

    enum class Kind { HTML, TEXT, PDF }

    data class Item(
        val name: String,
        val path: String,
        val kind: Kind,
        val bytes: Long = 0,
        val at: Long = 0,
    ) {
        /** 목록에 적는 짧은 꼬리말. "PDF · 2.4 MB" */
        fun tail(): String = label(kind) + (if (bytes > 0) " · " + size(bytes) else "")
    }

    fun label(k: Kind): String = when (k) {
        Kind.HTML -> "HTML"
        Kind.TEXT -> "글"
        Kind.PDF -> "PDF"
    }

    /** 이름이나 MIME 으로 무엇인지 가립니다. 읽을 수 없는 것은 null. */
    fun kindOf(name: String, mime: String? = null): Kind? {
        val m = mime?.lowercase()?.substringBefore(';')?.trim()
        when (m) {
            "application/pdf" -> return Kind.PDF
            "text/html", "application/xhtml+xml" -> return Kind.HTML
            "text/plain", "text/markdown", "text/x-markdown" -> return Kind.TEXT
        }
        return when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> Kind.PDF
            "html", "htm", "xhtml", "mht", "mhtml" -> Kind.HTML
            "txt", "md", "markdown", "text", "log", "csv", "json", "srt", "vtt" -> Kind.TEXT
            else -> null
        }
    }

    /** 사람이 읽을 크기로. */
    fun size(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
        bytes < 100L * 1024 * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
        else -> "${(bytes + 524288) / 1048576} MB"
    }

    /**
     * 긁어온 것을 쓸 만한 목록으로. 숨은 파일과 빈 파일을 버리고, 같은 경로가 두 번
     * 들어온 것을 하나로 하고, **새 것부터** 줄을 세웁니다. 날짜가 같으면 이름으로.
     */
    fun tidy(all: List<Item>, max: Int = 60): List<Item> =
        all.asSequence()
            .filter { it.name.isNotBlank() && !it.name.startsWith('.') && it.bytes != 0L }
            .distinctBy { it.path }
            .sortedWith(compareByDescending<Item> { it.at }.thenBy { it.name.lowercase() })
            .take(max)
            .toList()

    /** 목록을 쪽으로 나눕니다. 비어 있으면 빈 쪽 하나를 돌려주어 화면이 사라지지 않게 합니다. */
    fun pages(items: List<Item>, per: Int = PER): List<List<Item>> {
        if (items.isEmpty()) return listOf(emptyList())
        return items.chunked(per)
    }

    /** [page] 쪽에서 [digit] 번을 누르면 어느 것인지. 1부터 세고, 없으면 null. */
    fun at(items: List<Item>, page: Int, digit: Int, per: Int = PER): Item? {
        if (digit < 1 || digit > per) return null
        val i = page * per + (digit - 1)
        return items.getOrNull(i)
    }

    /**
     * 긴 이름을 렌즈 폭에 맞춰 줄입니다. 꼬리말과 번호가 쓸 칸을 빼고 남은 만큼.
     * 앞을 자르면 무슨 파일인지 모르게 되므로 가운데를 접습니다.
     */
    fun fold(name: String, max: Int): String {
        if (max <= 2) return ""
        if (Reader.width(name) <= max) return name
        val keepTail = 8
        val tail = StringBuilder()
        var w = 0
        for (c in name.reversed()) {
            val cw = Reader.cols(c)
            if (w + cw > keepTail) break
            tail.append(c); w += cw
        }
        val t = tail.reverse().toString()
        val room = max - Reader.width(t) - 1
        if (room <= 0) return cut(name, max)
        return cut(name, room) + "…" + t
    }

    private fun cut(s: String, max: Int): String {
        val b = StringBuilder()
        var w = 0
        for (c in s) {
            val cw = Reader.cols(c)
            if (w + cw > max) break
            b.append(c); w += cw
        }
        return b.toString()
    }
}
