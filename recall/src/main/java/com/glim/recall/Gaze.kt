package com.glim.recall

import com.glim.kit.Geo
import kotlin.math.abs

/**
 * 눈길이 머문 것만 기억합니다.
 *
 * 본 것을 전부 찍으면 배터리가 한 시간을 못 가고, 기록은 흔들린 사진의 설명으로 가득 찹니다.
 * 사람의 기억도 그렇게 하지 않습니다. 눈길이 **머문** 것을 기억합니다.
 *
 * 그래서 한 장을 볼 때는 이렇습니다: 고개가 잠깐 멈췄고(머묾), 지난번 본 뒤로 다른 데를
 * 보게 됐거나 눈앞이 달라졌을 때. 같은 것을 계속 보고 있으면 이 분에 한 번만 봅니다.
 */
object Gaze {

    /** 이만큼 고개가 가만히 있어야 머문 것입니다(ms). */
    const val STEADY_MS = 600L
    /** 이보다 느리게 움직이면 가만히 있는 것입니다(도/초). */
    const val STEADY_DPS = 14.0
    /** 한 장 보고 나서 적어도 이만큼은 쉽니다(ms). */
    const val MIN_GAP_MS = 6_000L
    /** 같은 것을 계속 보고 있어도 이만큼마다 한 번은 봅니다(ms). */
    const val MAX_GAP_MS = 120_000L
    /** 지난번 본 뒤 고개가 이만큼 돌았으면 다른 데를 보는 것입니다(도). */
    const val TURN = 18.0
    /** 장면의 지문이 칸마다 평균 이만큼 달라졌으면 눈앞이 바뀐 것입니다(밝기 0~255). */
    const val CHANGED = 14.0
    /** 이보다 어두우면 보지 않습니다. 안경을 벗어 두었거나 불이 꺼진 것입니다. */
    const val DARK = 14.0
    /** 한 시간에 보는 장수의 한도. 모델과 배터리를 아낍니다. */
    const val PER_HOUR = 240

    data class State(
        val at: Long = 0, val yaw: Double = 0.0, val pitch: Double = 0.0,
        /** 이때부터 고개가 가만히 있습니다. */
        val stillSince: Long = 0,
        val shotAt: Long = 0, val shotYaw: Double = 0.0, val shotPitch: Double = 0.0,
        val shotSig: IntArray? = null,
        val hourStart: Long = 0, val hourCount: Int = 0,
    )

    /** 고개가 움직일 때마다. */
    fun feed(st: State, yaw: Double, pitch: Double, now: Long): State {
        if (st.at == 0L || now - st.at > 1000 || now <= st.at) return st.copy(at = now, yaw = yaw, pitch = pitch, stillSince = now)
        val dps = (abs(Geo.delta(st.yaw, yaw)) + abs(pitch - st.pitch)) * 1000.0 / (now - st.at)
        return st.copy(at = now, yaw = yaw, pitch = pitch, stillSince = if (dps > STEADY_DPS) now else st.stillSince)
    }

    fun steady(st: State, now: Long, ms: Long = STEADY_MS): Boolean = st.at != 0L && now - st.stillSince >= ms

    /** 두 지문이 칸마다 평균 얼마나 다른지. 전체 밝기가 같이 변한 것(구름, 자동 노출)은 빼고 봅니다. */
    fun diff(a: IntArray, b: IntArray): Double {
        if (a.size != b.size || a.isEmpty()) return 255.0
        val shift = (b.sum() - a.sum()).toDouble() / a.size
        var sum = 0.0
        for (i in a.indices) sum += abs(b[i] - a[i] - shift)
        return sum / a.size
    }

    /** 지금 한 장 볼 때인지. */
    fun due(st: State, sig: IntArray, luma: Double, now: Long): Boolean {
        if (luma < DARK) return false
        if (!steady(st, now)) return false
        if (st.shotAt != 0L && now - st.shotAt < MIN_GAP_MS) return false
        if (now - st.hourStart < 3_600_000L && st.hourCount >= PER_HOUR) return false
        if (st.shotAt == 0L) return true
        val turned = abs(Geo.delta(st.shotYaw, st.yaw)) + abs(st.pitch - st.shotPitch) >= TURN
        val changed = st.shotSig?.let { diff(it, sig) >= CHANGED } ?: true
        return turned || changed || now - st.shotAt >= MAX_GAP_MS
    }

    fun shot(st: State, sig: IntArray, now: Long): State {
        val fresh = now - st.hourStart >= 3_600_000L
        return st.copy(shotAt = now, shotYaw = st.yaw, shotPitch = st.pitch, shotSig = sig.copyOf(),
            hourStart = if (fresh) now else st.hourStart, hourCount = if (fresh) 1 else st.hourCount + 1)
    }
}
