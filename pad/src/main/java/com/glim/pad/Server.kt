package com.glim.pad

import android.content.Context
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 안경 안에서 도는 작은 HTTP 서버.
 *
 * 같은 Wi-Fi 의 휴대폰 브라우저 하나를 상대합니다. 휴대폰에 앱을 깔지 않아도 되고,
 * 안드로이드든 아이폰이든 브라우저만 있으면 됩니다.
 *
 *   GET  /        조작 쪽 (assets/pad.html)
 *   GET  /i       화면 크기와 입력 권한 상태
 *   POST /e       조작 묶음 (Wire 형식)
 *
 * 모두 짝짓기 열쇠가 있어야 합니다. 열쇠는 렌즈의 QR 안에만 있으므로,
 * 같은 Wi-Fi 에 붙어 있어도 안경을 쓴 사람이 아니면 조작하지 못합니다.
 */
class Server(
    private val ctx: Context,
    private val key: String,
    private val screen: () -> Pair<Int, Int>,
    private val injectReady: () -> Boolean,
    private val onActs: (List<Wire.Act>) -> Unit,
    private val onPeer: (String) -> Unit,
) {
    companion object {
        const val PORT = 8723
        /** 한 번에 붙어 있을 수 있는 연결. 브라우저 하나면 서넛이면 넉넉합니다. */
        private const val WORKERS = 6
        private const val HEADER_LINES_MAX = 40
        private const val LINE_MAX = 4096
    }

    private val running = AtomicBoolean(false)
    private var sock: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(WORKERS)
    private var page: ByteArray? = null

    fun start(): Boolean {
        if (running.getAndSet(true)) return true
        return try {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(PORT), 16)
            sock = s
            Thread({ accept(s) }, "glim-pad-accept").apply { isDaemon = true }.start()
            true
        } catch (e: Exception) {
            running.set(false)
            false
        }
    }

    fun stop() {
        running.set(false)
        try { sock?.close() } catch (_: Exception) {}
        sock = null
        pool.shutdownNow()
    }

    private fun accept(s: ServerSocket) {
        while (running.get()) {
            val c = try { s.accept() } catch (e: Exception) { if (running.get()) continue else return }
            try { pool.execute { serve(c) } } catch (e: Exception) { close(c) }
        }
    }

    private fun close(c: Socket) { try { c.close() } catch (_: Exception) {} }

    private fun serve(c: Socket) {
        try {
            c.soTimeout = 15000
            c.tcpNoDelay = true
            val input = BufferedInputStream(c.getInputStream())

            val lines = ArrayList<String>()
            while (lines.size < HEADER_LINES_MAX) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                lines.add(line)
            }
            val req = Http.parse(lines) ?: run { c.getOutputStream().write(Http.text(400, "")); return }

            if (!Pairing.matches(key, req.key())) {
                c.getOutputStream().write(Http.text(403, "열쇠가 맞지 않습니다"))
                return
            }

            val body = if (req.method == "POST") {
                val n = req.contentLength
                if (n > Http.BODY_MAX) { c.getOutputStream().write(Http.text(413, "")); return }
                String(readBytes(input, n), Charsets.UTF_8)
            } else ""

            c.getOutputStream().write(route(req, body))
            c.getOutputStream().flush()
            c.remoteSocketAddress?.let { onPeer(it.toString().removePrefix("/").substringBefore(':')) }
        } catch (e: Exception) {
            // 브라우저가 연결을 먼저 닫는 일은 흔합니다. 조용히 넘깁니다.
        } finally {
            close(c)
        }
    }

    private fun route(req: Http.Req, body: String): ByteArray = when {
        req.path == "/" || req.path == "/index.html" -> Http.html(String(pad(), Charsets.UTF_8))

        req.path == "/i" -> {
            val (w, h) = screen()
            Http.text(200, "$w $h " + if (injectReady()) "on" else "off")
        }

        req.path == "/e" && req.method == "POST" -> {
            val (w, h) = screen()
            val acts = Wire.parse(body, w, h)
            if (acts.isNotEmpty()) onActs(acts)
            Http.text(200, "")
        }

        req.path == "/favicon.ico" -> Http.response(204, ByteArray(0))

        req.method == "POST" -> Http.text(404, "")
        else -> Http.text(404, "없는 길입니다")
    }

    private fun pad(): ByteArray {
        page?.let { return it }
        val b = try {
            ctx.assets.open("pad.html").use { it.readBytes() }
        } catch (e: Exception) {
            "<!doctype html><meta charset=utf-8><p>조작 쪽을 읽지 못했습니다.".toByteArray(Charsets.UTF_8)
        }
        page = b
        return b
    }

    /** CRLF 까지 한 줄. 너무 길면 null 을 돌려 연결을 끊습니다. */
    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) return out.toString("ISO-8859-1").trimEnd('\r')
            if (out.size() >= LINE_MAX) return null
            out.write(b)
        }
    }

    private fun readBytes(input: BufferedInputStream, n: Int): ByteArray {
        if (n <= 0) return ByteArray(0)
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val got = input.read(buf, read, n - read)
            if (got < 0) break
            read += got
        }
        return if (read == n) buf else buf.copyOf(read)
    }
}
