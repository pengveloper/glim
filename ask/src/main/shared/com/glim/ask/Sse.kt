package com.glim.ask

import org.json.JSONObject

/**
 * OpenAI 꼴 채팅 끝점이 흘려 보내는 조각(server-sent events)을 읽습니다.
 * Ollama, LM Studio, vLLM, OpenAI, OpenRouter가 모두 같은 모양으로 보냅니다.
 *
 *   data: {"choices":[{"delta":{"content":"텀블러"}}]}
 *   data: {"choices":[{"delta":{"content":" 하나"}}]}
 *   data: [DONE]
 *
 * 한 줄씩 넣으면 새로 붙은 글자만 돌려줍니다. 안드로이드 타입을 쓰지 않아
 * (org.json 은 JVM 시험에도 넣어 둡니다) 단위 시험에서 그대로 돌아갑니다.
 */
class Sse {

    /** 다 받았으면 true. `data: [DONE]` 이나 끝 신호를 본 뒤입니다. */
    var done: Boolean = false
        private set

    /** 서버가 글 대신 잘못됐다고 보낸 경우 그 설명. 없으면 null. */
    var error: String? = null
        private set

    private val sb = StringBuilder()

    /** 지금까지 모인 답 전체. */
    fun text(): String = sb.toString()

    /**
     * 한 줄을 넣고, 그 줄에서 새로 붙은 글자를 돌려줍니다. 붙은 게 없으면 빈 문자열.
     * 빈 줄과 주석(`:`)은 그냥 넘깁니다.
     */
    fun line(raw: String): String {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith(":")) return ""

        val payload = if (line.startsWith("data:")) line.removePrefix("data:").trim() else line
        if (payload == "[DONE]") { done = true; return "" }
        if (!payload.startsWith("{")) return ""

        val piece = try {
            val o = JSONObject(payload)

            // 서버가 오류를 JSON 으로 보낼 때
            o.optJSONObject("error")?.let {
                error = it.optString("message").ifBlank { "모델 서버가 거절했습니다" }
                done = true
                return ""
            }

            val choices = o.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                // Ollama 의 네이티브 꼴도 받아 둡니다: {"message":{"content":"…"},"done":true}
                if (o.optBoolean("done", false)) done = true
                o.optJSONObject("message")?.optString("content").orEmpty()
            } else {
                val c = choices.getJSONObject(0)
                if (!c.isNull("finish_reason") && c.optString("finish_reason").isNotBlank()) done = true
                val delta = c.optJSONObject("delta")
                when {
                    delta != null -> delta.optString("content").orEmpty()
                    // stream=false 로 떨어진 서버
                    else -> c.optJSONObject("message")?.optString("content").orEmpty()
                }
            }
        } catch (e: Exception) {
            "" // 반쪽짜리 줄은 버립니다. 다음 줄이 옵니다.
        }

        if (piece.isNotEmpty()) sb.append(piece)
        return piece
    }

    companion object {
        /** 렌즈에 올리기 전에 다듬기: 마크다운 기호와 줄 끝 빈칸을 걷어냅니다. */
        fun tidy(s: String, max: Int = 180): String {
            var t = s.replace(Regex("[*_`#]+"), "")
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\n{2,}"), "\n")
                .trim()
            if (t.length > max) t = t.take(max).trimEnd() + "…"
            return t
        }
    }
}
