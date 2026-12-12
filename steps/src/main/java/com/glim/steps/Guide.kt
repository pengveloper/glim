package com.glim.steps

/**
 * 단계 안내 — 손이 바쁠 때 다음 할 일을 눈앞에.
 *
 * 요리책이나 조립 설명서는 손으로 넘겨야 합니다. 손에 밀가루가 묻었거나 드라이버를
 * 쥐고 있을 때가 바로 다음 단계가 궁금한 때입니다. 여기서는 무엇을 할지 말하면
 * 단계로 나뉘어 한 번에 하나씩 뜨고, 끄덕이면 다음으로 넘어갑니다.
 *
 * 한 단계에 "5분" 같은 시간이 들어 있으면 저절로 재고, 두 번 톡 하면 지금 하고 있는 것을
 * 찍어서 그 단계가 제대로 됐는지 봐 줍니다.
 */
object Guide {

    const val MAX = 12

    /** @param seconds 그 단계에 든 기다리는 시간. 없으면 0. */
    data class Step(val text: String, val seconds: Int)

    fun system(): String =
        "너는 손이 바쁜 사람에게 일의 차례를 알려 준다. 묻는 일을 $MAX 단계 이내로 나눠, 한 줄에 한 단계씩 번호를 붙여 적는다. " +
            "한 단계는 한 문장, 사십 자 이내, 한 가지 행동만. 기다려야 하면 그 시간을 숫자로 적는다(예: 5분 끓인다). " +
            "재료나 준비물이 있으면 첫 단계에 모아 적는다. 머리말, 맺음말, 설명은 쓰지 않는다."

    fun ask(task: String): String = "'${task.trim()}' 하는 차례를 알려 줘."

    /** 모델의 답에서 단계를 뽑습니다. "1. …", "1) …", "- …" 꼴을 다 받습니다. */
    fun parse(reply: String): List<Step> {
        val out = ArrayList<Step>()
        for (raw in reply.lines()) {
            val line = raw.trim().replace(Regex("[*_`#]+"), "")
            val m = Regex("^(?:\\d{1,2}\\s*[.):]|[-•·]|\\d{1,2}단계[.:]?)\\s*(.+)$").find(line) ?: continue
            val text = m.groupValues[1].trim()
            if (text.length < 2) continue
            out.add(Step(text.take(120), seconds(text)))
            if (out.size >= MAX) break
        }
        return out
    }

    /** 글 속의 시간을 초로. "5분", "1시간 30분", "30초", "2~3분"(큰 쪽), "10분간". */
    fun seconds(text: String): Int {
        var total = 0
        for (m in Regex("(?:\\d+\\s*[~∼-]\\s*)?(\\d+)\\s*(시간|분|초)").findAll(text)) {
            val n = m.groupValues[1].toIntOrNull() ?: continue
            total += n * when (m.groupValues[2]) { "시간" -> 3600; "분" -> 60; else -> 1 }
        }
        return if (total > 12 * 3600) 0 else total
    }

    data class State(val task: String = "", val steps: List<Step> = emptyList(), val at: Int = 0, val timerEnd: Long = 0) {
        val now: Step? get() = steps.getOrNull(at)
        val last: Boolean get() = at >= steps.size - 1
    }

    /** 다음 단계로. 그 단계에 시간이 있으면 재기 시작합니다. */
    fun go(st: State, by: Int, now: Long): State {
        if (st.steps.isEmpty()) return st
        val to = (st.at + by).coerceIn(0, st.steps.size - 1)
        if (to == st.at && st.timerEnd != 0L) return st
        val secs = st.steps[to].seconds
        return st.copy(at = to, timerEnd = if (secs > 0) now + secs * 1000L else 0)
    }

    fun start(task: String, steps: List<Step>, now: Long): State = go(State(task, steps, 0, 0), 0, now)

    /** 남은 시간(초). 시간이 없는 단계면 −1. */
    fun left(st: State, now: Long): Int = if (st.timerEnd == 0L) -1 else ((st.timerEnd - now + 999) / 1000).toInt().coerceAtLeast(0)

    fun checkSystem(): String = "너는 일하는 사람의 안경 카메라 사진을 보고, 지금 단계가 제대로 됐는지 한두 문장으로 말한다. " +
        "됐으면 '됐습니다' 로 시작하고, 아니면 무엇을 더 해야 하는지 말한다. 사진으로 알 수 없으면 알 수 없다고 한다."

    fun checkAsk(st: State): String = "하고 있는 일: ${st.task}. 지금 단계: ${st.now?.text.orEmpty()}. 이 단계가 제대로 됐어?"

    /** 소리로 읽을 말. */
    fun speak(st: State): String {
        val s = st.now ?: return ""
        return (if (st.last && st.steps.size > 1) "마지막. " else "${st.at + 1}. ") + s.text
    }
}
