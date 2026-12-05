package com.glim.kit

/**
 * 내 모델과 주고받는 글. 주소·열쇠 설정, 보내는 글 만들기, 흘러오는 답 읽기.
 *
 * 설정은 '보고 묻기' 앱 하나에만 넣습니다(QR 한 번). 다른 Glim 앱은 그것을 같이 씁니다.
 * 주소가 둘(집 안, 집 밖)이면 집 안부터 짧게 두드려 보고 안 되면 밖으로 갑니다.
 */
object Model {

    const val PREFIX = "GLIM1"

    enum class Road { HOME, AWAY }

    data class Conf(
        val url: String, val model: String, val key: String = "", val name: String = "",
        val away: String = "", val cfId: String = "", val cfSecret: String = "",
    ) {
        fun addr(road: Road): String = if (road == Road.AWAY) away else url
        fun has(road: Road): Boolean = addr(road).isNotBlank()
        fun order(): List<Road> = Road.values().filter { has(it) }

        fun label(): String = name.ifBlank {
            url.ifBlank { away }.substringAfter("://").substringBefore('/').substringBefore(':')
        }

        fun chatUrl(road: Road): String {
            val base = addr(road).trimEnd('/')
            return when {
                base.endsWith("/chat/completions") -> base
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
        }

        /** 접근 관문의 머리글은 밖 길에만 붙입니다. 집 안 서버로 비밀이 새지 않게. */
        fun headers(road: Road): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            if (key.isNotBlank()) out["Authorization"] = "Bearer $key"
            if (road == Road.AWAY && cfId.isNotBlank() && cfSecret.isNotBlank()) {
                out["CF-Access-Client-Id"] = cfId
                out["CF-Access-Client-Secret"] = cfSecret
            }
            return out
        }
    }

    /** "GLIM1 url=… model=… key=…" 을 읽습니다. 쓸 수 없으면 null. */
    fun parse(raw: String?): Conf? {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith(PREFIX)) return null
        val f = fields(text.removePrefix(PREFIX))
        val url = f["url"].orEmpty(); val away = f["away"].orEmpty(); val model = f["model"].orEmpty()
        fun web(s: String) = s.startsWith("http://") || s.startsWith("https://")
        if (model.isBlank()) return null
        if (url.isBlank() && away.isBlank()) return null
        if ((url.isNotBlank() && !web(url)) || (away.isNotBlank() && !web(away))) return null
        return Conf(url, model, f["key"].orEmpty(), f["name"].orEmpty(), away, f["cfid"].orEmpty(), f["cfsecret"].orEmpty())
    }

    fun write(c: Conf): String {
        fun q(v: String) = if (v.any { it.isWhitespace() }) "\"$v\"" else v
        val sb = StringBuilder(PREFIX)
        for ((k, v) in listOf("url" to c.url, "away" to c.away, "model" to c.model, "key" to c.key,
            "name" to c.name, "cfid" to c.cfId, "cfsecret" to c.cfSecret)) if (v.isNotBlank()) sb.append(' ').append(k).append('=').append(q(v))
        return sb.toString()
    }

    /** `a=1 b="두 낱말"` 꼴을 풉니다. */
    fun fields(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            while (i < s.length && s[i].isWhitespace()) i++
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            i = eq + 1
            val value: String
            if (i < s.length && s[i] == '"') {
                val end = s.indexOf('"', i + 1)
                if (end < 0) { value = s.substring(i + 1); i = s.length } else { value = s.substring(i + 1, end); i = end + 1 }
            } else {
                var end = i
                while (end < s.length && !s[end].isWhitespace()) end++
                value = s.substring(i, end); i = end
            }
            if (key.isNotEmpty()) out[key] = value.trim()
        }
        return out
    }

    /**
     * 보내는 글. 사진이 있으면 같이 넣습니다.
     * @param jpegB64 base64 로 바꾼 JPEG. 없으면 글만.
     */
    fun body(model: String, system: String, user: String, jpegB64: String?, tokens: Int, temp: Double = 0.2): String {
        val content: Any = if (jpegB64 == null) user else listOf(
            mapOf("type" to "text", "text" to user),
            mapOf("type" to "image_url", "image_url" to mapOf("url" to "data:image/jpeg;base64,$jpegB64")),
        )
        return Json.write(linkedMapOf(
            "model" to model,
            "messages" to listOf(
                mapOf("role" to "system", "content" to system),
                mapOf("role" to "user", "content" to content),
            ),
            "stream" to true, "max_tokens" to tokens, "temperature" to temp,
        ))
    }

    /** 흘러오는 답(SSE)을 한 줄씩 받아 이어 붙입니다. OpenAI 꼴과 Ollama 꼴을 다 받습니다. */
    class Stream {
        var done = false; private set
        var error: String? = null; private set
        private val sb = StringBuilder()
        fun text(): String = sb.toString()

        fun line(raw: String): String {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith(":")) return ""
            val payload = if (line.startsWith("data:")) line.removePrefix("data:").trim() else line
            if (payload == "[DONE]") { done = true; return "" }
            val o = Json.obj(payload) ?: return ""
            if (o["error"] != null) {
                error = Json.str(o, "error.message").ifBlank { (o["error"] as? String).orEmpty() }
                    .ifBlank { "모델 서버가 거절했습니다" }
                done = true; return ""
            }
            val piece: String
            if (Json.list(o, "choices").isEmpty()) {
                if (o["done"] == true) done = true
                piece = Json.str(o, "message.content")
            } else {
                if (Json.str(o, "choices.0.finish_reason").isNotBlank()) done = true
                piece = Json.str(o, "choices.0.delta.content").ifEmpty { Json.str(o, "choices.0.message.content") }
            }
            if (piece.isNotEmpty()) sb.append(piece)
            return piece
        }
    }

    /** 렌즈에 올리기 전에 마크다운 기호와 군더더기 빈칸을 걷어냅니다. */
    fun tidy(s: String, max: Int = 400): String {
        var t = s.replace(Regex("[*_`#]+"), "").replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{2,}"), "\n").trim()
        if (t.length > max) t = t.take(max).trimEnd() + "…"
        return t
    }

    fun httpReason(code: Int, detail: String): String = when (code) {
        401, 403 -> "키가 거절됐습니다. 보고 묻기에서 설정 QR 을 다시 읽어 주세요"
        404 -> "주소에 그 끝점이 없습니다. 모델 서버 주소를 확인해 주세요"
        413 -> "사진이 너무 큽니다"
        429 -> "요청이 너무 잦습니다. 잠시 뒤 다시"
        in 500..599 -> "모델 서버가 오류를 냈습니다 ($code)"
        else -> Json.str(Json.parse(detail), "error.message").let { if (it.isNotBlank()) tidy(it, 80) else "모델 서버가 거절했습니다 ($code)" }
    }

    fun reason(kind: String, message: String): String = when {
        kind.contains("UnknownHost") -> "주소를 찾지 못했습니다. 안경이 Wi-Fi 에 붙어 있는지 보세요"
        kind.contains("Timeout") -> "모델 서버가 답하지 않습니다"
        kind.contains("SSL") -> "보안 연결이 되지 않습니다"
        message.contains("refused", true) -> "모델 서버가 연결을 받지 않습니다. PC 에서 켜져 있는지 보세요"
        message.contains("unreachable", true) -> "안경이 Wi-Fi 에 붙어 있지 않습니다"
        message.isBlank() -> "보내지 못했습니다"
        else -> tidy(message, 70)
    }
}
