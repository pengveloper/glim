package com.glim.hue

import com.glim.kit.Checks
import com.glim.kit.Tint

object Check : Checks() {
    private fun n(r: Int, g: Int, b: Int) = Hue.name(Tint.Rgb(r, g, b))

    fun run(): Int {
        start()
        part("Hue · 색 이름")
        val h = Hue.hsv(Tint.Rgb(255, 128, 0))
        near("주황의 색상", h.h, 30.1, 0.2); near("채도", h.s, 1.0, 0.001); near("밝기", h.v, 1.0, 0.001)
        near("파랑의 색상", Hue.hsv(Tint.Rgb(0, 0, 255)).h, 240.0, 0.001)
        near("자홍의 색상", Hue.hsv(Tint.Rgb(255, 0, 128)).h, 329.9, 0.2)
        same("무채색의 색상은 0", Hue.hsv(Tint.Rgb(90, 90, 90)).h, 0.0)

        same("기본 색", listOf(n(230, 20, 20), n(255, 140, 0), n(250, 220, 30), n(150, 220, 40), n(30, 160, 60), n(20, 170, 170), n(30, 90, 230), n(140, 60, 200)),
            listOf("빨강", "주황", "노랑", "연두", "초록", "청록", "파랑", "보라"))
        same("무채색", listOf(n(5, 5, 5), n(250, 250, 250), n(190, 190, 190), n(120, 120, 120), n(55, 55, 55)),
            listOf("검정", "흰색", "밝은 회색", "회색", "어두운 회색"))
        same("갈색은 어두운 주황", n(130, 80, 30), "갈색")
        same("고동색", n(70, 40, 20), "고동색")
        same("베이지", n(225, 205, 165), "베이지")
        same("카키", n(110, 110, 50), "카키")
        same("분홍은 옅은 빨강", n(250, 170, 180), "분홍")
        same("하늘색", n(150, 205, 245), "하늘색")
        same("남색", n(20, 30, 90), "남색")
        same("어두운 초록", n(15, 80, 30), "어두운 초록")
        same("연한 초록", n(170, 230, 180), "연한 초록")
        same("어두운 빨강", n(100, 10, 15), "어두운 빨강")
        same("자주", n(190, 30, 150), "자주")
        same("살짝 물든 흰색은 흰색", n(250, 248, 240), "흰색")

        same("헷갈리는 색", Hue.twins("초록"), "빨강·갈색·주황")
        same("꾸밈말이 붙어도", Hue.twins("어두운 빨강"), "초록·갈색")
        same("헷갈릴 게 없는 색", Hue.twins("흰색"), "")
        same("색 값", Hue.hex(Tint.Rgb(255, 128, 0)), "#FF8000")
        ok("빛", Hue.light(20.0).contains("어두워") && Hue.light(250.0).contains("너무 세") && Hue.light(120.0).isEmpty())

        val s = Hue.Steady()
        for (i in 0..20) s.feed(Tint.Rgb(200 + (i % 3) * 4, 30, 30))
        ok("떨림을 고르게", s.value()!!.r in 202..206, s.value())
        ok("색이 바뀌면 바로 따라간다", s.feed(Tint.Rgb(20, 30, 220)) == Tint.Rgb(20, 30, 220))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
