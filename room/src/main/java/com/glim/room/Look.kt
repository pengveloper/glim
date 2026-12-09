package com.glim.room

import com.glim.kit.Json
import kotlin.math.abs

/**
 * 보면서 번역 · 휴대폰 소리 자막의 규칙. 안드로이드 없이 시험됩니다.
 */
object Look {

    data class Line(val src: String, val to: String)

    /** 서버 /agent/read 의 답. */
    fun lines(body: String?): List<Line>? {
        val o = Json.obj(body) ?: return null
        if (Json.at(o, "lines") == null) return null
        return Json.list(o, "lines").map { Line(Json.str(it, "src"), Json.str(it, "to")) }.filter { it.src.isNotEmpty() || it.to.isNotEmpty() }
    }

    /** 렌즈에 보일 줄: 옮긴 글을 크게, 원문은 그 아래 작게(원문만 있는 줄은 그대로). */
    fun show(l: Line): Pair<String, String> = if (l.to.isEmpty()) l.src to "" else l.to to l.src

    /** 두 장면 지문(8×6 칸 밝기)의 평균 차이. */
    fun diff(a: IntArray?, b: IntArray?): Double {
        if (a == null || b == null || a.size != b.size || a.isEmpty()) return 999.0
        var s = 0L
        for (i in a.indices) s += abs(a[i] - b[i])
        return s.toDouble() / a.size
    }

    /**
     * 언제 한 장 찍어 읽힐지. 고개가 멈춰 장면이 잠깐 가만히 있고, 지난번 읽은 장면과 달라졌을 때만.
     * 걷거나 고개를 돌리는 동안은 찍지 않습니다(흔들린 사진은 못 읽고 돈만 듭니다).
     */
    class Pace(
        private val moveAt: Double = 6.0,
        private val changeAt: Double = 10.0,
        private val stillMs: Long = 600,
        private val gapMs: Long = 1500,
    ) {
        private var prev: IntArray? = null
        private var stillFrom = 0L
        private var shotSig: IntArray? = null
        private var shotAt = 0L
        var busy = false
        var paused = false

        /** 장면 지문 하나. 지금 찍어야 하면 true(그때 busy 가 켜집니다). */
        fun frame(sig: IntArray, now: Long): Boolean {
            val moving = diff(prev, sig) > moveAt
            prev = sig.copyOf()
            if (moving || stillFrom == 0L) stillFrom = now
            if (busy || paused) return false
            if (now - stillFrom < stillMs || now - shotAt < gapMs) return false
            if (shotSig != null && diff(shotSig, sig) <= changeAt) return false
            shotSig = sig.copyOf(); shotAt = now; busy = true
            return true
        }

        /** 장면이 같아도 다시 읽게 합니다(쓸어 넘겨 "다시 읽기"). */
        fun again() { shotSig = null; shotAt = 0 }

        fun done() { busy = false }
    }

    data class Heard(val n: Int, val src: String, val to: String)
    data class Live(val on: Boolean, val fresh: Boolean, val lines: List<Heard>)

    /** 서버 /agent/live 의 답. */
    fun live(body: String?): Live? {
        val o = Json.obj(body) ?: return null
        if (Json.at(o, "on") == null) return null
        return Live(Json.at(o, "on") == true, Json.at(o, "fresh") == true,
            Json.list(o, "lines").map { Heard((Json.num(it, "n") ?: 0.0).toInt(), Json.str(it, "src"), Json.str(it, "to")) })
    }

    /** 받아 둔 줄에 새 줄을 더하고 최근 것만. */
    fun keep(old: List<Heard>, more: List<Heard>, max: Int = 12): List<Heard> =
        (old + more.filter { m -> old.none { it.n == m.n } }).sortedBy { it.n }.takeLast(max)
}
