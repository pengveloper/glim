package com.glim.kit

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * 안경 안에서 도는 작은 웹 서버. 안경에 모인 것(메모, 밑줄)을 휴대폰이나 PC 로 꺼내거나,
 * 키보드가 없는 안경에 글을 넣을 때 씁니다.
 *
 * 같은 Wi-Fi 안에서만 닿고, 렌즈에 뜬 열쇠를 주소에 붙여야 열립니다.
 * 요청 하나에 답 하나만 하고 닫습니다.
 */
class Serve(private val port: Int, private val key: String, private val handle: (Req) -> Reply) {

    data class Req(val method: String, val path: String, val query: Map<String, String>, val body: String) {
        /** 폼으로 온 본문의 칸들. */
        val form: Map<String, String> get() = pairs(body)
    }

    data class Reply(val status: Int, val body: String, val type: String = "text/html; charset=utf-8")

    @Volatile private var alive = false
    private var sock: ServerSocket? = null

    fun start(): Boolean = try {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port), 8)
        sock = s; alive = true
        thread(name = "glim-serve", isDaemon = true) {
            while (alive) {
                val c = try { s.accept() } catch (e: Exception) { if (alive) continue else break }
                thread(name = "glim-serve-one", isDaemon = true) { one(c) }
            }
        }
        true
    } catch (e: Exception) { false }

    fun stop() { alive = false; try { sock?.close() } catch (e: Exception) {}; sock = null }

    fun url(): String? = ip()?.let { "http://$it:$port/?k=$key" }

    private fun one(c: Socket) {
        try {
            c.soTimeout = 10_000
            val input = BufferedInputStream(c.getInputStream())
            val lines = ArrayList<String>()
            while (lines.size < 60) { val l = line(input) ?: break; if (l.isEmpty()) break; lines.add(l) }
            val out = c.getOutputStream()
            val head = head(lines)
            if (head == null) { out.write(bytes(Reply(400, "bad request", "text/plain; charset=utf-8"))); return }
            if (head.path == "/favicon.ico") { out.write(bytes(Reply(404, "", "text/plain"))); return }
            if (!matches(key, head.query["k"])) { out.write(bytes(Reply(403, "열쇠가 맞지 않습니다. 렌즈에 뜬 주소를 그대로 넣어 주세요.", "text/plain; charset=utf-8"))); return }
            val buf = ByteArray(head.length); var n = 0
            while (n < buf.size) { val k = input.read(buf, n, buf.size - n); if (k < 0) break; n += k }
            val reply = try { handle(Req(head.method, head.path, head.query, String(buf, 0, n, Charsets.UTF_8))) }
                catch (e: Exception) { Reply(500, "error", "text/plain; charset=utf-8") }
            out.write(bytes(reply)); out.flush()
        } catch (e: Exception) {
        } finally {
            try { c.close() } catch (e: Exception) {}
        }
    }

    private fun line(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) return out.toString("ISO-8859-1").trimEnd('\r')
            if (out.size() >= 4096) return null
            out.write(b)
        }
    }

    data class Head(val method: String, val path: String, val query: Map<String, String>, val length: Int)

    companion object {
        const val BODY_MAX = 64 * 1024

        fun head(lines: List<String>): Head? {
            val first = lines.firstOrNull()?.split(' ') ?: return null
            if (first.size < 2) return null
            val method = first[0].uppercase()
            if (method != "GET" && method != "POST") return null
            var length = 0
            for (l in lines.drop(1)) if (l.substringBefore(':').trim().equals("content-length", true)) length = l.substringAfter(':').trim().toIntOrNull() ?: 0
            return Head(method, first[1].substringBefore('?'), pairs(first[1].substringAfter('?', "")), length.coerceIn(0, BODY_MAX))
        }

        /** a=1&b=%EA%B0%80 꼴을 풉니다. */
        fun pairs(s: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (p in s.split('&')) if (p.isNotEmpty()) out[decode(p.substringBefore('='))] = decode(p.substringAfter('=', ""))
            return out
        }

        fun decode(s: String): String {
            val out = ByteArrayOutputStream()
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

        fun bytes(r: Reply): ByteArray {
            val b = r.body.toByteArray(Charsets.UTF_8)
            val reason = when (r.status) { 200 -> "OK"; 303 -> "See Other"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error" }
            val loc = if (r.status == 303) "Location: ${r.body}\r\n" else ""
            val head = "HTTP/1.1 ${r.status} $reason\r\nContent-Type: ${r.type}\r\n${loc}Content-Length: ${b.size}\r\n" +
                "Connection: close\r\nCache-Control: no-store\r\n\r\n"
            return head.toByteArray(Charsets.ISO_8859_1) + b
        }

        /** HTML 에 넣을 글. */
        fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        /** 헷갈리는 글자(0 O 1 I L)를 뺀 열쇠. */
        fun key(n: Int = 8, pick: (Int) -> Int = { (Math.random() * it).toInt() }): String {
            val abc = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
            return (1..n).map { abc[pick(abc.length).coerceIn(0, abc.length - 1)] }.joinToString("")
        }

        fun matches(want: String, got: String?): Boolean {
            if (got == null || want.isEmpty() || want.length != got.length) return false
            var diff = 0
            for (i in want.indices) diff = diff or (want[i].uppercaseChar().code xor got[i].uppercaseChar().code)
            return diff == 0
        }

        /** 같은 Wi-Fi 에서 보이는 내 주소. */
        fun ip(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it.isSiteLocalAddress && it.hostAddress?.contains(':') == false }?.hostAddress
        } catch (e: Exception) { null }

        /** 휴대폰에서 보기 좋은 수수한 쪽 하나. */
        fun page(title: String, inner: String): String = "<!doctype html><html lang=ko><meta charset=utf-8>" +
            "<meta name=viewport content='width=device-width,initial-scale=1'><title>${esc(title)}</title>" +
            "<style>body{font:16px/1.6 system-ui,sans-serif;max-width:40em;margin:0 auto;padding:1em;background:#0b0f0c;color:#d7f5e1}" +
            "h1{font-size:1.2em}small,time{color:#6fa884}li{margin:.6em 0}textarea,input,button{font:inherit;width:100%;box-sizing:border-box;" +
            "padding:.6em;border-radius:8px;border:1px solid #2c4a38;background:#101a14;color:inherit}button{background:#1d6b41;margin-top:.5em}" +
            "pre{white-space:pre-wrap;background:#101a14;padding:1em;border-radius:8px}a{color:#6ef7a0}</style>" +
            "<h1>${esc(title)}</h1>$inner</html>"
    }
}
