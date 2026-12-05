package com.glim.stride

import com.glim.kit.Checks
import kotlin.math.PI
import kotlin.math.sin

object Check : Checks() {

    /** 걸음마다 사인 한 주기. [spm] 분당 걸음, [amp] 가속 폭의 절반, [limp] 좌우 길이 차(비율). */
    private fun go(spm: Double, amp: Double, secs: Int, limp: Double = 0.0, st0: Stride.State = Stride.State()): Stride.State {
        var st = st0; var t = st0.at; var phase = 0.0; var foot = 0
        val base = 60_000.0 / spm
        var n = 0
        while (n < secs * 100) {
            t += 10; n++
            val period = base * (1 + if (foot % 2 == 0) limp else -limp)
            phase += 10.0 / period
            if (phase >= 1.0) { phase -= 1.0; foot++ }
            st = Stride.feed(st, amp * sin(2 * PI * phase), t).first
        }
        return st
    }

    fun run(): Int {
        start()
        part("Stride · 머리로 재는 발걸음")
        val run = go(172.0, 9.0, 15)
        ok("케이던스 172", Stride.cadence(run) in 170..174, Stride.cadence(run))
        ok("달리는 중", Stride.running(run))
        // 사인 꼴이면 폭(봉우리~골) = 2A / (2πf)²
        val f = 172.0 / 60.0
        near("위아래 튐", Stride.bounce(run), 2 * 9.0 / ((2 * PI * f) * (2 * PI * f)) * 100, 1.2)
        ok("고르게 디디면 좌우 차가 없다", Stride.uneven(run) <= 2, Stride.uneven(run))
        ok("걸음 수를 센다", run.total in 40..44, run.total)

        val walk = go(110.0, 2.5, 15)
        ok("걷기 110", Stride.cadence(walk) in 108..112, Stride.cadence(walk))
        ok("걷기는 달리기가 아니다", !Stride.running(walk))
        ok("걷는 중이라고 한다", Stride.coach(walk, 176).startsWith("걷는 중"))

        val still = go(172.0, 0.4, 5)
        same("가만히 있으면 걸음이 아니다", Stride.cadence(still), 0)
        ok("안내: 아직", Stride.coach(still, 176).contains("잽니다"))

        // 이 꾸민 신호에서는 봉우리가 걸음의 4분의 1 자리에 있어 차가 반으로 보입니다. 그래서 두 배로 넣습니다.
        val limp = go(170.0, 9.0, 15, limp = 0.14)
        ok("절뚝이면 좌우 차가 난다", Stride.uneven(limp) in 10..18, Stride.uneven(limp))
        ok("그걸 먼저 말한다", Stride.coach(limp, 176).contains("좌우"))

        val heavy = go(150.0, 16.0, 15)
        ok("크게 튀면 튐을 말한다", Stride.bounce(heavy) > 10 && Stride.coach(heavy, 176).contains("튑니다"), Stride.bounce(heavy))
        val slow = go(158.0, 9.0, 15)
        ok("느리면 더 잘게", Stride.coach(slow, 176).contains("잘게"), Stride.coach(slow, 176))
        ok("목표쯤이면 칭찬", Stride.coach(go(176.0, 9.0, 15), 176).startsWith("좋습니다"), Stride.coach(go(176.0, 9.0, 15), 176))

        // 달리다 멈추면 묵은 걸음으로 케이던스를 말하지 않습니다.
        var s = run
        for (i in 1..1200) s = Stride.feed(s, 0.0, s.at + 10).first
        val again = go(180.0, 9.0, 6, st0 = s)
        ok("멈췄다 다시 달리면 새로 잰다", Stride.cadence(again) in 177..183, Stride.cadence(again))

        same("박자 사이", Stride.beat(180), 333L)
        same("박자는 말이 되는 범위로", Stride.beat(20), 500L)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
