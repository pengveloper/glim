package com.glim.height

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Tall · 각도 둘로 높이")
        near("45도로 내려다보면 눈높이만큼 떨어져 있다", Tall.distance(1.6, -45.0)!!, 1.6, 0.001)
        near("10도면 훨씬 멀다", Tall.distance(1.6, -10.0)!!, 9.074, 0.01)
        ok("거의 수평이면 거리를 모른다", Tall.distance(1.6, -1.0) == null)
        ok("너무 멀면 모른다", Tall.distance(1.6, -0.3) == null)

        // 10m 떨어진 5m 나무: 밑동 -9.09도, 꼭대기 +18.78도
        val r = Tall.measure(1.6, -9.0903, 18.778)
        ok("잰다", r != null)
        near("거리", r!!.distance, 10.0, 0.02); near("높이", r.height, 5.0, 0.02)
        ok("1도 흔들림의 오차를 안다", r.margin in 0.3..1.5, r.margin)
        near("눈보다 낮은 것도 잰다", Tall.measure(1.6, -30.0, -10.0)!!.height, 1.6 - 1.6 / Math.tan(Math.toRadians(30.0)) * Math.tan(Math.toRadians(10.0)), 0.001)
        ok("꼭대기가 밑동 아래면 못 잰다", Tall.measure(1.6, -20.0, -25.0) == null)
        ok("머리 위를 보면 못 잰다", Tall.measure(1.6, -45.0, 85.0) == null)
        ok("까닭: 멀다", Tall.why(1.6, -1.0, 10.0).contains("밑동"))
        ok("까닭: 가깝다", Tall.why(1.6, -45.0, 85.0).contains("물러나"))
        ok("까닭: 거꾸로", Tall.why(1.6, -20.0, -25.0).contains("위에"))

        same("cm", Tall.say(0.734), "73cm")
        same("m 두 자리", Tall.say(5.0), "5.00m")
        same("m 한 자리", Tall.say(23.44), "23.4m")
        same("큰 것", Tall.say(123.4), "123m")
        same("낮으면 층을 말하지 않는다", Tall.floors(3.0), "")
        same("층", Tall.floors(15.2), "5층쯤")
        near("눈높이", Tall.eye(170), 1.59, 0.0001)
        ok("가까이서 올려다보면 물러나라고 한다", Tall.trust(Tall.measure(1.6, -60.0, 78.0)!!).contains("물러나"), Tall.trust(Tall.measure(1.6, -60.0, 78.0)!!))
        ok("오차가 아주 크면 어림값이라고 한다", Tall.trust(Tall.Result(1.0, 5.0, 1.2)).contains("어림"))
        ok("알맞은 거리면 오차만", !Tall.trust(Tall.measure(1.6, -12.0, 20.0)!!).contains("어림"), Tall.trust(Tall.measure(1.6, -12.0, 20.0)!!))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
