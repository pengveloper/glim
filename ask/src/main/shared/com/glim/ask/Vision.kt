package com.glim.ask

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

/**
 * 사진 한 장과 질문을 모델에 보내고, 답을 오는 대로 돌려줍니다.
 *
 * OpenAI 꼴 `/v1/chat/completions` 하나만 씁니다. Ollama, LM Studio, vLLM, OpenAI,
 * OpenRouter가 모두 이 모양을 받으므로 집 PC에 띄운 모델이든 클라우드든 주소만 바꾸면 됩니다.
 *
 * 주소가 둘(집·밖)이면 닿는 쪽을 알아서 고릅니다. 집부터 가 보고, 집 Wi-Fi 밖이라 곧바로
 * 막히면 밖 주소로 넘어갑니다. 사람이 고르지 않고, 어느 쪽으로 갔는지만 렌즈 아랫줄에 적습니다.
 * 사진은 설정에 적힌 그 주소들 말고는 어디에도 가지 않습니다.
 */
class Vision(private val conf: Setup.Conf) {

    /** 이번에 모델에 줄 지시와 길이 한계. 비우면 렌즈용 짧은 답이 기본입니다. */
    @Volatile private var told: String? = null
    @Volatile private var cap: Int = 160

    private val cancelled = AtomicBoolean(false)

    fun cancel() = cancelled.set(true)

    interface Watcher {
        /** 글자가 붙을 때마다. [whole]은 지금까지 모인 답 전체입니다. */
        fun piece(whole: String)
        fun done(whole: String)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
        /** 어느 길로 갔는지. 집에서 밖으로 넘어가면 한 번 더 부릅니다. */
        fun road(road: Setup.Conf.Road) {}
    }

    /**
     * @param jpeg 안경 카메라가 찍어 줄여 둔 JPEG
     * @param question 말로 한 질문
     * @param lang "ko" 또는 "en". 답하는 말을 맞춥니다.
     */
    /**
     * @param system 모델에 줄 지시. 비우면 렌즈용 짧은 답을 쓰라는 기본 지시가 갑니다.
     *   확대·읽기처럼 **다른 일**을 시킬 때 여기에 다른 지시를 넣습니다.
     * @param tokens 받을 글의 길이 한계. 글자를 그대로 옮겨 적을 때는 넉넉히 둬야 합니다.
     */
    fun ask(
        jpeg: ByteArray, question: String, lang: String, w: Watcher,
        system: String? = null, tokens: Int = 160,
    ) {
        this.told = system
        this.cap = tokens
        val roads = conf.order()
        for ((i, road) in roads.withIndex()) {
            val last = i == roads.size - 1
            // 마지막 길이 아니면 짧게 끊고 다음 길로 넘어갑니다. 집 안 주소는 밖에서 곧바로 막힙니다.
            val sent = one(jpeg, question, lang, road, firstByteOnly = !last, w = w)
            if (sent) return
            if (cancelled.get()) return
        }
    }

    /** @return 답을 하나라도 받았으면 true. false 면 다음 길로 넘어갑니다. */
    private fun one(
        jpeg: ByteArray,
        question: String,
        lang: String,
        road: Setup.Conf.Road,
        firstByteOnly: Boolean,
        w: Watcher,
    ): Boolean {
        var conn: HttpURLConnection? = null
        var started = false
        try {
            conn = (URL(conf.chatUrl(road)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                // 다음 길이 남아 있으면 짧게 기다립니다. 마지막 길에서는 넉넉히 기다립니다.
                connectTimeout = if (firstByteOnly) 2500 else 8000
                readTimeout = if (firstByteOnly) 12000 else 45000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
                for ((k, v) in conf.headers(road)) setRequestProperty(k, v)
            }
            w.road(road)

            conn.outputStream.use { it.write(body(jpeg, question, lang).toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val detail = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                // 서버가 답은 했는데 거절한 경우입니다. 다른 길로 가 봐야 같은 답이 옵니다.
                w.failed(httpReason(code, detail))
                return true
            }

            val sse = Sse()
            var stop = false
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                while (!stop) {
                    if (cancelled.get()) { stop = true; break }
                    val line = r.readLine() ?: break
                    val piece = sse.line(line)
                    val bad = sse.error
                    if (bad != null) { w.failed(Sse.tidy(bad, 90)); stop = true; break }
                    if (piece.isNotEmpty()) { started = true; w.piece(Sse.tidy(sse.text())) }
                    if (sse.done) break
                }
            }
            if (stop || cancelled.get()) return true
            w.done(Sse.tidy(sse.text()))
            return true
        } catch (e: Exception) {
            if (cancelled.get()) return true
            // 글자가 이미 오기 시작했으면 다른 길로 다시 보내지 않습니다. 답이 둘로 갈립니다.
            if (started) { w.failed(reasonOf(e)); return true }
            // 조용히 다음 길로. 마지막 길이면 여기서 알려 줍니다.
            if (firstByteOnly) return false
            w.failed(reasonOf(e))
            return true
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    // ---- 보내는 글 ----

    internal fun body(jpeg: ByteArray, question: String, lang: String): JSONObject {
        // android.util.Base64 가 아니라 java.util 쪽을 씁니다. API 26부터 있고,
        // 기기 없이 도는 단위 시험에서도 그대로 돌아갑니다.
        val b64 = java.util.Base64.getEncoder().encodeToString(jpeg)
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", question))
            .put(
                JSONObject().put("type", "image_url").put(
                    "image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64")
                )
            )

        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", told ?: system(lang)))
            .put(JSONObject().put("role", "user").put("content", content))

        return JSONObject()
            .put("model", conf.model)
            .put("messages", messages)
            .put("stream", true)
            .put("max_tokens", cap)
            .put("temperature", 0.2)
    }

    companion object {
        /**
         * 답은 렌즈 여섯 줄 안에 들어가야 하고, 안 보이는 걸 지어내면 안 됩니다.
         * 사진에서 못 읽겠으면 못 읽겠다고 말하게 해 둡니다.
         */
        fun system(lang: String): String = if (lang == "en")
            "You write short answers shown on a smart-glasses lens. The picture was just taken by the " +
                "glasses camera. Say only what the picture shows, in English, at most 180 characters. " +
                "If something is too small or blurry to read, say so plainly instead of guessing. " +
                "No markdown, no lists, no emoji."
        else
            "너는 스마트 안경 렌즈에 뜨는 짧은 답을 쓴다. 사진은 안경 카메라가 방금 찍은 것이다. " +
                "사진에서 보이는 것만, 한국어로 180자 이내로 답한다. 작거나 흐려서 읽을 수 없으면 " +
                "지어내지 말고 읽을 수 없다고 말한다. 마크다운, 목록, 이모지는 쓰지 않는다."

        fun defaultQuestion(lang: String): String =
            if (lang == "en") "What is in front of me?" else "앞에 뭐가 보여?"

        internal fun httpReason(code: Int, detail: String): String = when (code) {
            401, 403 -> "키가 거절됐습니다. 설정 QR을 다시 읽어 주세요"
            404 -> "주소에 그 끝점이 없습니다. 모델 서버 주소를 확인해 주세요"
            413 -> "사진이 너무 큽니다"
            429 -> "요청이 너무 잦습니다. 잠시 뒤 다시"
            in 500..599 -> "모델 서버가 오류를 냈습니다 ($code)"
            else -> {
                val m = try { JSONObject(detail).optJSONObject("error")?.optString("message") } catch (e: Exception) { null }
                if (!m.isNullOrBlank()) Sse.tidy(m, 80) else "모델 서버가 거절했습니다 ($code)"
            }
        }

        internal fun reasonOf(e: Exception): String = when (e) {
            is UnknownHostException -> "주소를 찾지 못했습니다. 안경이 Wi-Fi에 붙어 있는지 보세요"
            is SocketTimeoutException -> "모델 서버가 답하지 않습니다"
            is SSLException -> "보안 연결이 되지 않습니다"
            else -> {
                val m = e.message.orEmpty()
                when {
                    m.contains("ECONNREFUSED", true) || m.contains("refused", true) ->
                        "모델 서버가 연결을 받지 않습니다. PC에서 켜져 있는지 보세요"
                    m.contains("ENETUNREACH", true) || m.contains("Network is unreachable", true) ->
                        "안경이 Wi-Fi에 붙어 있지 않습니다"
                    m.isBlank() -> "보내지 못했습니다"
                    else -> Sse.tidy(m, 70)
                }
            }
        }
    }
}
