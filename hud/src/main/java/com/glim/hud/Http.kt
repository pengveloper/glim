package com.glim.hud

/**
 * 안경이 띄우는 작은 HTTP 서버가 쓰는, 소켓과 떼어 놓은 부분.
 *
 * 받는 쪽은 같은 Wi-Fi 안의 휴대폰 브라우저 하나뿐이라 필요한 만큼만 다룹니다.
 * 요청 줄과 머리글을 읽고, 답을 바이트로 만듭니다. 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Http {

    /** 한 요청이 가질 수 있는 몸통 크기. 조작 묶음은 아주 작습니다. */
    const val BODY_MAX = 64 * 1024

    data class Req(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
    ) {
        val contentLength: Int get() = headers["content-length"]?.toIntOrNull() ?: 0
        /** 짝짓기 열쇠는 주소의 k 나 머리글 둘 중 하나로 옵니다. */
        fun key(): String = query["k"] ?: headers["x-glim-key"].orEmpty()
    }

    /** 주소에 퍼센트로 감싸인 글을 풉니다. `+` 는 빈칸입니다. */
    internal fun unescape(s: String): String {
        if ('%' !in s && '+' !in s) return s
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) { out.write(hex); i += 3 } else { out.write(c.code); i++ }
                }
                c == '+' -> { out.write(' '.code); i++ }
                else -> { out.write(c.toString().toByteArray(Charsets.UTF_8)); i++ }
            }
        }
        return out.toString("UTF-8")
    }

    /**
     * 요청 줄과 머리글을 읽습니다. [lines] 는 빈 줄 앞까지입니다.
     * 모양이 아니면 null 을 돌려주고, 부르는 쪽이 연결을 닫습니다.
     */
    fun parse(lines: List<String>): Req? {
        if (lines.isEmpty()) return null
        val first = lines[0].split(' ')
        if (first.size < 2) return null
        val method = first[0].uppercase()
        if (method !in setOf("GET", "POST", "HEAD", "OPTIONS")) return null

        val target = first[1]
        if (target.length > 2048) return null
        val q = target.indexOf('?')
        val path = if (q < 0) target else target.substring(0, q)
        val query = if (q < 0) emptyMap() else params(target.substring(q + 1))

        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val c = lines[i].indexOf(':')
            if (c <= 0) continue
            headers[lines[i].substring(0, c).trim().lowercase()] = lines[i].substring(c + 1).trim()
        }
        return Req(method, path, query, headers)
    }

    fun params(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (part in s.split('&')) {
            if (part.isEmpty()) continue
            val e = part.indexOf('=')
            if (e < 0) out[unescape(part)] = ""
            else out[unescape(part.substring(0, e))] = unescape(part.substring(e + 1))
        }
        return out
    }

    /**
     * 답 한 벌. 이 서버는 안경 안에서만 돌고 바깥에 열리지 않지만,
     * 브라우저가 엉뚱한 쪽에서 이 주소로 글을 보내지 못하게 머리글을 붙여 둡니다.
     */
    fun response(
        status: Int,
        body: ByteArray,
        type: String = "text/plain; charset=utf-8",
        extra: Map<String, String> = emptyMap(),
    ): ByteArray {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
        sb.append("Content-Type: ").append(type).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Referrer-Policy: no-referrer\r\n")
        sb.append("Connection: close\r\n")
        for ((k, v) in extra) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        return sb.toString().toByteArray(Charsets.ISO_8859_1) + body
    }

    fun text(status: Int, s: String) = response(status, s.toByteArray(Charsets.UTF_8))

    fun html(s: String) = response(200, s.toByteArray(Charsets.UTF_8), "text/html; charset=utf-8")

    fun reason(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        else -> "Error"
    }

    /** 브라우저가 글 칸에 넣을 때 쓰는 자리. 보여 줄 글에 꺾쇠가 섞여도 안전하게. */
    fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")
}
