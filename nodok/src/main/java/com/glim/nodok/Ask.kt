package com.glim.nodok

/**
 * 끄덕 승인 — 컴퓨터가 묻고, 고개로 답합니다.
 *
 * 오래 걸리는 작업이 중간에 "계속할까요? [y/N]" 을 묻고 멈춰 있는 것을, 자리로 돌아와서야
 * 알게 되는 일이 많습니다. 여기서는 스크립트가 안경에 물어보고 기다립니다:
 *
 *     curl -s "http://안경주소:8725/ask?k=열쇠" -d "운영 서버에 올릴까요?"
 *
 * 렌즈에 물음이 뜨고, 끄덕이면 `yes`, 가로저으면 `no` 가 돌아갑니다. 설거지를 하다가도,
 * 회의 중에도 답할 수 있습니다. 답이 없으면 `timeout` 이 돌아가므로 스크립트는
 * 안전한 쪽(하지 않음)으로 가면 됩니다.
 *
 * 같은 Wi-Fi 안에서만, 렌즈에 뜬 열쇠를 아는 쪽만 물을 수 있습니다. 할 수 있는 일은
 * 예·아니오를 받는 것뿐입니다.
 */
object Ask {

    const val PORT = 8725
    const val TEXT_MAX = 300
    const val BODY_MAX = 4096
    const val WAIT_DEFAULT = 60
    const val WAIT_MAX = 600

    data class Req(val method: String, val path: String, val query: Map<String, String>, val length: Int)

    /** 요청의 머리 줄들을 읽습니다. 말이 안 되면 null. */
    fun head(lines: List<String>): Req? {
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val method = first[0].uppercase()
        if (method != "GET" && method != "POST") return null
        val target = first[1]
        val path = target.substringBefore('?')
        val query = LinkedHashMap<String, String>()
        for (pair in target.substringAfter('?', "").split('&')) {
            if (pair.isEmpty()) continue
            query[decode(pair.substringBefore('='))] = decode(pair.substringAfter('=', ""))
        }
        var length = 0
        for (l in lines.drop(1)) {
            if (l.substringBefore(':').trim().equals("content-length", true)) length = l.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        return Req(method, path, query, length.coerceIn(0, BODY_MAX))
    }

    /** 주소 속 글자 풀기. %EA%B0%80 → 가, + → 빈칸. 깨진 것은 그대로 둡니다. */
    fun decode(s: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { out.write(v); i += 3; continue }
            }
            if (c == '+') out.write(' '.code) else out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** 헷갈리는 글자(0 O 1 I L)를 뺀 여섯 자. @param pick n 을 주면 0 until n 중 하나를 돌려주는 것. */
    fun key(pick: (Int) -> Int): String {
        val abc = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        return (1..6).map { abc[pick(abc.length).coerceIn(0, abc.length - 1)] }.joinToString("")
    }

    /** 열쇠 견주기. 글자 수가 같으면 끝까지 다 봅니다 — 어디서 틀렸는지가 걸린 시간으로 새지 않게. */
    fun matches(want: String, got: String?): Boolean {
        if (got == null || want.isEmpty() || want.length != got.length) return false
        var diff = 0
        for (i in want.indices) diff = diff or (want[i].uppercaseChar().code xor got[i].uppercaseChar().code)
        return diff == 0
    }

    /** 물음. 주소의 q= 가 먼저, 없으면 본문. 한 줄로 다듬고 길면 자릅니다. */
    fun question(req: Req, body: String): String? {
        val raw = req.query["q"]?.takeIf { it.isNotBlank() } ?: body
        val t = raw.replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        return if (t.length > TEXT_MAX) t.take(TEXT_MAX - 1) + "…" else t
    }

    /** 기다릴 시간(초). 주소의 t= . */
    fun wait(req: Req): Int = (req.query["t"]?.toIntOrNull() ?: WAIT_DEFAULT).coerceIn(5, WAIT_MAX)

    /** 답을 글로. 스크립트가 그대로 견줄 수 있게 한 낱말입니다. */
    fun word(answer: Boolean?): String = when (answer) { true -> "yes"; false -> "no"; null -> "timeout" }

    fun response(status: Int, body: String): ByteArray {
        val b = (body + "\n").toByteArray(Charsets.UTF_8)
        val reason = when (status) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; 408 -> "Request Timeout"; else -> "Error" }
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${b.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + b
    }

    fun url(ip: String, key: String): String = "http://$ip:$PORT/ask?k=$key"

    /** 사람이 읽는 지난 답 한 줄. */
    fun line(text: String, answer: Boolean?): String = when (answer) { true -> "✓ "; false -> "✗ "; null -> "· " } + text
}
