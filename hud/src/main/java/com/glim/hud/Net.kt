package com.glim.hud

/**
 * 휴대폰이 찾아올 주소 고르기.
 *
 * 안경에는 Wi-Fi 말고도 주소가 붙은 자리가 여럿 있습니다(가상 랜, 블루투스 테더링, IPv6).
 * 휴대폰이 같은 Wi-Fi 에서 바로 닿을 수 있는 IPv4 하나를 골라야 합니다.
 *
 * 고르는 규칙만 떼어 놓아 기기 없이 시험합니다.
 */
object Net {

    data class Addr(
        val iface: String,
        val ip: String,
        val up: Boolean = true,
        val loopback: Boolean = false,
    )

    /** Wi-Fi 로 쓰이는 흔한 이름. 앞에 있을수록 먼저 봅니다. */
    private val WIFI = listOf("wlan", "wifi", "ap", "eth")

    /**
     * @return 휴대폰에 알려 줄 IPv4, 없으면 null.
     */
    fun pick(all: List<Addr>): String? {
        val usable = all.filter { it.up && !it.loopback && isV4(it.ip) && !isLinkLocal(it.ip) }
        if (usable.isEmpty()) return null

        // 집 안 대역을 먼저, 그다음 이름이 Wi-Fi 같은 쪽을 먼저.
        return usable.sortedWith(
            compareBy(
                { if (isPrivate(it.ip)) 0 else 1 },
                { rank(it.iface) },
                { it.iface },
            )
        ).first().ip
    }

    private fun rank(iface: String): Int {
        val n = iface.lowercase()
        WIFI.forEachIndexed { i, p -> if (n.startsWith(p)) return i }
        return WIFI.size
    }

    fun isV4(ip: String): Boolean {
        val p = ip.split('.')
        if (p.size != 4) return false
        return p.all { it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) && it.toInt() <= 255 }
    }

    /** 169.254.x.x 는 주소를 못 받았을 때 스스로 붙이는 것이라 휴대폰이 닿지 못합니다. */
    fun isLinkLocal(ip: String) = ip.startsWith("169.254.")

    fun isPrivate(ip: String): Boolean {
        if (!isV4(ip)) return false
        val p = ip.split('.').map { it.toInt() }
        return p[0] == 10 ||
            (p[0] == 192 && p[1] == 168) ||
            (p[0] == 172 && p[1] in 16..31)
    }
}
