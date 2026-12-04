package com.glim.ask

/**
 * 안경에는 키보드가 없습니다. 그래서 모델 주소와 키는 휴대폰이나 PC에서 QR로 만들어
 * 안경 카메라로 읽습니다(tools/setup-qr.html).
 *
 * QR 안에 들어가는 글:
 *
 *   GLIM1 url=http://192.168.0.12:11434/v1 model=qwen2.5-vl key=sk-xxx name=집PC
 *
 * 값에 빈칸이 필요하면 따옴표로 묶습니다: name="거실 PC".
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 시험에서 그대로 돌아갑니다.
 */
object Setup {

    const val PREFIX = "GLIM1"

    /** 설정 한 벌. [key]는 비어 있을 수 있습니다(집에 띄운 모델은 키가 없는 경우가 많습니다). */
    data class Conf(
        val url: String,
        val model: String,
        val key: String = "",
        val name: String = "",
    ) {
        /** 렌즈 아랫줄에 쓸 짧은 이름. 이름을 안 넣었으면 주소의 호스트만 보여 줍니다. */
        fun label(): String = if (name.isNotBlank()) name else host()

        fun host(): String {
            val s = url.substringAfter("://", url)
            return s.substringBefore('/').substringBefore(':')
        }

        /** 집 안 주소로 보이면 true. 아랫줄에 "집 PC"인지 바깥인지 알려 주는 데 씁니다. */
        fun isLocal(): Boolean {
            val h = host()
            return h == "localhost" || h == "127.0.0.1" || h.endsWith(".local") ||
                h.startsWith("10.") || h.startsWith("192.168.") ||
                Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(h)
        }

        /** 채팅 끝점. 주소 끝에 /v1이 있든 없든 맞춰 줍니다. */
        fun chatUrl(): String {
            val base = url.trimEnd('/')
            return when {
                base.endsWith("/chat/completions") -> base
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
        }
    }

    /** 읽기 실패 이유. 렌즈에 그대로 띄울 수 있게 한 줄씩 짧게 씁니다. */
    sealed interface Result {
        data class Ok(val conf: Conf) : Result
        data class Bad(val reason: String) : Result
    }

    fun parse(raw: String?): Result {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return Result.Bad("빈 QR입니다")
        if (!text.startsWith(PREFIX)) return Result.Bad("Glim 설정 QR이 아닙니다")

        val fields = fields(text.removePrefix(PREFIX).trim())
        val url = fields["url"].orEmpty().trim()
        val model = fields["model"].orEmpty().trim()

        if (url.isEmpty()) return Result.Bad("주소(url)가 없습니다")
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return Result.Bad("주소는 http:// 나 https:// 로 시작해야 합니다")
        }
        if (model.isEmpty()) return Result.Bad("모델 이름(model)이 없습니다")

        return Result.Ok(
            Conf(
                url = url,
                model = model,
                key = fields["key"].orEmpty().trim(),
                name = fields["name"].orEmpty().trim(),
            )
        )
    }

    /**
     * `a=1 b="두 낱말" c=3` 을 map 으로. 따옴표 안의 빈칸은 지키고, 모르는 열쇠는 그냥 담아 둡니다.
     */
    internal fun fields(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length) break

            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            i = eq + 1
            if (i >= s.length) { out[key] = ""; break }

            val value: String
            if (s[i] == '"') {
                val end = s.indexOf('"', i + 1)
                if (end < 0) { value = s.substring(i + 1); i = s.length }
                else { value = s.substring(i + 1, end); i = end + 1 }
            } else {
                var end = i
                while (end < s.length && !s[end].isWhitespace()) end++
                value = s.substring(i, end)
                i = end
            }
            if (key.isNotEmpty()) out[key] = value
        }
        return out
    }
}
