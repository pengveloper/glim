package com.glim.vocab

import com.glim.kit.Checks

object Check : Checks() {
    private const val DAY = 86_400_000L

    fun run(): Int {
        start()
        part("Deck · 잊을 만할 때 다시")
        val c = Deck.Card("apple", "사과")
        val a = Deck.answer(c, true, 1000)
        ok("맞히면 다음 칸, 하루 뒤", a.box == 1 && a.due == 1000 + DAY && a.seen == 1 && a.missed == 0, a)
        val b = Deck.answer(Deck.answer(a, true, 2000), true, 3000)
        ok("거듭 맞히면 사이가 벌어진다", b.box == 3 && b.due == 3000 + 7 * DAY, b)
        val m = Deck.answer(b, false, 4000)
        ok("틀리면 첫 칸, 십 분 뒤", m.box == 0 && m.due == 4000L + 600_000L && m.missed == 1, m)
        var top = c
        repeat(9) { top = Deck.answer(top, true, 0) }
        same("마지막 칸에서 더 가지 않는다", top.box, 4)

        val all = listOf(Deck.Card("a", "1", 2, 500), Deck.Card("b", "2", 0, 900), Deck.Card("c", "3", 0, 100), Deck.Card("d", "4", 1, 5000))
        same("차례: 아래 칸, 오래 기다린 것부터", Deck.due(all, 1000).map { it.front }, listOf("c", "b", "a"))
        same("아직 때가 안 된 것은 빼고", Deck.due(all, 50).size, 0)
        same("바꿔 끼우기", Deck.replace(all, Deck.Card("b", "2", 3, 7)).first { it.front == "b" }.box, 3)

        val merged = Deck.merge(all, listOf("e" to "5", "A" to "다른 뜻", " f " to " 6 ", "" to "빈", "g" to ""), 77)
        same("새 것만 더한다", merged.map { it.front }, listOf("a", "b", "c", "d", "e", "f"))
        ok("있던 것의 배운 정도는 그대로", merged.first { it.front == "a" }.box == 2 && merged.first { it.front == "a" }.back == "1")
        ok("새 것은 바로 물을 차례", merged.first { it.front == "e" }.due == 77L)
        same("같은 것을 두 번 넣어도 한 번", Deck.merge(emptyList(), listOf("x" to "1", "X" to "2"), 0).size, 1)

        same("적었다 읽으면 같다", Deck.read(Deck.write(merged)), merged)
        same("깨진 줄은 건너뛴다", Deck.read("\nonly\nok\t뜻\n\t없음").map { it.front }, listOf("ok"))
        same("칸 번호가 이상하면 고쳐 읽는다", Deck.read("w\t뜻\t99\t5")[0].box, 4)
        same("칸마다 몇 장", Deck.boxes(all), listOf(2, 1, 1, 0, 0))

        same("다음 카드: 지금", Deck.nextIn(all, 1000), "지금")
        same("다음 카드: 분", Deck.nextIn(listOf(Deck.Card("a", "1", 0, 600_000)), 1), "10분 뒤")
        same("다음 카드: 시간", Deck.nextIn(listOf(Deck.Card("a", "1", 0, 5 * 3_600_000L)), 0), "5시간 뒤")
        same("다음 카드: 날", Deck.nextIn(listOf(Deck.Card("a", "1", 0, 3 * DAY + 5)), 0), "3일 뒤")
        same("카드가 없으면", Deck.nextIn(emptyList(), 0), "")
        ok("처음 낱말들", Deck.STARTER.size >= 30 && Deck.STARTER.map { it.first }.toSet().size == Deck.STARTER.size)

        // 한 바퀴 돌려 봅니다: 반은 알고 반은 모른다고 답하면, 모른 것만 십 분 뒤에 다시 나옵니다.
        var deck = Deck.merge(emptyList(), Deck.STARTER.take(10), 0)
        Deck.due(deck, 0).forEachIndexed { i, card -> deck = Deck.replace(deck, Deck.answer(card, i % 2 == 0, 0)) }
        same("십 분 뒤에는 모른 것 다섯", Deck.due(deck, 600_000).size, 5)
        same("하루 뒤에는 전부", Deck.due(deck, DAY).size, 10)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
