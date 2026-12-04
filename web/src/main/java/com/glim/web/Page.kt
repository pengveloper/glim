package com.glim.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * 쪽을 받아 본문만 뽑습니다.
 *
 * HTML 을 읽고 고르는 일은 WebView 안에서 합니다. 리디렉션, 문자 집합, 자바스크립트로 그려지는
 * 글까지 브라우저가 이미 처리해 두기 때문에, 직접 HTML 을 뜯는 것보다 정확합니다.
 * 뽑아낸 글은 읽기 대기열과 같은 모양이라 [Queue.read] 가 그대로 읽습니다.
 *
 * 이 WebView 는 화면에 붙지 않습니다. 사람에게 보이는 것은 렌즈에 뜨는 글뿐입니다.
 */
class Page(private val ctx: Context) {

    companion object {
        /** 한 쪽을 기다리는 시간. 안경에서 더 기다려 봐야 사람만 답답합니다. */
        const val TIMEOUT_MS = 20000L

        /**
         * evaluateJavascript 는 결과를 JSON 으로 감싸 돌려줍니다. 큰 라이브러리를 쓰지 않고
         * 문자열 하나만 푸는 것이라 여기서 직접 풉니다. 안드로이드에 기대지 않아 기기 없이 시험합니다.
         */
        fun unquote(raw: String?): String {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty() || s == "null") return ""
            if (!s.startsWith("\"") || !s.endsWith("\"") || s.length < 2) return s
            val body = s.substring(1, s.length - 1)
            val sb = StringBuilder(body.length)
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c != '\\') { sb.append(c); i++; continue }
                if (i + 1 >= body.length) break
                when (val e = body[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'u' -> {
                        val hex = body.substring(i + 2, minOf(i + 6, body.length))
                        val code = hex.toIntOrNull(16)
                        if (code != null && hex.length == 4) { sb.append(code.toChar()); i += 6 }
                        else { sb.append(e); i += 2 }
                    }
                    else -> { sb.append(e); i += 2 }
                }
            }
            return sb.toString()
        }
    }

    interface Watcher {
        fun got(doc: Reader.Doc)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    private var done = false
    private var js: String? = null

    fun cancel() {
        done = true
        ui.post { view?.let { it.stopLoading(); it.destroy() }; view = null }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun load(url: String, w: Watcher) {
        ui.post {
            done = false
            val v = WebView(ctx)
            view = v
            v.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                databaseEnabled = false
                loadsImagesAutomatically = false      // 글만 읽으므로 그림은 받지 않습니다
                blockNetworkImage = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = userAgentString + " Glim/0.1"
                mediaPlaybackRequiresUserGesture = true
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                allowFileAccess = true
                allowContentAccess = false
            }
            v.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {}

                override fun onPageFinished(view: WebView?, finished: String?) {
                    if (done) return
                    // 자바스크립트로 그려지는 쪽이 있어 조금 기다렸다 뽑습니다.
                    ui.postDelayed({ pull(finished ?: url, w) }, 350)
                }

                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (done || req?.isForMainFrame != true) return
                    finish(w, null, "쪽을 받지 못했습니다. 안경이 Wi-Fi 에 붙어 있는지 보세요")
                }
            }
            v.loadUrl(url)

            ui.postDelayed({
                if (!done) finish(w, null, "쪽이 너무 늦게 옵니다")
            }, TIMEOUT_MS)
        }
    }

    private fun pull(url: String, w: Watcher) {
        val v = view ?: return
        val code = js ?: try {
            ctx.assets.open("extract.js").use { it.readBytes() }.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            finish(w, null, "본문을 뽑는 코드를 읽지 못했습니다"); return
        }
        js = code
        v.evaluateJavascript(code) { raw ->
            if (done) return@evaluateJavascript
            val text = unquote(raw)
            val doc = Queue.read(text)
            if (doc == null || doc.blocks.isEmpty()) {
                finish(w, null, "이 쪽에서 읽을 글을 찾지 못했습니다")
            } else {
                finish(w, doc.copy(url = url, site = doc.site.ifEmpty { Addr.site(url) }), null)
            }
        }
    }

    private fun finish(w: Watcher, doc: Reader.Doc?, reason: String?) {
        if (done) return
        done = true
        ui.post { view?.let { it.stopLoading(); it.destroy() }; view = null }
        if (doc != null) w.got(doc) else w.failed(reason ?: "읽지 못했습니다")
    }
}
