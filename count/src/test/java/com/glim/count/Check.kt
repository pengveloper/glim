package com.glim.count

import com.glim.kit.Checks
import com.glim.count.Reps.Kind
import kotlin.math.PI
import kotlin.math.sin

object Check : Checks() {

    /** 사인 꼴 신호를 50Hz 로 넣고 센 횟수를 돌려줍니다. */
    private fun wave(kind: Kind, amp: Double, periodMs: Double, cycles: Int, bias: Double = 0.0, noise: Double = 0.0,
                     st0: Reps.State = Reps.State(kind), t0: Long = 0): Pair<Reps.State, Long> {
        var st = st0; var t = t0
        for (i in 0..50) { t += 20; st = Reps.feed(st, bias, t).first }
        val n = (cycles * periodMs / 20).toInt()
        for (i in 1..n) {
            t += 20
            val v = bias + amp * sin(2 * PI * i * 20 / periodMs) + noise * (if (i % 2 == 0) 1 else -1)
            st = Reps.feed(st, v, t).first
        }
        for (i in 0..50) { t += 20; st = Reps.feed(st, bias, t).first }
        return st to t
    }

    fun run(): Int {
        start()
        part("Reps · 운동 세기")
        same("스쿼트 열 번", wave(Kind.SQUAT, 3.0, 2500.0, 10).first.count, 10)
        same("떨림이 섞여도 열 번", wave(Kind.SQUAT, 3.0, 2500.0, 10, noise = 0.5).first.count, 10)
        same("살짝 움직인 것은 세지 않는다", wave(Kind.SQUAT, 0.6, 2500.0, 10).first.count, 0)
        same("걷는 흔들림은 스쿼트가 아니다", wave(Kind.SQUAT, 1.2, 550.0, 20).first.count, 0)
        same("팔굽혀펴기 여덟 번", wave(Kind.PUSHUP, 2.2, 1800.0, 8).first.count, 8)
        same("줄넘기 서른 번", wave(Kind.ROPE, 9.0, 430.0, 30).first.count, 30)

        // 윗몸일으키기는 고개 각도로. 누운 자세(-70도)에서 일어난 자세(0도)까지.
        same("윗몸일으키기 다섯 번", wave(Kind.SITUP, 35.0, 3000.0, 5, bias = -35.0).first.count, 5)
        same("고개만 조금 끄덕인 것은 아니다", wave(Kind.SITUP, 10.0, 2000.0, 8, bias = -5.0).first.count, 0)

        // 자세를 바꾸고 머물면 그게 새 기준입니다.
        var st = Reps.State(Kind.SITUP); var t = 0L
        for (i in 0..100) { t += 20; st = Reps.feed(st, 0.0, t).first }
        for (i in 0..500) { t += 20; st = Reps.feed(st, -70.0, t).first }
        same("누운 채 있는 것은 한 번이 아니다", st.count, 0)
        val after = wave(Kind.SITUP, 30.0, 3000.0, 3, bias = -40.0, st0 = st, t0 = t)
        ok("새 자세에서 다시 센다", after.first.count in 2..3, after.first.count)

        val s = wave(Kind.SQUAT, 3.0, 2000.0, 8).first
        ok("빠르기를 안다(분당 30)", Reps.pace(s) in 28..32, Reps.pace(s))
        same("두 번은 해야 빠르기가 나온다", Reps.pace(Reps.State()), 0)

        // 쉬었다 이어 해도 이어서 셉니다.
        val a = wave(Kind.SQUAT, 3.0, 2500.0, 5)
        val b = wave(Kind.SQUAT, 3.0, 2500.0, 5, st0 = a.first, t0 = a.second + 30_000)
        same("쉬었다 해도 이어 센다", b.first.count, 10)
        same("처음으로", Reps.reset(b.first).count, 0)
        same("종목을 바꾸면 처음부터", Reps.reset(b.first, Kind.ROPE).kind, Kind.ROPE)

        same("세는 말", listOf(1, 3, 10, 12, 20, 21, 35, 60).map { Reps.word(it) },
            listOf("하나", "셋", "열", "열둘", "스물", "스물하나", "서른다섯", "60"))
        ok("줄넘기는 열 번마다 말한다", !Reps.speaks(Kind.ROPE, 7) && Reps.speaks(Kind.ROPE, 20) && Reps.speaks(Kind.SQUAT, 7))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
