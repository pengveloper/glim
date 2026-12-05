package com.glim.stretch

import com.glim.kit.Checks
import com.glim.stretch.Stretch.Move
import com.glim.stretch.Stretch.Pose

object Check : Checks() {

    private fun hold(st0: Stretch.State, t0: Long, ms: Long, p: Pose): Pair<Stretch.State, Long> {
        var st = st0; var t = t0; var stepped = false
        while (t < t0 + ms) { t += 50; st = Stretch.feed(st, p, t); if (st.stepped) stepped = true }
        return st.copy(stepped = stepped) to t
    }

    fun run(): Int {
        start()
        part("Stretch · 정말 갔는지 보기")
        val base = Pose(350.0, -3.0, 1.0)
        near("왼쪽으로 45도", Stretch.reach(Move.LEFT, base, Pose(305.0, -3.0, 1.0)), 1.0, 0.001)
        near("북쪽을 넘어 오른쪽으로", Stretch.reach(Move.RIGHT, base, Pose(35.0, -3.0, 1.0)), 1.0, 0.001)
        near("반대로 가면 0", Stretch.reach(Move.LEFT, base, Pose(20.0, -3.0, 1.0)), 0.0, 0.001)
        near("왼쪽으로 기울이기", Stretch.reach(Move.TILT_L, base, Pose(350.0, -3.0, -24.0)), 1.0, 0.001)
        near("숙이기는 처음 자세에서부터", Stretch.reach(Move.DOWN, base, Pose(350.0, -38.0, 1.0)), 1.0, 0.001)
        near("젖히기 반", Stretch.reach(Move.UP, base, Pose(350.0, 9.5, 1.0)), 0.5, 0.001)
        ok("넘치게 가도 끝이 있다", Stretch.reach(Move.RIGHT, base, Pose(150.0, -3.0, 1.0)) <= 1.2)

        var st = Stretch.feed(Stretch.State(), base, 0)
        ok("처음 자세를 기준으로 잡는다", st.base == base && st.move == Move.LEFT)
        var (s, t) = hold(st, 0, 5000, Pose(305.0, -3.0, 1.0))
        ok("닿은 채 머무는 동안 시간이 간다", s.held in 4900..5000 && s.at == 0, s.held)
        ok("남은 초는 올려서 센다", Stretch.left(s) in 1..2 && Stretch.left(Stretch.State(held = 5001)) == 1 && Stretch.left(Stretch.State(held = 6000)) == 0, Stretch.left(s))
        // 덜 가면 멈춥니다.
        hold(s, t, 3000, Pose(335.0, -3.0, 1.0)).let { s = it.first; t = it.second }
        ok("덜 가면 시간이 멈춘다", s.held in 4900..5000 && s.at == 0, s.held)
        hold(s, t, 1200, Pose(305.0, -3.0, 1.0)).let { s = it.first; t = it.second }
        ok("채우면 넘어간다", s.at == 1 && s.stepped && s.recenter, s)
        // 가운데로 돌아오기 전에는 다음 동작이 세어지지 않습니다.
        hold(s, t, 2000, Pose(305.0, -3.0, 1.0)).let { s = it.first; t = it.second }
        ok("가운데로 와야 다음을 센다", s.recenter && s.held == 0L)
        hold(s, t, 500, Pose(352.0, -4.0, 2.0)).let { s = it.first; t = it.second }
        ok("돌아오면 풀린다", !s.recenter)
        ok("돌아온 방위가 새 기준", s.base!!.yaw == 352.0 && s.base!!.pitch == -3.0)

        // 한 바퀴.
        var r = Stretch.feed(Stretch.State(), Pose(0.0, 0.0, 0.0), 0); var rt = 0L
        val there = mapOf(Move.LEFT to Pose(315.0, 0.0, 0.0), Move.RIGHT to Pose(45.0, 0.0, 0.0),
            Move.TILT_L to Pose(0.0, 0.0, -25.0), Move.TILT_R to Pose(0.0, 0.0, 25.0),
            Move.DOWN to Pose(0.0, -35.0, 0.0), Move.UP to Pose(0.0, 25.0, 0.0))
        for (m in Stretch.ROUND) {
            hold(r, rt, 6500, there[m]!!).let { r = it.first; rt = it.second }
            hold(r, rt, 500, Pose(0.0, 0.0, 0.0)).let { r = it.first; rt = it.second }
        }
        ok("여섯 동작이면 한 바퀴", r.rounds == 1 && r.at == 0, r)

        // 끊겼다 이어지면 그 사이는 세지 않습니다.
        var g = Stretch.feed(Stretch.State(), Pose(0.0, 0.0, 0.0), 0)
        g = Stretch.feed(g, Pose(315.0, 0.0, 0.0), 100)
        g = Stretch.feed(g, Pose(315.0, 0.0, 0.0), 60_000)
        ok("벌어진 사이는 세지 않는다", g.held <= 100, g.held)

        same("안내: 덜 갔을 때", Stretch.cue(Stretch.State(), 0.2), "턱이 왼쪽 어깨를 보게")
        same("안내: 거의", Stretch.cue(Stretch.State(), 0.7), "조금만 더")
        same("안내: 닿았을 때", Stretch.cue(Stretch.State(held = 2500), 1.0), "그대로 4초")
        ok("안내: 돌아오기", Stretch.cue(Stretch.State(recenter = true), 0.0).contains("가운데"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
