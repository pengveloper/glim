package com.glim.doze

import com.glim.kit.Checks

object Check : Checks() {

    private class Run(var st: Doze.State = Doze.State(), var t: Long = 0) {
        val alarms = ArrayList<Doze.Alarm>()
        /** [ms] 에 걸쳐 [to] 까지 고르게 움직입니다. */
        fun go(to: Double, ms: Long): Run {
            val from = if (st.base.isNaN()) to else st.last
            val n = (ms / 20).toInt().coerceAtLeast(1)
            for (i in 1..n) { t += 20; val (s, a) = Doze.feed(st, from + (to - from) * i / n, t); st = s; if (a != null) alarms.add(a) }
            return this
        }
        fun stay(ms: Long, wobble: Double = 0.0): Run {
            val p = st.last; val n = (ms / 20).toInt()
            for (i in 1..n) { t += 20; val (s, a) = Doze.feed(st, p + if (i % 2 == 0) wobble else -wobble, t); st = s; if (a != null) alarms.add(a) }
            return this
        }
    }

    fun run(): Int {
        start()
        part("Doze · 꾸벅과 축 처짐")
        val nod = Run().go(-5.0, 20).stay(3000).go(-25.0, 1800).go(-8.0, 350).stay(1000)
        same("천천히 떨어졌다 홱 들리면 꾸벅", nod.alarms, listOf(Doze.Alarm.NOD))

        val read = Run().go(-5.0, 20).stay(3000).go(-35.0, 1500).stay(8000, 0.3)
        same("책을 보려고 숙인 것은 아니다", read.alarms, emptyList<Doze.Alarm>())
        read.go(-5.0, 1500).stay(1000)
        same("천천히 든 것도 아니다", read.alarms, emptyList<Doze.Alarm>())

        val glance = Run().go(0.0, 20).stay(2000).go(-20.0, 150).go(0.0, 150).stay(1000)
        same("빠르게 아래를 힐끗 본 것은 아니다", glance.alarms, emptyList<Doze.Alarm>())

        val small = Run().go(0.0, 20).stay(2000).go(-8.0, 1500).go(0.0, 300).stay(1000)
        same("조금 까딱인 것은 아니다", small.alarms, emptyList<Doze.Alarm>())

        val slump = Run().go(-5.0, 20).stay(3000).go(-38.0, 2500).stay(21_000, 0.05)
        same("숙인 채 꼼짝 않으면 축 처짐", slump.alarms, listOf(Doze.Alarm.SLUMP))

        val busy = Run().go(-5.0, 20).stay(3000).go(-38.0, 2500)
        for (i in 0..30) { busy.go(-41.0, 350).go(-36.0, 350) }
        same("숙이고도 움직이면 깨어 있는 것", busy.alarms, emptyList<Doze.Alarm>())

        val twice = Run().go(-5.0, 20).stay(3000).go(-25.0, 1800).go(-8.0, 350).stay(600).go(-27.0, 1500).go(-9.0, 300).stay(500)
        same("곧바로 또 울리지는 않는다", twice.alarms.size, 1)
        twice.stay(7000).go(-27.0, 1800).go(-8.0, 350).stay(500)
        same("쉬고 나면 다시 알아챈다", twice.alarms.size, 2)
        same("횟수를 센다", twice.st.nods, 2)

        // 자세를 바꿔 앉으면 그게 새 평소가 됩니다.
        val shift = Run().go(0.0, 20).stay(2000).go(-6.0, 3000).stay(20_000, 0.2).go(-26.0, 1800).go(-9.0, 350).stay(500)
        same("새 자세에서도 꾸벅을 안다", shift.alarms, listOf(Doze.Alarm.NOD))

        val gap = Run().go(0.0, 20).stay(1000)
        gap.t += 60_000; gap.go(-30.0, 20).stay(1000)
        same("끊겼다 이어지면 새로 시작한다", gap.alarms, emptyList<Doze.Alarm>())

        same("기분", listOf(0, 2, 5).map { Doze.mood(it) }.map { it.take(3) }, listOf("또렷함", "졸음이", "쉬어야"))
        ok("알림 말", Doze.say(Doze.Alarm.NOD).contains("꾸벅") && Doze.say(Doze.Alarm.SLUMP).contains("일어나"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
