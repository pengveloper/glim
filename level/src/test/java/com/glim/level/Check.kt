package com.glim.level

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Level · 수평과 경사")
        ok("거의 0 이면 수평", Level.flat(0.3) && Level.flat(-0.4) && !Level.flat(0.5))
        same("수평", Level.say(0.2), "수평")
        same("오른쪽이 낮다", Level.say(1.44), "오른쪽이 1.4° 낮음")
        same("왼쪽이 낮다", Level.say(-2.0), "왼쪽이 2.0° 낮음")
        same("1도는 1m 에 1.7cm", Level.drop(1.0), "1m 에 1.7cm")
        same("수평이면 어긋남 없음", Level.drop(0.0), "")
        same("오르막", Level.slope(5.0), "오르막 8.7%")
        same("내리막", Level.slope(-2.86), "내리막 5.0%")
        same("평지", Level.slope(0.1), "평지")
        ok("경사로 기준 안", Level.ramp(4.0).endsWith("안"))
        ok("경사로 기준 밖", Level.ramp(-6.0).contains("가파름"))
        same("큰 글자는 부호 없이", Level.big(-3.21), "3.2°")
        same("수평일 때 큰 글자", Level.big(0.2), "0.0°")

        val s = Level.Smooth()
        s.feed(0.0)
        var v = 0.0
        for (i in 0..200) v = s.feed(if (i % 2 == 0) 0.3 else -0.3)
        ok("잔 떨림을 누른다", kotlin.math.abs(v) < 0.1, v)
        for (i in 0..12) v = s.feed(10.0)
        ok("크게 움직이면 바로 따라간다", v > 9.5, v)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
