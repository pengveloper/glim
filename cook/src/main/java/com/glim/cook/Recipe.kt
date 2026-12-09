package com.glim.cook

import com.glim.kit.Json

/**
 * 요리의 규칙. 모델에게 두 번 묻습니다. 한 번은 사진을 보고 "이걸로 뭘 만들 수 있나", 한 번은 고른 요리의
 * "차례". 답은 정해진 꼴(JSON)로만 받고, 꼴을 지키지 않은 답은 버립니다.
 */
object Recipe {

    data class Idea(val dish: String, val mins: Int, val have: String, val lack: String)
    data class Step(val text: String, val sec: Int)
    data class Dish(val name: String, val steps: List<Step>)

    const val MAX_STEPS = 14
    const val STEP_CHARS = 70

    val IDEAS_SYSTEM = """
        사진에 보이는 재료로 집에서 만들 수 있는 요리를 고른다. 사진에 없는 것을 있다고 하지 않는다.
        소금·설탕·식용유·간장·후추 같은 기본 양념은 집에 있다고 본다.
        아래 꼴의 JSON 하나만 쓴다. 다른 말, 설명, 코드 표시를 쓰지 않는다.
        {"ideas":[{"dish":"요리 이름","mins":20,"have":"사진에서 쓴 재료","lack":"없어서 사야 하거나 빼도 되는 것(없으면 빈칸)"}]}
        요리는 셋까지. 가장 만들기 쉬운 것부터. 사진에 먹을 것이 보이지 않으면 {"ideas":[]} 를 쓴다.
    """.trimIndent()

    fun ideasAsk(wish: String): String =
        if (wish.isBlank()) "이 재료로 무엇을 만들 수 있을까?" else "이 재료로 무엇을 만들 수 있을까? 바라는 것: \"${wish.trim().take(80)}\""

    val STEPS_SYSTEM = """
        요리의 차례를 손이 젖은 사람이 안경으로 한 줄씩 보며 따라 하도록 쓴다.
        아래 꼴의 JSON 하나만 쓴다. 다른 말, 설명, 코드 표시를 쓰지 않는다.
        {"dish":"요리 이름","steps":[{"do":"한 가지 일만. 양과 불 세기를 함께. 서른 자 안팎","sec":0}]}
        기다리는 일(끓이기, 굽기, 재우기)에는 sec 에 초를 넣고, 아니면 0. 차례는 열둘을 넘기지 않는다.
        첫 차례는 재료 손질, 마지막은 담기. 1인분 기준. 덜 익히면 위험한 재료는 익힘의 기준을 적는다.
    """.trimIndent()

    fun stepsAsk(idea: Idea, wish: String): String =
        "요리: ${idea.dish}\n쓸 재료: ${idea.have}" + (if (idea.lack.isBlank()) "" else "\n없는 것(빼고 만든다): ${idea.lack}") +
            (if (wish.isBlank()) "" else "\n바라는 것: ${wish.trim().take(80)}")

    /** 답에서 JSON 만. 코드 표시나 앞뒤의 군말이 붙어 와도 가장 바깥 중괄호를 찾습니다. */
    fun json(reply: String?): String? {
        val s = reply.orEmpty()
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        return if (a >= 0 && b > a) s.substring(a, b + 1) else null
    }

    private fun clean(v: Any?, max: Int): String = (v as? String).orEmpty().replace(Regex("\\s+"), " ").trim().let { if (it.length <= max) it else it.take(max - 1) + "…" }

    fun ideas(reply: String?): List<Idea> {
        val o = Json.obj(json(reply)) ?: return emptyList()
        return Json.list(o, "ideas").mapNotNull { it ->
            val dish = clean(Json.at(it, "dish"), 20)
            if (dish.isEmpty()) return@mapNotNull null
            Idea(dish, (Json.num(it, "mins") ?: 0.0).toInt().coerceIn(0, 600), clean(Json.at(it, "have"), 60), clean(Json.at(it, "lack"), 60))
        }.take(3)
    }

    fun dish(reply: String?): Dish? {
        val o = Json.obj(json(reply)) ?: return null
        val steps = Json.list(o, "steps").mapNotNull { it ->
            val text = clean(Json.at(it, "do") ?: (it as? String), STEP_CHARS)
            if (text.isEmpty()) return@mapNotNull null
            val given = (Json.num(it, "sec") ?: 0.0).toInt()
            Step(text, (if (given > 0) given else secFrom(text) ?: 0).coerceIn(0, 4 * 3600))
        }.take(MAX_STEPS)
        if (steps.size < 2) return null
        return Dish(clean(Json.at(o, "dish"), 20).ifEmpty { "요리" }, steps)
    }

    /** 모델이 초를 빼먹었을 때 글에서 찾습니다. "3분", "30초", "1분 30초", "1시간". 기다리는 말이 있을 때만. */
    fun secFrom(text: String): Int? {
        if (!Regex("끓|굽|익히|익힌|볶|찌|삶|재우|재워|기다|두세요|둔다|둡니다|졸이|조리|식히|불리|데치|튀기").containsMatchIn(text)) return null
        var total = 0
        Regex("(\\d+)\\s*시간").find(text)?.let { total += (it.groupValues[1].toIntOrNull() ?: 0) * 3600 }
        Regex("(\\d+)\\s*분").find(text)?.let { total += (it.groupValues[1].toIntOrNull() ?: 0) * 60 }
        Regex("(\\d+)\\s*초").find(text)?.let { total += it.groupValues[1].toIntOrNull() ?: 0 }
        return if (total > 0) total else null
    }

    fun clock(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun wait(sec: Int): String = when {
        sec <= 0 -> ""
        sec < 60 -> "${sec}초"
        sec % 60 == 0 -> "${sec / 60}분"
        else -> "${sec / 60}분 ${sec % 60}초"
    }

    /** 귀로 읽어 줄 글. */
    fun speak(d: Dish, i: Int): String {
        val s = d.steps[i]
        return (if (i == d.steps.size - 1) "마지막. " else "${i + 1}. ") + s.text + (if (s.sec > 0) " 탭하면 ${wait(s.sec)} 동안 잽니다." else "")
    }

    /** 기다리는 시간 재기. */
    class Timer {
        private var endAt = 0L
        private var rung = false
        val running: Boolean get() = endAt > 0
        fun start(now: Long, sec: Int) { endAt = now + sec * 1000L; rung = false }
        fun stop() { endAt = 0 }
        fun left(now: Long): Int = if (endAt <= 0) 0 else ((endAt - now + 999) / 1000).toInt().coerceAtLeast(0)
        /** 막 끝났을 때 한 번만 true. */
        fun rings(now: Long): Boolean { if (endAt > 0 && now >= endAt && !rung) { rung = true; return true }; return false }
        val over: Boolean get() = rung
    }

    fun write(d: Dish): String = Json.write(mapOf("dish" to d.name, "steps" to d.steps.map { mapOf("do" to it.text, "sec" to it.sec) }))
}
