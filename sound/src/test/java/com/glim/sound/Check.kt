package com.glim.sound

import com.glim.kit.Checks
import kotlin.math.PI
import kotlin.math.sin

object Check : Checks() {

    private const val RATE = 16000
    private const val N = 1024
    private var seed = 99L
    private fun noise(): Double { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return seed / 1073741824.0 - 1.0 }

    /**
     * [ms] 동안의 소리를 토막 내어 넣습니다.
     * @param hz 시각(ms)을 주면 그때의 음높이. 0 이면 음 없음. @param amp 음의 세기. @param hiss 잡음 세기.
     */
    private fun play(st0: Alert.State, t0: Long, ms: Long, hiss: Double, amp: (Long) -> Double, hz: (Long) -> Double): Triple<Alert.State, Long, List<Alert.Kind>> {
        var st = st0; var t = t0; val out = ArrayList<Alert.Kind>()
        var phase = 0.0
        while (t < t0 + ms) {
            val buf = ShortArray(N) { i ->
                val now = t + i * 1000L / RATE
                phase += 2 * PI * hz(now) / RATE
                (amp(now) * sin(phase) + hiss * noise()).toInt().coerceIn(-32000, 32000).toShort()
            }
            t += N * 1000L / RATE
            val (s, k) = Alert.feed(st, Alert.frame(buf, N, RATE), t)
            st = s; if (k != null) out.add(k)
        }
        return Triple(st, t, out)
    }

    private fun room(ms: Long = 5000) = play(Alert.State(), 0, ms, 300.0, { 0.0 }, { 0.0 })

    fun run(): Int {
        start()
        part("Alert · 한 토막에서 뽑는 것")
        val tone = Alert.frame(ShortArray(N) { (8000 * sin(2 * PI * 1000.0 * it / RATE)).toInt().toShort() }, N, RATE)
        ok("맑은 음은 맑다고 본다", tone.tonal > 0.9, tone.tonal)
        ok("그 높이를 안다", tone.peak in 950.0..1050.0, tone.peak)
        near("크기", tone.db, -15.3, 0.5)
        val hiss = Alert.frame(ShortArray(N) { (8000 * noise()).toInt().toShort() }, N, RATE)
        ok("잡음은 맑지 않다", hiss.tonal < 0.5, hiss.tonal)
        same("조용함", Alert.frame(ShortArray(N), N, RATE).db, -90.0)
        near("띠의 끝", Alert.center(Alert.BANDS - 1), 4000.0, 0.01)

        part("Alert · 알아채기")
        val (r, t, none) = room()
        same("방 안 소음에는 조용하다", none, emptyList<Alert.Kind>())

        val bang = play(r, t, 600, 12000.0, { 0.0 }, { 0.0 })
        same("갑자기 큰 소리", bang.third, listOf(Alert.Kind.LOUD))

        // 화재 감지기: 3.1kHz 가 0.5초 울리고 0.5초 쉬기를 되풀이.
        val beep = play(r, t, 4500, 300.0, { if (it % 1000 < 500) 9000.0 else 0.0 }, { 3100.0 })
        ok("끊어지는 높은 음은 경보", beep.third.contains(Alert.Kind.ALARM), beep.third)
        ok("경보를 큰 소리로 또 알리지 않는다", beep.third.count { it == Alert.Kind.LOUD } <= 1, beep.third)

        // 사이렌: 650~1350Hz 를 3초에 한 번 오르내림.
        val wail = play(r, t, 5000, 300.0, { 7000.0 }, { 1000.0 + 350.0 * sin(2 * PI * it / 3000.0) })
        ok("오르내리는 긴 음은 사이렌", wail.third.contains(Alert.Kind.SIREN), wail.third)
        ok("사이렌을 경보로 잘못 보지 않는다", !wail.third.contains(Alert.Kind.ALARM), wail.third)

        // 속지 말아야 할 것들.
        val hum = play(r, t, 6000, 300.0, { 7000.0 }, { 880.0 })
        ok("한 음으로 길게 우는 것은 사이렌이 아니다", !hum.third.contains(Alert.Kind.SIREN) && !hum.third.contains(Alert.Kind.ALARM), hum.third)
        val talk = play(r, t, 6000, 2500.0, { 0.0 }, { 0.0 })
        ok("조금 시끄러워진 것은 큰 소리가 아니다", talk.third.isEmpty(), talk.third)
        val low = play(r, t, 4500, 300.0, { if (it % 1000 < 500) 9000.0 else 0.0 }, { 440.0 })
        ok("낮은 음이 끊어지는 것은 화재 경보가 아니다", !low.third.contains(Alert.Kind.ALARM), low.third)

        // 시끄러운 곳에 오래 있으면 거기가 평소가 됩니다.
        var loud = play(Alert.State(), 0, 40_000, 6000.0, { 0.0 }, { 0.0 })
        val same = play(loud.first, loud.second, 3000, 9000.0, { 0.0 }, { 0.0 })
        ok("시끄러운 곳에서는 그만큼 더 커야 알린다", same.third.isEmpty(), same.third)

        val again = play(bang.first, bang.second, 2000, 12000.0, { 0.0 }, { 0.0 })
        ok("곧바로 또 알리지 않는다", again.third.isEmpty(), again.third)
        near("막대", Alert.level(-32.5), 0.5, 0.001)
        ok("말", Alert.Kind.SIREN.say == "사이렌" && Alert.Kind.ALARM.hint.contains("삐"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
