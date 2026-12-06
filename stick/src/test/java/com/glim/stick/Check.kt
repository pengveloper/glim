package com.glim.stick

import com.glim.kit.Checks
import com.glim.kit.Spots

object Check : Checks() {
    fun run(): Int {
        start()
        part("Notes · 쪽지에 적을 글")
        same("그대로", Notes.tidy(" 우유  사기 "), "우유 사기")
        same("꼬리 떼기", Notes.tidy("우유 사기라고 붙여 줘"), "우유 사기")
        same("다른 꼬리", Notes.tidy("내일 아홉 시 치과 적어 줘."), "내일 아홉 시 치과")
        same("머리 떼기", Notes.tidy("여기에 택배 확인 남겨 놔"), "택배 확인")
        same("글 속의 낱말은 건드리지 않는다", Notes.tidy("편지 써서 부치기"), "편지 써서 부치기")
        ok("긴 글은 줄인다", Notes.tidy("가".repeat(80)).let { it.length == Notes.MAX_CHARS && it.endsWith("…") })
        same("빈 말", Notes.tidy("  붙여 줘 "), "")

        part("Notes · 붙이는 자리")
        val a = Notes.make(30.0, 0.0, "우산", 1000L, "a")
        same("빈 자리는 그대로", Notes.place(emptyList(), 30.0, 0.0), 30.0 to 0.0)
        same("겹치면 위로", Notes.place(listOf(a), 31.0, 1.0), 31.0 to 6.0)
        val b = Notes.make(31.0, 6.0, "열쇠", 2000L, "b")
        same("또 겹치면 더 위로", Notes.place(listOf(a, b), 31.0, 1.0), 31.0 to 11.0)
        same("떨어진 자리는 그대로", Notes.place(listOf(a, b), 60.0, 0.0), 60.0 to 0.0)
        var many: List<Spots.One> = emptyList()
        for (i in 0 until 40) many = Notes.add(many, Notes.make(i.toDouble(), 0.0, "n$i", i.toLong() + 1, "i$i"))
        same("너무 많으면 오래된 것부터 떨어진다", many.size to many.first().text, Notes.MAX_NOTES to "n10")

        part("Notes · 때 · 기준 · 곳")
        val now = 10L * 24 * 3600 * 1000
        same("방금", Notes.ago(now, now - 20_000), "방금")
        same("분", Notes.ago(now, now - 5 * 60_000), "5분 전")
        same("시간", Notes.ago(now, now - 3 * 3600_000), "3시간 전")
        same("어제", Notes.ago(now, now - 30 * 3600_000), "어제")
        same("며칠", Notes.ago(now, now - 5L * 24 * 3600_000), "5일 전")
        same("때를 모르면 비운다", Notes.ago(now, 0), "")
        same("붙인 때", Notes.at(a), 1000L)
        same("기준은 가장 오래된 쪽지", Notes.anchor(listOf(b, a))?.id, "a")
        same("때가 없는 것은 뒤로", Notes.anchor(listOf(Spots.One("x", 0.0, 0.0, "x"), b))?.id, "b")
        same("쪽지가 없으면", Notes.anchor(emptyList()), null)
        same("곳 읽기", Notes.places("거실\n\n책상\n거실"), listOf("거실", "책상"))
        same("처음에는 거실", Notes.places(null), listOf("거실"))
        same("적었다 읽으면 같다", Spots.read(Spots.write(listOf(a, b))).map { it.text to Notes.at(it) }, listOf("우산" to 1000L, "열쇠" to 2000L))
        return done()
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
