package com.glim.memo

import com.glim.kit.Checks
import java.util.Calendar
import java.util.TimeZone

object Check : Checks() {
    private val seoul = TimeZone.getTimeZone("Asia/Seoul")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long {
        val c = Calendar.getInstance(seoul); c.clear(); c.set(y, mo - 1, d, h, mi); return c.timeInMillis
    }

    fun run(): Int {
        start()
        part("Memo · 넣고 꺼내기")
        var all = Memo.add(emptyList(), "  우유   사기 ", 1000)
        same("다듬어 넣는다", all, listOf(Memo.Note(1000, "우유 사기")))
        all = Memo.add(all, "회의록 보내기", 2000)
        same("새 것이 앞에", all.map { it.text }, listOf("회의록 보내기", "우유 사기"))
        same("빈 글은 넣지 않는다", Memo.add(all, "   ", 3000).size, 2)
        same("지운다", Memo.drop(all, 0).map { it.text }, listOf("우유 사기"))
        same("없는 자리를 지우면 그대로", Memo.drop(all, 9).size, 2)
        var many = emptyList<Memo.Note>()
        repeat(Memo.MAX + 20) { many = Memo.add(many, "m$it", it.toLong()) }
        ok("많으면 오래된 것부터 버린다", many.size == Memo.MAX && many.first().text == "m${Memo.MAX + 19}")

        val odd = listOf(Memo.Note(5, "첫 줄\n둘째\t줄 \\ 끝"), Memo.Note(6, "보통"))
        same("적었다 읽으면 같다", Memo.read(Memo.write(odd)), odd)
        same("한 줄에 하나", Memo.write(odd).split('\n').size, 2)
        same("깨진 줄은 건너뛴다", Memo.read("abc\n12\t살아남음\n\t없음\n9\t "), listOf(Memo.Note(12, "살아남음")))
        same("없으면 빈 목록", Memo.read(null), emptyList<Memo.Note>())

        val now = at(2026, 3, 14, 15, 5)
        same("오늘", Memo.dayName(at(2026, 3, 14, 0, 10), now, seoul), "오늘")
        same("어제(자정 직전)", Memo.dayName(at(2026, 3, 13, 23, 59), now, seoul), "어제")
        same("그저께", Memo.dayName(at(2026, 3, 12, 8, 0), now, seoul), "그저께")
        same("그보다 전", Memo.dayName(at(2026, 3, 1, 8, 0), now, seoul), "3월 1일")
        same("해가 다르면 해도", Memo.dayName(at(2025, 12, 25, 8, 0), now, seoul), "12월 25일 (2025)")
        same("오후", Memo.clock(now, seoul), "오후 3:05")
        same("자정", Memo.clock(at(2026, 3, 14, 0, 7), seoul), "오전 12:07")
        same("정오", Memo.clock(at(2026, 3, 14, 12, 0), seoul), "오후 12:00")

        val long = Memo.Note(1, "가나다라마바사 ".repeat(40))
        ok("긴 메모는 쪽으로", Memo.pages(long).size > 1 && Memo.pages(long).all { it.size <= 6 })
        same("짧은 메모는 한 쪽", Memo.pages(Memo.Note(1, "짧다")), listOf(listOf("짧다")))

        val notes = listOf(Memo.Note(at(2026, 3, 14, 9, 0), "<b>굵게</b> & 줄\n바꿈"), Memo.Note(at(2026, 3, 13, 21, 30), "어제 것"))
        val html = Memo.html(notes, now, "KEY", seoul)
        ok("날짜로 묶는다", html.indexOf("<h1>오늘</h1>") in 1 until html.indexOf("<h1>어제</h1>"))
        ok("글 속의 꺾쇠를 막는다", html.contains("&lt;b&gt;굵게&lt;/b&gt; &amp; 줄<br>바꿈") && !html.contains("<b>굵게"))
        ok("넣는 칸에 열쇠가 붙는다", html.contains("action='/add?k=KEY'"))
        ok("없을 때도 넣는 칸은 있다", Memo.html(emptyList(), now, "K", seoul).contains("<textarea"))
        same("글로만", Memo.text(notes, now, seoul), "## 오늘\n- 오전 9:00  <b>굵게</b> & 줄 바꿈\n\n## 어제\n- 오후 9:30  어제 것\n")
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
