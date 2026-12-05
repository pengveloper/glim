package com.glim.sky

import com.glim.kit.Sky
import com.glim.kit.World
import kotlin.math.abs

/** 보는 쪽에서 무엇을 짚을지, 무엇으로 방위를 맞출지, 무엇을 찾아갈지. */
object Scope {

    private fun apart(a: World.Dir, b: World.Dir): Double = Sky.apart(Sky.Look(a.az, a.alt), Sky.Look(b.az, b.alt))

    /**
     * 렌즈 가운데에 가장 그럴듯한 것 하나. 가깝고 밝을수록 앞섭니다.
     * 별이나 행성이 가운데 가까이 없으면 그 둘레의 별자리 이름을 댑니다.
     */
    fun pick(dome: Dome, look: World.Dir): Dome.Thing? {
        val near = dome.things.filter { it.kind != Dome.Kind.FIGURE && apart(it.dir, look) <= 7.0 }
            .minByOrNull { apart(it.dir, look) + 0.9 * it.mag.coerceIn(-3.0, 3.5) }
        if (near != null && (apart(near.dir, look) <= 3.5 || near.kind != Dome.Kind.STAR)) return near
        val fig = dome.things.filter { it.kind == Dome.Kind.FIGURE && apart(it.dir, look) <= 14.0 }.minByOrNull { apart(it.dir, look) + it.mag * 2 }
        return near ?: fig
    }

    /**
     * 방위를 맞출 때 쓸 후보: 지금 보는 높이쯤에 떠 있는 밝은 것들. 해는 넣지 않습니다 — 똑바로 보면 안 됩니다.
     * 안경이 얹힌 기울기를 아직 몰라서 높이는 넉넉하게 봅니다.
     */
    fun fitCandidates(dome: Dome, pitch: Double, tol: Double = 13.0): List<Dome.Thing> =
        dome.things.filter {
            it.kind != Dome.Kind.SUN && it.kind != Dome.Kind.FIGURE && it.dir.alt > 4.0 &&
                abs(it.dir.alt - pitch) <= tol && (it.kind != Dome.Kind.STAR || it.mag <= 1.6)
        }.sortedBy { it.mag }.take(6)

    /** 지금 하늘에서 가장 밝은 것 몇 개. 맞출 것을 고르라고 귀띔할 때. */
    fun brightest(dome: Dome, n: Int = 4): List<Dome.Thing> =
        dome.things.filter { it.kind != Dome.Kind.SUN && it.kind != Dome.Kind.FIGURE && it.dir.alt > 8.0 }.sortedBy { it.mag }.take(n)

    /** 찾아갈 수 있는 것들: 해·달·행성은 늘, 별과 별자리는 떠 있는 것만. */
    fun targets(dome: Dome): List<Dome.Thing> =
        dome.bodies +
            dome.things.filter { it.kind == Dome.Kind.FIGURE && it.mag <= 1.0 && it.dir.alt > 12.0 }.sortedByDescending { it.dir.alt }.take(12) +
            dome.things.filter { it.kind == Dome.Kind.STAR && it.dir.alt > 6.0 }.sortedBy { it.mag }.take(10)

    /** 별의 밝기를 점의 크기로(dp). 한 등급 밝으면 눈에 두 배 반 밝습니다. */
    fun radius(mag: Double): Float = (3.4 - 0.62 * mag).coerceIn(0.9, 4.2).toFloat()

    /** 시간을 돌린 만큼을 말로. */
    fun shift(min: Int): String {
        if (min == 0) return ""
        val a = abs(min)
        return (if (min > 0) "+" else "−") + (if (a >= 60) "${a / 60}시간" else "") + (if (a % 60 != 0) "${a % 60}분" else "")
    }
}
