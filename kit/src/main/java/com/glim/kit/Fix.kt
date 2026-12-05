package com.glim.kit

/**
 * 자리 한 점과 그것이 어디서 왔는지.
 *
 * 이 안경에는 GPS 가 없는 것으로 보입니다. 그래서 자리는 세 군데서 옵니다:
 * 안경 자체(있다면), 휴대폰(HUD 커넥터가 넘겨 줌), 손으로 박아 둔 자리.
 */
data class Fix(val at: Geo.At, val acc: Double, val ms: Long, val from: From) {

    enum class From { GLASSES, PHONE, SAVED }

    companion object {
        /** 이보다 오래된 자리는 걷는 사람에게는 이미 다른 곳입니다(ms). */
        const val FRESH_MS = 20_000L

        /** "lat lon acc ms". 틀리면 null. */
        fun read(s: String?, from: From): Fix? {
            val p = s?.trim()?.split(' ') ?: return null
            if (p.size < 4) return null
            val lat = p[0].toDoubleOrNull() ?: return null
            val lon = p[1].toDoubleOrNull() ?: return null
            val acc = p[2].toDoubleOrNull() ?: return null
            val ms = p[3].toLongOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (lat == 0.0 && lon == 0.0) return null
            return Fix(Geo.At(lat, lon), acc, ms, from)
        }

        /**
         * 여럿 중 지금 쓸 하나. 싱싱한 것 가운데 가장 정확한 것, 없으면 가장 늦은 것.
         * 박아 둔 자리는 다른 것이 하나도 없을 때만 씁니다.
         */
        fun pick(all: List<Fix>, now: Long): Fix? {
            val live = all.filter { it.from != From.SAVED }
            val fresh = live.filter { now - it.ms <= FRESH_MS }
            return fresh.minByOrNull { it.acc }
                ?: live.maxByOrNull { it.ms }
                ?: all.maxByOrNull { it.ms }
        }
    }

    fun write(): String = "%.6f %.6f %.0f %d".format(at.lat, at.lon, acc, ms)

    fun fresh(now: Long): Boolean = from != From.SAVED && now - ms <= FRESH_MS

    /** 렌즈 한 줄: 어디서 온 자리인지와 얼마나 된 것인지. */
    fun say(now: Long): String {
        val src = when (from) { From.GLASSES -> "안경"; From.PHONE -> "휴대폰"; From.SAVED -> "박아 둔 자리" }
        if (from == From.SAVED) return src
        val age = (now - ms) / 1000
        return when {
            age < 20 -> "$src ±${acc.toInt()}m"
            age < 120 -> "$src ${age}초 전"
            else -> "$src ${age / 60}분 전"
        }
    }
}
