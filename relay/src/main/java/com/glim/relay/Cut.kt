package com.glim.relay

/**
 * 소리를 말 토막으로 자르는 규칙. 안드로이드 없이 시험됩니다.
 * 100ms 조각의 크기(RMS)를 받아, 말이 이어지는 동안 모으고 잠깐 쉬면(또는 너무 길어지면) 한 토막으로 내보냅니다.
 * 처음부터 끝까지 조용했던 토막은 버립니다(보내 봐야 헛들림만 생깁니다).
 */
class Cut(
    private val quietRms: Double = 220.0,
    private val minMs: Int = 2500,
    private val maxMs: Int = 7000,
    private val pauseMs: Int = 500,
    private val stepMs: Int = 100,
) {
    private var ms = 0
    private var silent = 0
    private var voiced = 0

    enum class Say { KEEP, SEND, DROP }

    /** 조각 하나를 더하고, 지금까지 모은 것을 어떻게 할지. SEND/DROP 이면 새로 모읍니다. */
    fun feed(rms: Double): Say {
        ms += stepMs
        if (rms < quietRms) silent += stepMs else { silent = 0; voiced += stepMs }
        val out = when {
            ms >= maxMs -> if (voiced >= 400) Say.SEND else Say.DROP
            ms >= minMs && silent >= pauseMs -> if (voiced >= 400) Say.SEND else Say.DROP
            voiced == 0 && ms >= 1500 -> Say.DROP
            else -> Say.KEEP
        }
        if (out != Say.KEEP) { ms = 0; silent = 0; voiced = 0 }
        return out
    }
}
