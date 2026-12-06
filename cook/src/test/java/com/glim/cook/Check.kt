package com.glim.cook

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Recipe · 무엇을 만들 수 있나")
        val good = """{"ideas":[{"dish":"달걀볶음밥","mins":15,"have":"달걀, 대파, 밥","lack":""},{"dish":"대파 달걀국","mins":10,"have":"달걀, 대파","lack":"멸치 육수"}]}"""
        same("요리 둘", Recipe.ideas(good).map { it.dish to it.mins }, listOf("달걀볶음밥" to 15, "대파 달걀국" to 10))
        same("없는 것", Recipe.ideas(good)[1].lack, "멸치 육수")
        same("코드 표시와 군말이 붙어 와도", Recipe.ideas("네, 여기 있습니다.\n```json\n$good\n```\n맛있게 드세요").size, 2)
        same("셋까지만", Recipe.ideas("""{"ideas":[{"dish":"a"},{"dish":"b"},{"dish":"c"},{"dish":"d"}]}""").size, 3)
        same("이름 없는 것은 버린다", Recipe.ideas("""{"ideas":[{"mins":3},{"dish":" "},{"dish":"국"}]}""").map { it.dish }, listOf("국"))
        same("먹을 것이 안 보일 때", Recipe.ideas("""{"ideas":[]}"""), emptyList<Recipe.Idea>())
        same("꼴이 아닌 답", Recipe.ideas("죄송하지만 사진이 흐립니다"), emptyList<Recipe.Idea>())
        same("빈 답", Recipe.ideas(null), emptyList<Recipe.Idea>())
        same("터무니없는 시간은 다듬는다", Recipe.ideas("""{"ideas":[{"dish":"x","mins":-5},{"dish":"y","mins":99999}]}""").map { it.mins }, listOf(0, 600))
        ok("바라는 것이 물음에 들어간다", Recipe.ideasAsk("매운 걸로").contains("\"매운 걸로\"") && !Recipe.ideasAsk("  ").contains("바라는"))

        part("Recipe · 차례")
        val steps = """{"dish":"달걀볶음밥","steps":[{"do":"대파 한 대를 잘게 썬다","sec":0},{"do":"센 불에 기름 두 숟갈, 대파를 볶는다","sec":30},{"do":"달걀 두 개를 넣고 3분 익힌다"},{"do":"그릇에 담는다","sec":0}]}"""
        val d = Recipe.dish(steps)!!
        same("이름과 차례 수", d.name to d.steps.size, "달걀볶음밥" to 4)
        same("기다리는 시간", d.steps.map { it.sec }, listOf(0, 30, 180, 0))
        same("차례가 하나뿐이면 버린다", Recipe.dish("""{"dish":"x","steps":[{"do":"먹는다"}]}"""), null)
        same("꼴이 아니면 버린다", Recipe.dish("1. 썬다 2. 볶는다"), null)
        same("글만 온 차례도 받는다", Recipe.dish("""{"steps":["양파를 썬다","5분 볶는다"]}""")?.steps?.map { it.text to it.sec }, listOf("양파를 썬다" to 0, "5분 볶는다" to 300))
        same("이름이 없으면", Recipe.dish("""{"steps":["a를 썬다","b를 담는다"]}""")?.name, "요리")
        ok("너무 많으면 자른다", Recipe.dish("""{"steps":[${(1..30).joinToString(",") { "\"일 $it\"" }}]}""")!!.steps.size == Recipe.MAX_STEPS)
        ok("긴 글은 줄인다", Recipe.dish("""{"steps":["${"가".repeat(200)}","담는다"]}""")!!.steps[0].text.length == Recipe.STEP_CHARS)
        same("적었다 읽으면 같다", Recipe.dish(Recipe.write(d)), d)
        ok("차례를 묻는 글", Recipe.stepsAsk(Recipe.Idea("국", 10, "달걀", "육수"), "덜 짜게").let { it.contains("요리: 국") && it.contains("없는 것(빼고 만든다): 육수") && it.contains("덜 짜게") })

        part("Recipe · 글에서 시간 찾기")
        same("분", Recipe.secFrom("중불에서 3분 끓인다"), 180)
        same("분과 초", Recipe.secFrom("1분 30초 굽는다"), 90)
        same("시간", Recipe.secFrom("냉장고에서 1시간 재워 둔다"), 3600)
        same("기다리는 말이 없으면 재지 않는다", Recipe.secFrom("3분 안에 썬다"), null)
        same("양을 시간으로 읽지 않는다", Recipe.secFrom("물 500ml 를 붓는다"), null)
        same("숫자가 없으면", Recipe.secFrom("노릇해질 때까지 굽는다"), null)

        part("Recipe · 시계 · 읽어 주기")
        same("분초", Recipe.clock(185), "3:05")
        same("한 시간 넘게", Recipe.clock(3725), "1:02:05")
        same("0 아래로 가지 않는다", Recipe.clock(-3), "0:00")
        same("기다림을 말로", listOf(0, 45, 120, 90).map { Recipe.wait(it) }, listOf("", "45초", "2분", "1분 30초"))
        same("읽어 주기", Recipe.speak(d, 1), "2. 센 불에 기름 두 숟갈, 대파를 볶는다 탭하면 30초 동안 잽니다.")
        ok("마지막 차례", Recipe.speak(d, 3).startsWith("마지막. "))
        val t = Recipe.Timer()
        same("재기 전", t.running to t.left(0), false to 0)
        t.start(1000, 30)
        same("재는 중", listOf(t.left(1000), t.left(1001), t.left(30_999)), listOf(30, 30, 1))
        same("아직 울리지 않는다", t.rings(30_000), false)
        same("끝나면 한 번 울린다", listOf(t.rings(31_000), t.rings(31_500)), listOf(true, false))
        same("끝난 뒤", t.left(40_000) to t.over, 0 to true)
        t.stop()
        same("멈추면", t.running, false)
        return done()
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
