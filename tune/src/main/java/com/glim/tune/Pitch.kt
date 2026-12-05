package com.glim.tune

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 조율 — 소리의 높이를 재서 음 이름과 어긋남을 냅니다.
 *
 * 기타를 조율할 때 두 손은 줄과 줄감개에 있습니다. 조율기를 헤드에 물리거나 휴대폰을
 * 무릎에 올려놓고 고개를 숙여 봅니다. 안경에서는 바늘이 눈앞에 떠 있습니다.
 *
 * 음높이는 YIN 으로 잽니다(de Cheveigné & Kawahara, 2002). 소리를 조금씩 밀어 자기
 * 자신과 견줘서, 가장 잘 겹치는 밀림이 한 주기입니다. 단순한 겹침 찾기는 한 옥타브 위나
 * 아래를 자주 집는데, YIN 은 "처음으로 충분히 잘 겹치는 자리" 를 골라 그 실수를 줄입니다.
 */
object Pitch {

    /** 이보다 작은 소리는 재지 않습니다(16비트 기준 RMS). */
    const val QUIET = 250.0
    private const val CLEAR = 0.15

    /**
     * @param x 16비트 소리. @param n 쓸 표본 수. @param rate 초당 표본.
     * @return 음높이(Hz). 조용하거나 음이 뚜렷하지 않으면 null.
     */
    fun detect(x: ShortArray, n: Int, rate: Int, lo: Double = 38.0, hi: Double = 1400.0): Double? {
        val w = n / 2
        if (w < 64) return null
        var e = 0.0
        for (i in 0 until n) e += x[i].toDouble() * x[i]
        if (sqrt(e / n) < QUIET) return null

        val tMin = maxOf(2, (rate / hi).toInt())
        val tMax = minOf(w - 1, (rate / lo).toInt() + 1)
        val d = DoubleArray(tMax + 1)
        for (tau in 1..tMax) {
            var s = 0.0
            var j = 0
            while (j < w) { val df = (x[j] - x[j + tau]).toDouble(); s += df * df; j++ }
            d[tau] = s
        }
        // 지금까지의 평균으로 나눕니다. 밀림이 0 에 가까울 때 저절로 작아지는 것을 막습니다.
        val c = DoubleArray(tMax + 1); c[0] = 1.0
        var run = 0.0
        for (tau in 1..tMax) { run += d[tau]; c[tau] = if (run == 0.0) 1.0 else d[tau] * tau / run }

        var best = -1
        var tau = tMin
        while (tau <= tMax) {
            if (c[tau] < CLEAR) {
                while (tau + 1 <= tMax && c[tau + 1] < c[tau]) tau++
                best = tau; break
            }
            tau++
        }
        if (best < 0) {
            // 충분히 맑은 자리가 없으면 가장 나은 자리를 보되, 그것도 흐리면 음이 아닙니다.
            var m = tMin
            for (t in tMin..tMax) if (c[t] < c[m]) m = t
            if (c[m] > 0.35) return null
            best = m
        }
        // 표본 사이의 진짜 골짜기를 포물선으로 어림합니다.
        var exact = best.toDouble()
        if (best in 1 until tMax) {
            val a = c[best - 1]; val b = c[best]; val g = c[best + 1]
            val den = a - 2 * b + g
            if (abs(den) > 1e-12) exact += 0.5 * (a - g) / den
        }
        val f = rate / exact
        return if (f < lo || f > hi) null else f
    }

    private val KO = listOf("도", "도♯", "레", "레♯", "미", "파", "파♯", "솔", "솔♯", "라", "라♯", "시")
    private val AB = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

    /** @param cents 맞는 음에서 얼마나 어긋났는지. 낮으면 −, 높으면 +. 100 이 반음. */
    data class Note(val midi: Int, val cents: Double) {
        val ko: String get() = KO[Math.floorMod(midi, 12)]
        val ab: String get() = AB[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1)
    }

    fun midi(f: Double, a4: Double = 440.0): Double = 69.0 + 12.0 * ln(f / a4) / ln(2.0)
    fun freq(midi: Int, a4: Double = 440.0): Double = a4 * Math.pow(2.0, (midi - 69) / 12.0)

    /** 가장 가까운 반음. */
    fun note(f: Double, a4: Double = 440.0): Note {
        val m = midi(f, a4)
        val n = m.roundToInt()
        return Note(n, (m - n) * 100.0)
    }

    enum class Tool(val say: String, val strings: List<Int>) {
        ANY("모든 음", emptyList()),
        GUITAR("기타", listOf(40, 45, 50, 55, 59, 64)),
        UKULELE("우쿨렐레", listOf(67, 60, 64, 69)),
        VIOLIN("바이올린", listOf(55, 62, 69, 76)),
        BASS("베이스", listOf(28, 33, 38, 43)),
    }

    /** 악기를 골랐으면 가장 가까운 줄에 견줍니다. 줄에서 반음 넘게 멀어도 그 줄 기준으로 말합니다. */
    fun against(f: Double, tool: Tool, a4: Double = 440.0): Note {
        if (tool.strings.isEmpty()) return note(f, a4)
        val m = midi(f, a4)
        val s = tool.strings.minByOrNull { abs(it - m) }!!
        return Note(s, (m - s) * 100.0)
    }

    /** 몇 번 줄인지. 기타는 가장 굵은 줄이 6번입니다. */
    fun stringNo(n: Note, tool: Tool): String {
        val i = tool.strings.indexOf(n.midi)
        return if (i < 0) "" else "${tool.strings.size - i}번 줄"
    }

    const val IN_TUNE = 5.0

    fun advice(cents: Double): String = when {
        abs(cents) <= IN_TUNE -> "맞습니다"
        cents < -150 -> "많이 낮음 · 조이세요"
        cents > 150 -> "많이 높음 · 푸세요"
        cents < 0 -> "낮음 · 조이세요"
        else -> "높음 · 푸세요"
    }

    /**
     * 흔들리는 값을 가라앉힙니다: 최근 다섯의 가운뎃값.
     * 한 번 튄 값은 버리고, 같은 새 음이 두 번 이어지면 음이 바뀐 것으로 봅니다.
     */
    class Steady {
        private val last = ArrayList<Double>()
        private var odd: Double? = null
        private var misses = 0

        fun feed(f: Double?): Double? {
            if (f == null) { if (++misses > 4) { last.clear(); odd = null }; return value() }
            misses = 0
            val v = value()
            if (v != null && abs(midi(f) - midi(v)) > 0.8) {
                val o = odd
                if (o != null && abs(midi(f) - midi(o)) < 0.8) { last.clear(); last.add(o); last.add(f); odd = null }
                else odd = f
                return value()
            }
            odd = null
            last.add(f); if (last.size > 5) last.removeAt(0)
            return value()
        }

        fun value(): Double? = if (last.size < 2) null else last.sorted()[last.size / 2]
    }
}
