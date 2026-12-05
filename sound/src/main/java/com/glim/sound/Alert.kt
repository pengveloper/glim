package com.glim.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 소리 알림 — 놓치면 안 되는 소리를 눈으로.
 *
 * 이어폰을 끼고 있거나 귀가 잘 안 들릴 때, 뒤에서 오는 사이렌이나 화재 경보를 놓칩니다.
 * 이 앱은 소리를 받아 적지 않습니다. 소리의 **모양**만 봅니다.
 *
 *  - 큰 소리: 평소보다 갑자기 훨씬 커진 것(경적, 고함, 무언가 떨어지는 소리).
 *  - 경보음: 높고(2~4kHz) 맑은 한 음이 끊어졌다 이어졌다 되풀이되는 것(화재 감지기, 타이머).
 *  - 사이렌: 맑은 한 음이 오르내리며 길게 이어지는 것(구급차, 소방차, 경찰차).
 *
 * 소리는 64ms 토막으로 받아 그 자리에서 셈만 하고 버립니다. 어디에도 남지 않습니다.
 */
object Alert {

    enum class Kind(val say: String, val hint: String) {
        LOUD("큰 소리", "둘레를 한 번 보세요"),
        ALARM("경보음", "삐— 삐— 하는 소리가 이어집니다"),
        SIREN("사이렌", "긴급차가 가까이 있을 수 있습니다"),
    }

    const val BANDS = 32
    const val LO = 300.0
    const val HI = 4000.0
    /** 같은 알림은 이만큼 지나야 다시 울립니다(ms). */
    const val REST_MS = 6000L

    /** 띠 k 의 가운데 주파수. 로그 간격입니다. */
    fun center(k: Int): Double = LO * (HI / LO).pow(k.toDouble() / (BANDS - 1))

    /** 한 토막에서 뽑은 것. */
    data class Frame(val db: Double, val peak: Double, val tonal: Double)

    /** Goertzel 로 띠마다의 세기를 냅니다. FFT 보다 느리지만 띠가 적어 충분하고, 표가 필요 없습니다. */
    fun frame(x: ShortArray, n: Int, rate: Int): Frame {
        var e = 0.0
        for (i in 0 until n) e += x[i].toDouble() * x[i]
        val rms = sqrt(e / n)
        val db = if (rms < 1.0) -90.0 else 20 * log10(rms / 32768.0)
        var best = 0; var bestP = 0.0; var total = 0.0
        val p = DoubleArray(BANDS)
        // 토막의 양 끝을 눌러 줍니다. 그러지 않으면 한 음이 모든 띠로 번져 맑은 음을 못 알아봅니다.
        val w = window(n)
        val xw = DoubleArray(n) { x[it] * w[it] }
        for (k in 0 until BANDS) {
            val c = 2 * cos(2 * PI * center(k) / rate)
            var s1 = 0.0; var s2 = 0.0
            for (i in 0 until n) { val s0 = xw[i] + c * s1 - s2; s2 = s1; s1 = s0 }
            p[k] = s1 * s1 + s2 * s2 - c * s1 * s2
            total += p[k]
            if (p[k] > bestP) { bestP = p[k]; best = k }
        }
        // 한 음은 이웃 띠 하나에 걸쳐 나옵니다. 봉우리와 양옆을 합쳐 온 세기와 견줍니다.
        val near = bestP + (if (best > 0) p[best - 1] else 0.0) + (if (best < BANDS - 1) p[best + 1] else 0.0)
        // 봉우리 자리를 양옆 세기로 조금 더 정확히.
        var kf = best.toDouble()
        if (best in 1 until BANDS - 1) {
            val a = ln(p[best - 1] + 1); val b = ln(p[best] + 1); val g = ln(p[best + 1] + 1)
            val den = a - 2 * b + g
            if (abs(den) > 1e-9) kf += (0.5 * (a - g) / den).coerceIn(-0.5, 0.5)
        }
        return Frame(db, LO * (HI / LO).pow(kf / (BANDS - 1)), if (total <= 0) 0.0 else near / total)
    }

    private var win = DoubleArray(0)
    private fun window(n: Int): DoubleArray {
        if (win.size != n) win = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / (n - 1)) }
        return win
    }

    data class State(
        val at: Long = 0,
        /** 평소 소리 크기. 천천히 따라갑니다. */
        val floor: Double = -60.0,
        /** 최근 토막들: 시각, 맑은 음인지, 그 높이. */
        val recent: List<Triple<Long, Boolean, Double>> = emptyList(),
        val rest: Map<Kind, Long> = emptyMap(),
    )

    private fun isTone(f: Frame): Boolean = f.tonal > 0.72 && f.db > -45.0

    fun feed(st: State, f: Frame, now: Long): Pair<State, Kind?> {
        if (st.at == 0L || now - st.at > 1500 || now < st.at) {
            return State(at = now, floor = f.db.coerceAtMost(-30.0), rest = st.rest) to null
        }
        val dt = now - st.at
        val jump = f.db - st.floor
        // 평소 크기는 조용해질 때는 빨리, 시끄러워질 때는 천천히 따라갑니다. 큰 소리 하나가 기준을 올리지 않게.
        val rate = if (f.db < st.floor) dt / 1500.0 else dt / 12_000.0
        val recent = (st.recent + Triple(now, isTone(f), f.peak)).filter { now - it.first <= 4000 }
        val s = st.copy(at = now, floor = st.floor + (f.db - st.floor) * rate.coerceAtMost(1.0), recent = recent)
        fun free(k: Kind) = now >= (s.rest[k] ?: 0L)
        fun fire(k: Kind) = s.copy(rest = s.rest + (k to now + REST_MS)) to k

        if (free(Kind.SIREN) && siren(recent, now)) return fire(Kind.SIREN)
        if (free(Kind.ALARM) && alarm(recent)) return fire(Kind.ALARM)
        // 사이렌이나 경보로 이미 알렸다면 같은 소리를 '큰 소리' 로 또 알리지 않습니다.
        val quiet = Kind.values().all { free(it) }
        if (quiet && jump >= 20.0 && f.db >= -22.0) return fire(Kind.LOUD)
        return s to null
    }

    /** 높은 한 음이 끊어졌다 이어지기를 세 번 넘게. */
    fun alarm(recent: List<Triple<Long, Boolean, Double>>): Boolean {
        var beeps = 0; var on = false; var runStart = 0L; var lastEnd = 0L; var gaps = 0
        var prev = 0L
        for ((t, tone, hz) in recent) {
            val high = tone && hz in 1800.0..4200.0
            if (high && !on) { on = true; runStart = t; if (lastEnd != 0L && t - lastEnd in 80..1500) gaps++ }
            if (!high && on) { on = false; if (prev - runStart in 60..1200) beeps++; lastEnd = t }
            prev = t
        }
        return beeps >= 3 && gaps >= 2
    }

    /** 맑은 음이 1.6초 넘게 이어지면서 높이가 크게 오르내리는 것. */
    fun siren(recent: List<Triple<Long, Boolean, Double>>, now: Long): Boolean {
        val win = recent.filter { now - it.first <= 2400 }
        if (win.size < 12) return false
        val tones = win.filter { it.second && it.third in 450.0..2000.0 }
        if (tones.size < win.size * 0.8 || tones.last().first - tones.first().first < 1600) return false
        val lo = tones.minOf { it.third }; val hi = tones.maxOf { it.third }
        if (hi / lo < 1.25) return false
        // 높이가 띄엄띄엄 튀는 것이 아니라 미끄러지듯 움직여야 합니다.
        var smooth = 0
        for (i in 1 until tones.size) if (tones[i].third / tones[i - 1].third in 0.8..1.25) smooth++
        return smooth >= (tones.size - 1) * 0.85
    }

    /** 소리 크기를 0..1 로. 렌즈의 작은 막대에 씁니다. */
    fun level(db: Double): Double = ((db + 60.0) / 55.0).coerceIn(0.0, 1.0)
}
