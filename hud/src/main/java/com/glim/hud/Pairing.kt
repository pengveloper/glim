package com.glim.hud

import java.security.SecureRandom

/**
 * 짝짓기.
 *
 * 서버는 집 Wi-Fi 안에 열려 있으므로, 같은 Wi-Fi 에 붙은 다른 기기가 안경을 조작하지 못하게
 * 열쇠를 하나 겁니다. 열쇠는 렌즈에 뜨는 QR 안에 들어 있어서, 안경을 쓴 사람만 볼 수 있습니다.
 * 앱을 켤 때마다 새로 만들고, 끄면 사라집니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Pairing {

    /** 헷갈리는 글자(0 O 1 I l)를 뺀 32자. 사람이 눈으로 받아 적을 수도 있게. */
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    const val LENGTH = 8

    fun newKey(rnd: java.util.Random = SecureRandom()): String {
        val sb = StringBuilder(LENGTH)
        repeat(LENGTH) { sb.append(ALPHABET[rnd.nextInt(ALPHABET.length)]) }
        return sb.toString()
    }

    /**
     * 길이를 흘리지 않고 견줍니다. 맞는 자리까지 일찍 끝나지 않게 모든 글자를 봅니다.
     */
    fun matches(expected: String, given: String?): Boolean {
        val g = given.orEmpty()
        if (expected.isEmpty()) return false
        var diff = expected.length xor g.length
        for (i in expected.indices) {
            val c = if (i < g.length) g[i].code else 0
            diff = diff or (expected[i].code xor c)
        }
        return diff == 0
    }

    /** 휴대폰이 열 주소. 이 글이 그대로 QR 이 됩니다. */
    fun url(host: String, port: Int, key: String) = "http://$host:$port/?k=$key"

    /** 사람이 받아 적을 때 쓰는 모양: ABCD-EFGH. */
    fun pretty(key: String) = if (key.length == LENGTH) key.substring(0, 4) + "-" + key.substring(4) else key
}
