package com.glim.ask

/**
 * 안경에는 키보드가 없습니다. 그래서 모델 주소와 키는 휴대폰이나 PC에서 QR로 만들어
 * 안경 카메라로 읽습니다(tools/setup-qr.html).
 *
 * 주소는 두 개를 둡니다. 안경을 집에서보다 밖에서 더 많이 쓰기 때문입니다.
 *
 *   url   집 Wi-Fi 안에서 닿는 주소. 빠르고 공짜입니다
 *   away  밖에서 닿는 주소. 집 PC로 뚫은 터널이든 클라우드 모델이든 넣습니다
 *
 * 둘 다 있으면 앱이 닿는 쪽을 알아서 고릅니다. 사람이 고르지 않습니다.
 *
 * QR 안에 들어가는 글:
 *
 *   GLIM1 url=http://192.168.0.12:11434/v1 away=https://ask.example.com/v1
 *         model=qwen2.5-vl key=sk-xxx name=집PC cfid=... cfsecret=...
 *
 * 값에 빈칸이 필요하면 따옴표로 묶습니다: name="거실 PC".
 * cfid·cfsecret 은 Cloudflare Access 서비스 토큰입니다. 터널 앞을 그걸로 잠가 두면
 * 주소를 알아도 남이 쓰지 못합니다.
 *
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 시험에서 그대로 돌아갑니다.
 */
object Setup {

    const val PREFIX = "GLIM1"

    /**
     * 설정 한 벌. [key]는 비어 있을 수 있습니다(집에 띄운 모델은 키가 없는 경우가 많습니다).
     * [away]도 비어 있을 수 있습니다. 그러면 집 Wi-Fi 안에서만 됩니다.
     */
    data class Conf(
        val url: String,
        val model: String,
        val key: String = "",
        val name: String = "",
        /** 밖에서 닿는 주소. 터널이든 클라우드 모델이든. */
        val away: String = "",
        /** Cloudflare Access 서비스 토큰. 밖 주소에만 붙입니다. */
        val cfId: String = "",
        val cfSecret: String = "",
    ) {
        /** 어느 쪽으로 가는지. 사람에게 보여 줄 때도, 어떤 머리글을 붙일지 고를 때도 씁니다. */
        enum class Road { HOME, AWAY }

        fun has(road: Road): Boolean = addr(road).isNotBlank()

        fun addr(road: Road): String = if (road == Road.AWAY) away else url

        /** 렌즈 아랫줄에 쓸 짧은 이름. 이름을 안 넣었으면 주소의 호스트만 보여 줍니다. */
        fun label(): String = if (name.isNotBlank()) name else host(Road.HOME)

        fun host(road: Road = Road.HOME): String {
            val s = addr(road).substringAfter("://", addr(road))
            return s.substringBefore('/').substringBefore(':')
        }

        /** 집 안 주소로 보이면 true. 아랫줄에 "집 PC"인지 바깥인지 알려 주는 데 씁니다. */
        fun isLocal(road: Road = Road.HOME): Boolean {
            val h = host(road)
            return h == "localhost" || h == "127.0.0.1" || h.endsWith(".local") ||
                h.startsWith("10.") || h.startsWith("192.168.") ||
                Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(h)
        }

        /** 채팅 끝점. 주소 끝에 /v1이 있든 없든 맞춰 줍니다. */
        fun chatUrl(road: Road = Road.HOME): String {
            val base = addr(road).trimEnd('/')
            return when {
                base.endsWith("/chat/completions") -> base
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
        }

        /**
         * 이 길에 붙일 머리글. Cloudflare Access 토큰은 밖 주소에만 붙입니다.
         * 집 Wi-Fi 안에서는 보낼 까닭이 없고, 보내면 괜히 새어 나갈 자리만 늘어납니다.
         */
        fun headers(road: Road): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            if (key.isNotBlank()) out["Authorization"] = "Bearer $key"
            if (road == Road.AWAY && cfId.isNotBlank() && cfSecret.isNotBlank()) {
                out["CF-Access-Client-Id"] = cfId
                out["CF-Access-Client-Secret"] = cfSecret
            }
            return out
        }

        /**
         * 어느 길부터 가 볼지. 늘 집부터입니다. 집 안 대역은 밖에서 곧바로 실패해
         * 기다림이 거의 없고, 집에 있을 때는 빠르고 공짜인 길을 쓰게 됩니다.
         */
        fun order(): List<Road> = when {
            !has(Road.AWAY) -> listOf(Road.HOME)
            !has(Road.HOME) -> listOf(Road.AWAY)
            else -> listOf(Road.HOME, Road.AWAY)
        }

        fun roadName(road: Road): String = when (road) {
            Road.HOME -> if (name.isNotBlank()) name else "집"
            Road.AWAY -> "밖"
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

        val away = fields["away"].orEmpty().trim()
        if (away.isNotEmpty() && !away.startsWith("http://") && !away.startsWith("https://")) {
            return Result.Bad("밖 주소(away)는 http:// 나 https:// 로 시작해야 합니다")
        }

        return Result.Ok(
            Conf(
                url = url,
                model = model,
                key = fields["key"].orEmpty().trim(),
                name = fields["name"].orEmpty().trim(),
                away = away,
                cfId = fields["cfid"].orEmpty().trim(),
                cfSecret = fields["cfsecret"].orEmpty().trim(),
            )
        )
    }

    /**
     * `a=1 b="두 낱말" c=3` 을 map 으로. 따옴표 안의 빈칸은 지키고, 모르는 열쇠는 그냥 담아 둡니다.
     */
    /** 설정을 QR 과 같은 한 줄로. 다른 Glim 앱에 넘겨줄 때 씁니다. [parse] 로 되읽힙니다. */
    fun write(c: Conf): String {
        fun q(v: String) = if (v.any { it.isWhitespace() }) "\"$v\"" else v
        val sb = StringBuilder(PREFIX)
        for ((k, v) in listOf("url" to c.url, "away" to c.away, "model" to c.model, "key" to c.key,
            "name" to c.name, "cfid" to c.cfId, "cfsecret" to c.cfSecret)) {
            if (v.isNotBlank()) sb.append(' ').append(k).append('=').append(q(v))
        }
        return sb.toString()
    }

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
