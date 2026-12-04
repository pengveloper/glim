package com.glim.web

/**
 * 사람이 말하거나 휴대폰에서 친 것을 주소로 바꿉니다.
 *
 * 안경에서는 주소를 또박또박 치기 어렵습니다. 말로 한 "로키드 글래스 개발 문서"도,
 * 휴대폰에서 친 "x-docs.rokid.com" 도, 붙여 넣은 전체 주소도 다 받습니다.
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Addr {

    /** 글로 찾을 때 쓰는 곳. 자바스크립트 없이도 본문이 나와 안경에서 뽑기 쉽습니다. */
    const val SEARCH = "https://lite.duckduckgo.com/lite/?q="

    /** 흔한 꼬리. 이게 붙어 있으면 찾는 말이 아니라 주소로 봅니다. */
    private val TLD = setOf(
        "com", "net", "org", "io", "dev", "app", "ai", "co", "me", "kr", "jp", "cn", "us", "uk",
        "de", "fr", "gov", "edu", "info", "xyz", "page", "sh", "tv", "news", "blog", "wiki",
    )

    sealed interface What {
        data class Open(val url: String) : What
        data class Find(val url: String, val words: String) : What
        data class File(val path: String) : What
    }

    fun read(raw: String?): What? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null

        if (s.startsWith("file://")) return What.File(s.removePrefix("file://"))
        if (s.startsWith("/") && !s.startsWith("//")) return What.File(s)

        if (s.startsWith("http://", true) || s.startsWith("https://", true)) return What.Open(s)

        // 빈칸이 있으면 주소가 아니라 찾는 말로 봅니다.
        if (!s.contains(' ') && looksLikeHost(s)) return What.Open("https://$s")

        return What.Find(SEARCH + enc(s), s)
    }

    /** 점이 있고 마지막 토막이 아는 꼬리면 주소로 봅니다. */
    fun looksLikeHost(s: String): Boolean {
        val host = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        if (host.isEmpty() || host.startsWith('.') || host.endsWith('.')) return false
        if (host == "localhost") return true
        val parts = host.split('.')
        if (parts.size < 2) return false
        if (parts.any { it.isEmpty() }) return false
        val last = parts.last().lowercase()
        return last in TLD || (last.length == 2 && last.all { it.isLetter() })
    }

    fun enc(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt().toChar()
            if (c.isLetterOrDigit() && c.code < 128 || c in "-_.~") sb.append(c)
            else if (c == ' ') sb.append('+')
            else sb.append('%').append("%02X".format(b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    /** 렌즈 윗줄에 쓸 짧은 이름. 주소 전체는 길어서 들어가지 않습니다. */
    fun site(url: String): String {
        val h = url.substringAfter("://", url).substringBefore('/').substringBefore(':')
        return h.removePrefix("www.").ifEmpty { url.take(24) }
    }

    /** 상대 주소를 지금 쪽 기준으로 펴 줍니다. */
    fun resolve(base: String, href: String): String {
        val h = href.trim()
        if (h.isEmpty()) return base
        if (h.startsWith("http://", true) || h.startsWith("https://", true)) return h
        if (h.startsWith("//")) return (if (base.startsWith("http://")) "http:" else "https:") + h

        val scheme = base.substringBefore("://", "https") + "://"
        val rest = base.substringAfter("://", base)
        val host = rest.substringBefore('/')
        if (h.startsWith("/")) return scheme + host + h

        val dir = rest.substringBefore('?').substringBefore('#').let {
            if (it.endsWith("/")) it else it.substringBeforeLast('/', host) + "/"
        }
        val joined = (scheme + dir + h)
        return tidy(joined)
    }

    /** `a/./b` 와 `a/x/../b` 를 폅니다. */
    internal fun tidy(url: String): String {
        val scheme = url.substringBefore("://", "")
        if (scheme.isEmpty()) return url
        val rest = url.substringAfter("://")
        val host = rest.substringBefore('/')
        val path = rest.substringAfter('/', "")
        val out = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(part)
            }
        }
        val tail = if (path.endsWith("/") && out.isNotEmpty()) "/" else ""
        return "$scheme://$host/" + out.joinToString("/") + tail
    }
}
