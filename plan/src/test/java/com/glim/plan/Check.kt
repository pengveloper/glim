package com.glim.plan

import com.glim.kit.Checks
import kotlin.math.atan
import kotlin.math.hypot

object Check : Checks() {
    fun run(): Int {
        start()
        part("Floor · 내려다본 각에서 바닥의 점")
        val eye = Floor.eye(171)
        near("눈높이", eye, 1.60, 1e-9)
        near("45도 아래는 눈높이만큼 앞", Floor.reach(eye, -45.0)!!, 1.60, 1e-9)
        near("얕게 볼수록 멀다", Floor.reach(eye, -20.0)!!, 4.396, 0.001)
        same("위를 보면 바닥이 아니다", Floor.reach(eye, 5.0), null)
        same("너무 얕으면 받지 않는다", Floor.reach(eye, -3.0), null)
        same("너무 멀어도 받지 않는다", Floor.reach(eye, -4.1)?.let { it > Floor.MAX_M }, null)
        near("발밑", Floor.reach(eye, -89.9)!!, 0.0, 1e-9)
        val front = Floor.point(eye, 30.0, -45.0, 30.0)!!
        near("처음 보던 쪽은 +y", front.y, 1.6, 1e-9); near("그때 x 는 0", front.x, 0.0, 1e-9)
        val right = Floor.point(eye, 120.0, -45.0, 30.0)!!
        near("오른쪽으로 90도 돌면 +x", right.x, 1.6, 1e-9); near("그때 y 는 0", right.y, 0.0, 1e-9)
        ok("먼 점일수록 1도의 오차가 크다", Floor.error(eye, -10.0) > 4 * Floor.error(eye, -30.0))
        near("가까운 점의 오차는 몇 센티", Floor.error(eye, -45.0), 0.057, 0.003)

        part("Floor · 방의 모양")
        // 가로 4m, 세로 3m 방의 한가운데에 서서 네 모서리를 봅니다.
        fun see(x: Double, y: Double): Floor.P {
            val d = hypot(x, y)
            val yaw = Math.toDegrees(Math.atan2(x, y))
            val pitch = -Math.toDegrees(atan(eye / d))
            return Floor.point(eye, yaw, pitch)!!
        }
        val room = listOf(see(-2.0, 1.5), see(2.0, 1.5), see(2.0, -1.5), see(-2.0, -1.5))
        near("되찾은 모서리 x", room[0].x, -2.0, 1e-9); near("되찾은 모서리 y", room[0].y, 1.5, 1e-9)
        near("넓이", Floor.area(room), 12.0, 1e-9)
        same("벽 네 개", Floor.walls(room, true).map { Floor.meters(it) }, listOf("4.00m", "3.00m", "4.00m", "3.00m"))
        same("닫기 전에는 세 개", Floor.walls(room, false).size, 3)
        same("넓이를 말로", Floor.areaSay(12.0), "12.0㎡ · 3.6평")
        same("점 둘은 넓이가 없다", Floor.area(room.take(2)), 0.0)
        ok("첫 점 가까이 찍으면 닫힌다", Floor.closes(room, Floor.P(-1.8, 1.4)))
        ok("멀면 닫히지 않는다", !Floor.closes(room, Floor.P(0.0, 0.0)))
        ok("점이 둘뿐이면 닫지 않는다", !Floor.closes(room.take(2), room[0]))
        near("거꾸로 돌아도 넓이는 같다", Floor.area(room.reversed()), 12.0, 1e-9)

        part("Floor · 직각 맞춤")
        // 손떨림으로 삐뚤게 찍힌 네모
        val shaky = listOf(Floor.P(0.0, 0.0), Floor.P(4.0, 0.15), Floor.P(4.1, 3.0), Floor.P(0.05, 3.1), Floor.P(-0.1, 0.1))
        val sq = Floor.square(shaky)
        near("첫 벽은 그대로", Floor.dist(sq[0], sq[1]), Floor.dist(shaky[0], shaky[1]), 1e-9)
        fun turn(a: Floor.P, b: Floor.P, c: Floor.P): Double {
            val ux = b.x - a.x; val uy = b.y - a.y; val vx = c.x - b.x; val vy = c.y - b.y
            return Math.toDegrees(Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy))
        }
        for (i in 0..2) near("모서리 ${i + 1} 은 직각", Math.abs(turn(sq[i], sq[i + 1], sq[i + 2])), 90.0, 1e-6)
        ok("돌아온 자리가 처음과 가깝다", Floor.gap(sq) < 0.2, Floor.gap(sq))
        same("점이 둘이면 그대로", Floor.square(shaky.take(2)), shaky.take(2))

        part("Floor · 눈높이 바로잡기 · 그림")
        near("실제보다 짧게 쟀으면 눈높이를 올린다", Floor.rescale(1.6, 3.6, 4.0), 1.778, 0.001)
        same("터무니없는 값은 받지 않는다", Floor.rescale(1.6, 0.05, 4.0), 1.6)
        val v = Floor.fit(room, 480.0, 300.0, 30.0)
        ok("화면 안에 든다", room.all { Floor.sx(v, it) in 30.0..450.0 && Floor.sy(v, it) in 30.0..270.0 })
        ok("위쪽이 +y", Floor.sy(v, room[0]) < Floor.sy(v, room[3]))
        near("가로세로 비율을 지킨다", (Floor.sx(v, room[1]) - Floor.sx(v, room[0])) / (Floor.sy(v, room[2]) - Floor.sy(v, room[1])), 4.0 / 3.0, 1e-9)
        val svg = Floor.svg(room, true)
        ok("그림에 벽 길이와 넓이", svg.contains("<polygon") && svg.contains("4.00m") && svg.contains("12.0㎡ · 3.6평"))
        ok("닫기 전 그림은 선", Floor.svg(room.take(3), false).contains("<polyline") && !Floor.svg(room.take(3), false).contains("평"))
        same("적었다 읽으면 같다", Floor.read(Floor.write(room)).map { Floor.meters(it.x) + Floor.meters(it.y) }, room.map { Floor.meters(it.x) + Floor.meters(it.y) })
        same("깨진 글", Floor.read("1,2;x;3,4,5;;6,7").size, 2)
        return done()
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
