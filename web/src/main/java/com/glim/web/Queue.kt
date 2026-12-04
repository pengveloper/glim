package com.glim.web

/**
 * 읽기 대기열 — 본문만 미리 받아 두고 Wi-Fi 없이도 읽습니다.
 *
 * 지하철이나 바깥에서 안경만 쓰고 있을 때가 많습니다. 쪽을 다 나눠 둔 뒤라 여는 데
 * 기다림도 없습니다. 담는 것은 글과 링크뿐이고 그림은 받지 않습니다.
 *
 * 저장하는 모양은 사람이 읽을 수 있는 줄글입니다. 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Queue {

    /** 담아 둘 수 있는 글의 수. 안경 저장소를 많이 쓰지 않게 막아 둡니다. */
    const val MAX = 40

    data class Item(val url: String, val title: String, val pages: Int, val at: Long)

    // ---- 글 한 편을 글로 적고 되읽기 ----
    //
    //   #u <주소>
    //   #t <제목>
    //   #s <사이트>
    //   #l <번호> <주소> <보이는 글>
    //   h|p|i|q|c <한 줄>   새 덩이를 엽니다
    //   + <한 줄>           바로 앞 덩이에 이어 붙입니다
    //
    // 한 글자 앞머리로 무엇인지 적습니다. 나중에 사람이 파일을 열어 봐도 읽힙니다.
    // 이어지는 줄을 +로 따로 적는 이유는, 같은 종류 덩이가 둘 나란히 있을 때(목록 두 줄 같은)
    // 되읽으면서 하나로 뭉개지지 않게 하려는 것입니다.

    fun write(doc: Reader.Doc): String {
        val sb = StringBuilder()
        sb.append("#u ").append(one(doc.url)).append('\n')
        sb.append("#t ").append(one(doc.title)).append('\n')
        if (doc.site.isNotEmpty()) sb.append("#s ").append(one(doc.site)).append('\n')
        for (l in doc.links) sb.append("#l ").append(l.n).append(' ').append(one(l.href)).append(' ').append(one(l.text)).append('\n')
        for (b in doc.blocks) {
            val (k, t) = when (b) {
                is Reader.Block.Head -> "h" to b.text
                is Reader.Block.Para -> "p" to b.text
                is Reader.Block.Item -> "i" to b.text
                is Reader.Block.Quote -> "q" to b.text
                is Reader.Block.Code -> "c" to b.text
            }
            for ((n, line) in t.split("\n").withIndex()) {
                sb.append(if (n == 0) k else "+").append(' ').append(line).append('\n')
            }
        }
        return sb.toString()
    }

    fun read(text: String): Reader.Doc? {
        var url = ""; var title = ""; var site = ""
        val links = ArrayList<Reader.Link>()
        val blocks = ArrayList<Reader.Block>()
        var kind = ' '
        val buf = StringBuilder()

        fun flush() {
            if (kind == ' ') return
            val t = buf.toString()
            if (t.isNotBlank()) blocks.add(
                when (kind) {
                    'h' -> Reader.Block.Head(t)
                    'i' -> Reader.Block.Item(t)
                    'q' -> Reader.Block.Quote(t)
                    'c' -> Reader.Block.Code(t)
                    else -> Reader.Block.Para(t)
                }
            )
            buf.setLength(0); kind = ' '
        }

        for (raw in text.lineSequence()) {
            if (raw.isEmpty()) continue
            when {
                raw.startsWith("#u ") -> { flush(); url = raw.substring(3) }
                raw.startsWith("#t ") -> { flush(); title = raw.substring(3) }
                raw.startsWith("#s ") -> { flush(); site = raw.substring(3) }
                raw.startsWith("#l ") -> {
                    flush()
                    val p = raw.substring(3).split(' ', limit = 3)
                    val n = p.getOrNull(0)?.toIntOrNull()
                    if (n != null && p.size >= 2) links.add(Reader.Link(n, p.getOrElse(2) { "" }, p[1]))
                }
                raw.length >= 2 && raw[1] == ' ' && raw[0] in "hpiqc" -> {
                    flush()
                    kind = raw[0]
                    buf.append(raw.substring(2))
                }
                raw.length >= 2 && raw[1] == ' ' && raw[0] == '+' && kind != ' ' -> {
                    buf.append('\n').append(raw.substring(2))
                }
                else -> {}
            }
        }
        flush()
        if (url.isEmpty() && blocks.isEmpty()) return null
        return Reader.Doc(title = title, url = url, blocks = blocks, links = links, site = site)
    }

    /** 줄바꿈이 섞이면 모양이 깨지므로 한 줄로 눌러 둡니다. */
    private fun one(s: String) = s.replace('\n', ' ').replace('\r', ' ').trim()

    /** 파일 이름으로 쓸 수 있게 주소를 눌러 둡니다. */
    fun nameOf(url: String): String {
        val sb = StringBuilder()
        for (c in url) sb.append(if (c.isLetterOrDigit()) c else '-')
        val s = sb.toString().trim('-').replace(Regex("-{2,}"), "-")
        return (if (s.length > 80) s.take(80) else s).ifEmpty { "page" } + ".glim"
    }

    /** 오래된 것부터 버려 [MAX] 안으로 맞춥니다. */
    fun trim(items: List<Item>, max: Int = MAX): List<Item> =
        if (items.size <= max) items else items.sortedByDescending { it.at }.take(max)
}
