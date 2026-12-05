package com.glim.tune

import com.glim.kit.Checks
import kotlin.math.PI
import kotlin.math.sin

object Check : Checks() {

    /** 배음이 섞인 줄 소리. [h] 는 2·3·4배음의 세기. */
    private fun tone(f: Double, rate: Int = 16000, n: Int = 2048, amp: Double = 6000.0,
                     h: List<Double> = listOf(0.5, 0.3, 0.15), noise: Double = 0.0): ShortArray {
        var seed = 7L
        return ShortArray(n) { i ->
            val t = i.toDouble() / rate
            var v = sin(2 * PI * f * t)
            h.forEachIndexed { k, a -> v += a * sin(2 * PI * f * (k + 2) * t + k) }
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            (amp * v / 2 + noise * (seed / 1073741824.0 - 1.0)).toInt().toShort()
        }
    }

    fun run(): Int {
        start()
        part("Pitch · 음높이 재기")
        for ((name, f) in listOf("기타 6번 줄 미" to 82.41, "기타 5번 줄 라" to 110.0, "기타 1번 줄 미" to 329.63,
            "라 440" to 440.0, "바이올린 미" to 659.26, "베이스 미" to 41.2)) {
            val got = Pitch.detect(tone(f), 2048, 16000)
            ok(name, got != null && kotlin.math.abs(got - f) < f * 0.004, got)
        }
        val low = Pitch.detect(tone(108.0), 2048, 16000)!!
        near("조금 낮은 라를 그대로 잰다", low, 108.0, 0.3)
        ok("조용하면 재지 않는다", Pitch.detect(tone(440.0, amp = 100.0), 2048, 16000) == null)
        ok("잡음은 음이 아니다", Pitch.detect(tone(440.0, amp = 0.0, noise = 5000.0), 2048, 16000) == null)
        val noisy = Pitch.detect(tone(196.0, noise = 600.0), 2048, 16000)
        ok("잡음이 조금 섞여도 잰다", noisy != null && kotlin.math.abs(noisy - 196.0) < 1.5, noisy)
        // 배음이 기본음보다 센 소리(가는 줄을 세게 뜯었을 때)에서도 옥타브를 틀리지 않습니다.
        val strong = Pitch.detect(tone(146.83, h = listOf(1.4, 0.8, 0.3)), 2048, 16000)
        ok("배음이 세도 옥타브를 지킨다", strong != null && kotlin.math.abs(strong - 146.83) < 1.0, strong)

        part("Pitch · 음 이름과 어긋남")
        val a = Pitch.note(440.0)
        ok("라4", a.midi == 69 && a.ko == "라" && a.ab == "A4" && kotlin.math.abs(a.cents) < 0.001, a)
        same("가운데 도", Pitch.note(261.63).ab, "C4")
        same("올림표", Pitch.note(277.18).ko, "도♯")
        near("20센트 낮은 라", Pitch.note(440.0 * Math.pow(2.0, -20 / 1200.0)).cents, -20.0, 0.01)
        near("기준음을 442 로", Pitch.note(442.0, 442.0).cents, 0.0, 0.001)
        near("음에서 주파수로", Pitch.freq(40), 82.41, 0.01)
        same("아주 낮은 음의 옥타브", Pitch.note(27.5).ab, "A0")

        val g = Pitch.against(84.0, Pitch.Tool.GUITAR)
        ok("가장 가까운 줄에 견준다", g.midi == 40 && g.cents > 30, g)
        same("몇 번 줄", Pitch.stringNo(g, Pitch.Tool.GUITAR), "6번 줄")
        same("1번 줄", Pitch.stringNo(Pitch.against(330.0, Pitch.Tool.GUITAR), Pitch.Tool.GUITAR), "1번 줄")
        ok("줄이 많이 풀려 있어도 그 줄 기준", Pitch.against(70.0, Pitch.Tool.GUITAR).let { it.midi == 40 && it.cents < -200 })
        same("악기를 안 고르면 가까운 반음", Pitch.against(84.0, Pitch.Tool.ANY).midi, 40)
        same("우쿨렐레 4번 줄은 높은 솔", Pitch.stringNo(Pitch.against(392.0, Pitch.Tool.UKULELE), Pitch.Tool.UKULELE), "4번 줄")

        same("맞음", Pitch.advice(-3.0), "맞습니다")
        same("낮음", Pitch.advice(-20.0), "낮음 · 조이세요")
        same("높음", Pitch.advice(18.0), "높음 · 푸세요")
        ok("많이 어긋남", Pitch.advice(-300.0).startsWith("많이 낮음"))

        val s = Pitch.Steady()
        ok("하나로는 말하지 않는다", s.feed(110.0) == null)
        s.feed(110.2); s.feed(220.0); s.feed(109.9); 
        ok("튀는 값 하나에 흔들리지 않는다", s.feed(110.1)!! in 109.8..110.3, s.value())
        s.feed(146.8)
        ok("음이 바뀌면 새로 잰다", s.feed(146.9)!! > 140)
        repeat(5) { s.feed(null) }
        ok("소리가 그치면 비운다", s.value() == null)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
