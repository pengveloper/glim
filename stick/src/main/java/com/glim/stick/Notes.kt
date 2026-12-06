package com.glim.stick

import com.glim.kit.Spots

/**
 * 붙임쪽지의 규칙. 쪽지 하나는 방 안의 한 방향에 붙은 글입니다([Spots.One] 의 extra 에 붙인 때를 적습니다).
 * 곳(거실, 책상, 현관)마다 쪽지 묶음이 따로 있습니다.
 */
object Notes {

    const val MAX_CHARS = 40
    const val MAX_NOTES = 30

    /** 말이 없는 안경에서 고를 것들. */
    val QUICK = listOf("우산 챙기기", "약 먹기", "불 끄기", "충전하기", "택배 확인", "물 주기", "쓰레기 버리기", "열쇠")
    val PLACES = listOf("거실", "책상", "부엌", "현관", "침실", "회사")

    /** 받아 적은 말에서 쪽지에 적을 글만. "…라고 붙여 줘" 같은 꼬리는 뗍니다. */
    fun tidy(said: String): String {
        var t = said.trim().replace(Regex("\\s+"), " ")
        t = t.replace(Regex("\\s*(이라고|라고)?\\s*(붙여|적어|메모해|써|남겨)\\s*(줘|줄래|놔|둬|주세요)?[.!]*$"), "")
        t = t.replace(Regex("^(여기에?|여기다)\\s+"), "").trim().trimEnd('.', '!', ',')
        return if (t.length <= MAX_CHARS) t else t.take(MAX_CHARS - 1).trimEnd() + "…"
    }

    fun make(az: Double, alt: Double, text: String, now: Long, id: String = Spots.id()): Spots.One = Spots.One(id, az, alt, text, now.toString())

    /**
     * 붙일 자리. 이미 쪽지가 있는 자리에 겹치면 위로 조금씩 올려 붙입니다. 글자가 포개져 못 읽게 되지 않게.
     */
    fun place(list: List<Spots.One>, az: Double, alt: Double, gap: Double = 5.0): Pair<Double, Double> {
        var a = alt
        repeat(4) {
            if (list.none { Spots.apart(az, a, it.az, it.alt) < gap }) return az to a
            a = (a + gap).coerceAtMost(80.0)
        }
        return az to a
    }

    /** 덧붙이기. 너무 많으면 가장 오래된 것부터 떨어집니다. */
    fun add(list: List<Spots.One>, one: Spots.One): List<Spots.One> = (list + one).takeLast(MAX_NOTES)

    fun at(one: Spots.One): Long = one.extra.toLongOrNull() ?: 0L

    fun ago(now: Long, at: Long): String {
        val m = ((now - at) / 60000).coerceAtLeast(0)
        return when {
            at <= 0 -> ""
            m < 1 -> "방금"
            m < 60 -> "${m}분 전"
            m < 24 * 60 -> "${m / 60}시간 전"
            m < 48 * 60 -> "어제"
            else -> "${m / (24 * 60)}일 전"
        }
    }

    /** 기준을 맞출 때 볼 쪽지: 가장 오래 붙어 있던 것. 어디 붙였는지 기억하기 가장 쉽습니다. */
    fun anchor(list: List<Spots.One>): Spots.One? = list.minByOrNull { at(it).let { t -> if (t <= 0) Long.MAX_VALUE else t } }

    fun places(saved: String?): List<String> = saved.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf("거실") }
    fun placeKey(name: String) = "notes:" + name.replace('\n', ' ').trim()
}
