package com.glim.bus

/**
 * 어느 공개 API 를 쓸지와, 거기 쓸 열쇠.
 *
 * 버스 도착 정보는 공짜로 열려 있지만 **신청해서 받은 열쇠**가 있어야 합니다.
 * 안경에는 키보드가 없으니 QR 로 받습니다(`tools/bus-qr.html`).
 *
 *   GLIMB1 key=발급받은키 where=seoul
 *
 * 두 곳을 붙여 두었습니다.
 *
 *   seoul  서울시 버스운행정보 — 서울 안에서 가장 자세합니다. 혼잡도와 저상 여부까지 옵니다
 *   tago   국토교통부 전국 버스 도착정보 — 서울 밖에서 씁니다. 도시 코드가 필요합니다
 *
 * 열쇠는 둘 다 data.go.kr 에서 받습니다. 같은 열쇠가 아니라 서비스마다 따로 신청합니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Setup {

    const val PREFIX = "GLIMB1"

    enum class Where { SEOUL, TAGO }

    data class Conf(
        val key: String,
        val where: Where = Where.SEOUL,
        /** 전국 API 에서 쓰는 도시 코드. 서울은 쓰지 않습니다. */
        val city: String = "",
    ) {
        fun label(): String = when (where) {
            Where.SEOUL -> "서울시"
            Where.TAGO -> if (city.isBlank()) "전국" else "전국 · $city"
        }
    }

    sealed interface Result {
        data class Ok(val conf: Conf) : Result
        data class Bad(val reason: String) : Result
    }

    fun parse(raw: String?): Result {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return Result.Bad("빈 QR 입니다")
        if (!s.startsWith(PREFIX)) return Result.Bad("버스 설정 QR 이 아닙니다")
        val f = fields(s.removePrefix(PREFIX).trim())
        val key = f["key"]?.trim().orEmpty()
        if (key.isEmpty()) return Result.Bad("열쇠(key)가 없습니다")
        val where = when (f["where"]?.lowercase()?.trim()) {
            "tago", "전국" -> Where.TAGO
            else -> Where.SEOUL
        }
        val city = f["city"]?.trim().orEmpty()
        if (where == Where.TAGO && city.isEmpty()) {
            return Result.Bad("전국 API 는 도시 코드(city)가 있어야 합니다")
        }
        return Result.Ok(Conf(key, where, city))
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
