package com.glim.neck

import com.glim.kit.Checks

object Check : Checks() {

    /** [ms] 동안 초당 다섯 번 같은 각도를 넣습니다. */
    private fun run(st0: Neck.State, t0: Long, ms: Long, pitch: Double): Triple<Neck.State, Long, Int> {
        var st = st0; var t = t0; var n = 0
        while (t < t0 + ms) { t += 200; val (s, nudge) = Neck.feed(st, pitch, t); st = s; if (nudge) n++ }
        return Triple(st, t, n)
    }

    fun run(): Int {
        start()
        part("Neck · 이어서 숙인 시간")
        var (st, t, n) = run(Neck.State(), 1000, 2 * 60_000, -35.0)
        ok("이 분은 아직", n == 0 && st.streak in 118_000..120_000, st.streak)
        run(st, t, 70_000, -35.0).let { st = it.first; t = it.second; n = it.third }
        same("삼 분이 되면 한 번 알린다", n, 1)
        run(st, t, 60_000, -35.0).let { st = it.first; t = it.second; n = it.third }
        same("곧바로 또 알리지는 않는다", n, 0)
        run(st, t, 130_000, -35.0).let { st = it.first; t = it.second; n = it.third }
        same("삼 분 더 지나면 다시", n, 1)
        same("알린 횟수", st.nudges, 2)

        // 잠깐 든 것은 쉰 게 아닙니다.
        var a = run(Neck.State(), 1000, 100_000, -30.0)
        a = run(a.first, a.second, 4_000, 0.0)
        ok("잠깐 들어도 이어진다", a.first.streak >= 99_000, a.first.streak)
        a = run(a.first, a.second, 90_000, -30.0)
        same("이어서 삼 분이면 알린다", a.third, 1)
        a = run(a.first, a.second, 12_000, 5.0)
        same("십 초 넘게 들면 끊긴다", a.first.streak, 0L)
        ok("가장 길었던 것은 남는다", a.first.longest >= 190_000, a.first.longest)
        a = run(a.first, a.second, 170_000, -30.0)
        same("끊긴 뒤에는 처음부터 다시 센다", a.third, 0)

        // 앱이 가려져 있던 시간은 세지 않습니다.
        var b = run(Neck.State(), 1000, 10_000, -30.0).first
        b = Neck.feed(b, -30.0, 10_000_000).first
        ok("벌어진 사이는 세지 않는다", b.down <= 10_000, b.down)

        val c = run(run(Neck.State(), 1000, 30_000, -30.0).first, 31_000, 90_000, 0.0).first
        same("숙인 몫", Neck.share(c), 25)
        same("본 적이 없으면 0", Neck.share(Neck.State()), 0)

        near("똑바로면 5kg", Neck.load(0.0), 5.0, 0.01)
        near("30도면 18kg", Neck.load(-30.0), 18.0, 0.01)
        near("60도면 27kg", Neck.load(-60.0), 27.0, 0.01)
        near("사이는 잇는다", Neck.load(-22.5), 15.0, 0.01)
        near("젖힌 것은 5kg", Neck.load(20.0), 5.0, 0.01)
        same("초", Neck.span(45_000), "45초")
        same("분과 초", Neck.span(185_000), "3분 5초")
        same("긴 분", Neck.span(25 * 60_000L), "25분")
        same("시간", Neck.span(3_900_000), "1시간 5분")
        same("자세", listOf(-50.0, -25.0, 0.0, -12.0, 30.0).map { Neck.pose(it) }, listOf("깊이 숙임", "숙임", "바른 자세", "조금 숙임", "젖힘"))
        ok("알림 말에 시간이 들어간다", Neck.nudge(Neck.State(streak = 180_000)).contains("3분"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
