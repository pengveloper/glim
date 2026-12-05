package com.glim.act

import com.glim.kit.Checks
import com.glim.kit.Deed

object Check : Checks() {
    fun run(): Int {
        start()
        part("Wish · 지난 일과 고르는 길")
        val ev = (Deed.parse("""{"do":"event","title":"겨울 재즈의 밤","start":"2026-12-14T19:00","place":"블루노트"}""") as Deed.Parsed.Ok).deed
        val copy = (Deed.parse("""{"do":"copy","text":"탭\t과 줄\n바꿈"}""") as Deed.Parsed.Ok).deed
        var all = Wish.add(emptyList(), Wish.Past(1000, Deed.write(ev), true, "일정에 넣었습니다"))
        all = Wish.add(all, Wish.Past(2000, Deed.write(copy), false, "휴대폰이 답하지 않습니다"))
        same("새 것이 앞에", all.map { it.at }, listOf(2000L, 1000L))
        same("적었다 읽으면 같다", Wish.read(Wish.write(all)), all)
        same("한 줄에 하나", Wish.write(all).split('\n').size, 2)
        same("목록의 줄", all.mapNotNull { Wish.row(it) }, listOf("✗ 복사 · 탭 과 줄 바꿈", "✓ 일정 · 겨울 재즈의 밤"))
        same("읽을 수 없게 된 기록은 건너뛴다", Wish.row(Wish.Past(1, "깨진 줄", true, "")), null)
        same("깨진 줄", Wish.read("x\n5\t1\t말\t\n7\t1\t됨\t{\"do\":\"map\",\"place\":\"역\"}").map { it.at }, listOf(7L))
        var many = emptyList<Wish.Past>()
        repeat(30) { many = Wish.add(many, Wish.Past(it.toLong(), Deed.write(ev), true, "")) }
        same("스무 개까지", many.size, Wish.MAX)
        same("얼마 전", listOf(5_000L, 600_000L, 7_200_000L, 200_000_000L).map { Wish.ago(it) }, listOf("방금", "10분 전", "2시간 전", "2일 전"))

        val now = java.time.LocalDateTime.of(2026, 12, 6, 15, 40)
        val said = Wish.speak(Deed.card(ev, now))
        ok("카드를 소리로", said.startsWith("일정. 12/14 (월). 겨울 재즈의 밤.") && said.endsWith("끄덕이면 합니다."), said)
        ok("고르는 길의 말은 모델이 알아듣는 말", Wish.QUICK.size >= 6 && Wish.QUICK.all { it.length in 4..16 })
        // 고르는 길의 말이 그대로 물음에 들어갑니다.
        ok("물음에 그 말이 들어간다", Deed.ask(Wish.QUICK[0]).contains(Wish.QUICK[0]))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
