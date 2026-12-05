package com.glim.route

/**
 * 길 찾기에 쓸 서버 주소. 바꿀 일이 드물어 기본값을 두고, 바꿀 때만 QR 로 받습니다.
 *
 *   GLIMR1 route=https://… find=https://…
 *
 * 기본은 OpenStreetMap 이 띄워 둔 공개 서버입니다. 공짜지만 남의 서버라 너무 자주
 * 부르면 막힙니다. 많이 쓰게 되면 자기 것을 띄우고 주소만 바꾸세요.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Setup {

    const val PREFIX = "GLIMR1"

    const val ROUTE = "https://valhalla1.openstreetmap.de/route"
    const val FIND = "https://nominatim.openstreetmap.org/search"

    data class Conf(val route: String = ROUTE, val find: String = FIND) {
        fun host(): String = route.substringAfter("://", route).substringBefore('/')
        fun isDefault(): Boolean = route == ROUTE && find == FIND
    }

    sealed interface Result {
        data class Ok(val conf: Conf) : Result
        data class Bad(val reason: String) : Result
    }

    fun parse(raw: String?): Result {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return Result.Bad("빈 QR 입니다")
        if (!s.startsWith(PREFIX)) return Result.Bad("길 안내 설정 QR 이 아닙니다")
        val f = fields(s.removePrefix(PREFIX).trim())
        val route = f["route"]?.trim().orEmpty().ifBlank { ROUTE }
        val find = f["find"]?.trim().orEmpty().ifBlank { FIND }
        for (u in listOf(route, find)) {
            if (!u.startsWith("http://") && !u.startsWith("https://"))
                return Result.Bad("주소는 http:// 나 https:// 로 시작해야 합니다")
        }
        return Result.Ok(Conf(route, find))
    }

    /** `a=1 b="두 낱말"` 을 풉니다. */
    internal fun fields(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            while (i < s.length && s[i].isWhitespace()) i++
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            var j = eq + 1
            val value: String
            if (j < s.length && s[j] == '"') {
                val end = s.indexOf('"', j + 1)
                if (end < 0) break
                value = s.substring(j + 1, end)
                j = end + 1
            } else {
                var end = j
                while (end < s.length && !s[end].isWhitespace()) end++
                value = s.substring(j, end)
                j = end
            }
            if (key.isNotEmpty()) out[key] = value
            i = j
        }
        return out
    }
}
