package com.glim.filler

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Habit · 버릇말 세기")
        same("낱말로 가른다", Habit.split("그래서, 제가 어제… 갔습니다!"), listOf("그래서", "제가", "어제", "갔습니다"))
        same("버릇말", Habit.filler("약간"), "약간")
        same("토씨가 붙어도", Habit.filler("뭔가가"), "뭔가")
        same("토씨 하나", Habit.filler("약간은"), "약간")
        same("요가 붙은 것", Habit.filler("근데요"), "근데")
        same("뜻이 있는 낱말은 아니다", Habit.filler("사실상"), null)
        same("이제부터는 버릇이 아니다", Habit.filler("이제부터"), null)
        same("한 글자는 혼자 있을 때만", Habit.filler("막"), "막")
        same("막내는 아니다", Habit.filler("막내"), null)
        same("그것은 아니다", Habit.filler("그것"), null)
        same("보통 낱말", Habit.filler("회의"), null)

        var st = Habit.heard(Habit.State(), "그래서 약간 뭔가 이제 그 방법이 약간 좀 그런 것 같아요", 4000)
        same("센다", st.counts, mapOf("약간" to 2, "뭔가" to 1, "이제" to 1, "그" to 1, "좀" to 1))
        same("낱말 수", st.words, 11)
        same("버릇말 합", st.fillers, 6)
        near("백 낱말에", Habit.per100(st), 54.545, 0.01)
        same("많이 쓴 차례", Habit.top(st, 2), listOf("약간" to 2, "그" to 1))

        st = Habit.heard(Habit.State(), "그 그 그 그러니까 제가 제가 말씀드린 것은", 3000)
        same("더듬은 것은 묶어서 센다", st.stutters, 2)
        ok("빈 마디는 세지 않는다", Habit.heard(Habit.State(), "   ", 1000) == Habit.State())

        // 빠르기: 4초에 20음절이면 분당 300.
        val p = Habit.heard(Habit.State(), "가나다라마 바사아자차 카타파하가 나다라마바", 4000)
        same("음절", p.syllables, 20)
        same("분당 음절", Habit.pace(p), 300)
        same("걸린 시간을 모르면 빠르기에 넣지 않는다", Habit.heard(Habit.State(), "가나다라마", 0).syllables, 0)
        same("조금 말해서는 빠르기를 말하지 않는다", Habit.pace(Habit.heard(Habit.State(), "안녕하세요", 800)), 0)
        same("빠르기 말", listOf(0, 200, 320, 400, 500).map { Habit.paceSay(it) }, listOf("", "느림", "알맞음", "조금 빠름", "빠름"))

        ok("조금 말했으면 더 말하라고", Habit.verdict(Habit.State(words = 10)).contains("조금 더"))
        ok("버릇말이 많으면 그것부터", Habit.verdict(Habit.State(counts = mapOf("약간" to 9, "좀" to 2), words = 100)).startsWith("'약간' 를 9번"))
        ok("빠르면 빠르다고", Habit.verdict(Habit.State(words = 100, syllables = 400, spoke = 50_000)).contains("빠릅니다"))
        ok("더듬으면 그것을", Habit.verdict(Habit.State(words = 100, syllables = 300, spoke = 60_000, stutters = 6)).contains("되풀이"))
        ok("좋으면 좋다고", Habit.verdict(Habit.State(words = 100, syllables = 320, spoke = 60_000, counts = mapOf("좀" to 2))).contains("좋습니다"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
