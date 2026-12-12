package com.glim.rsvp

/**
 * 빠르게 읽기 — 글이 한 자리에서 한 토막씩 바뀝니다.
 *
 * 글을 읽을 때 시간의 대부분은 눈을 옮기는 데 듭니다. 낱말을 한 자리에 차례로 띄우면
 * 눈이 움직일 필요가 없어 훨씬 빨리 읽습니다. 화면이 손톱만 한 안경에 딱 맞는 방식입니다.
 *
 * 영어용 앱은 낱말 하나씩 띄웁니다. 한국어는 그렇게 하면 어색합니다 — "그", "수", "것"
 * 같은 한 글자 어절이 따로 번쩍이고, 긴 어절은 한눈에 안 들어옵니다. 그래서:
 *
 *  - 짧은 어절은 앞뒤와 묶어 한 토막으로 띄웁니다("할 수 있는" 을 하나씩 끊지 않습니다).
 *  - 빠르기는 낱말 수가 아니라 글자 수로 잽니다. 긴 토막은 그만큼 오래 떠 있습니다.
 *  - 쉼표와 마침표에서 숨을 쉽니다. 문장이 끝나면 더 길게.
 */
object Rsvp {

    /** 한 토막에 담는 글자 수의 한도. 한눈에 들어오는 폭입니다. */
    const val WIDE = 7
    /** 분당 글자 수의 처음 값. 소리 내지 않고 읽는 보통 빠르기의 한 배 반쯤입니다. */
    const val CPM_DEFAULT = 700
    val SPEEDS = listOf(400, 550, 700, 850, 1000, 1200, 1500)

    /** @param sentence 몇 번째 문장에 든 토막인지. 되짚을 때 문장 단위로 갑니다. */
    data class Chunk(val text: String, val sentence: Int)

    private fun ends(w: String) = w.trimEnd('"', '\'', '”', '’', ')', '」', '』').lastOrNull()?.let { it in ".?!…。" } == true
    private fun pauses(w: String) = w.lastOrNull()?.let { it in ",;:·、—" } == true

    /** 글자만 셉니다. 문장 부호와 빈칸은 읽는 시간에 넣지 않습니다. */
    fun letters(s: String): Int = s.count { it.isLetterOrDigit() }

    fun chunks(text: String): List<Chunk> {
        val words = text.replace(Regex("\\s+"), " ").trim().split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<Chunk>()
        var cur = StringBuilder(); var sentence = 0
        fun flush() { if (cur.isNotEmpty()) { out.add(Chunk(cur.toString(), sentence)); cur = StringBuilder() } }
        for (w in words) {
            // 글자 수가 맞아도 낱말이 넷이면 한눈에 안 들어옵니다. 셋까지만 묶습니다.
            val fits = cur.isNotEmpty() && letters(cur.toString()) + letters(w) <= WIDE && cur.count { it == ' ' } < 2
            if (cur.isNotEmpty() && !fits) flush()
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
            // 쉬는 자리에서는 뒤의 것과 묶지 않습니다. 숨 쉴 자리가 사라집니다.
            if (ends(w)) { flush(); sentence++ } else if (pauses(w)) flush()
        }
        flush()
        return out
    }

    /** 이 토막을 띄워 둘 시간(ms). */
    fun hold(c: Chunk, cpm: Int): Long {
        val per = 60_000.0 / cpm
        // 아주 짧은 토막도 눈이 알아볼 틈은 있어야 합니다.
        var ms = maxOf(2.2, letters(c.text).toDouble()) * per
        val last = c.text.split(' ').last()
        if (ends(last)) ms += per * 4.5 else if (pauses(last)) ms += per * 2.2
        if (c.text.any { it.isDigit() }) ms *= 1.25
        return ms.toLong().coerceIn(110, 4000)
    }

    /**
     * 눈이 머무는 글자의 자리. 낱말의 한가운데보다 조금 앞을 볼 때 가장 빨리 알아봅니다.
     * @return 토막 안에서 몇 번째 글자인지.
     */
    fun pivot(text: String): Int {
        val idx = text.indices.filter { text[it].isLetterOrDigit() }
        if (idx.isEmpty()) return 0
        return idx[((idx.size - 1) * 0.38 + 0.5).toInt().coerceIn(0, idx.size - 1)]
    }

    /**
     * 눈이 머무는 글자가 늘 같은 자리에 오도록 양옆을 채웁니다.
     * 한글은 영문보다 넓어서(5 대 3) 그만큼 쳐서 맞춥니다. 채우는 글자는 줄 끝에서 잘리지 않는 빈칸입니다.
     */
    fun centered(text: String): String {
        val p = pivot(text)
        fun units(s: String) = s.sumOf { c -> if (com.glim.kit.Lens.wide(c)) 5 else 3 as Int }
        val left = units(text.substring(0, p)); val right = units(text.substring(p + 1))
        val pad = " ".repeat(kotlin.math.abs(right - left) / 3)
        return if (right > left) pad + text else text + pad
    }

    data class State(val all: List<Chunk> = emptyList(), val at: Int = 0, val cpm: Int = CPM_DEFAULT, val playing: Boolean = false) {
        val done: Boolean get() = at >= all.size
        val now: Chunk? get() = all.getOrNull(at)
    }

    fun load(text: String, cpm: Int = CPM_DEFAULT): State = State(chunks(text), 0, cpm, false)

    fun step(st: State): State = if (st.at + 1 >= st.all.size) st.copy(at = st.all.size, playing = false) else st.copy(at = st.at + 1)

    /** 문장 단위로 옮깁니다. 뒤로 갈 때, 문장 중간이면 먼저 그 문장의 처음으로 갑니다. */
    fun jump(st: State, by: Int): State {
        if (st.all.isEmpty()) return st
        val i = st.at.coerceIn(0, st.all.size - 1)
        val cur = st.all[i].sentence
        val first = st.all.indexOfFirst { it.sentence == cur }
        // 다 읽고 나서 뒤로 가면 마지막 문장을 다시 봅니다.
        if (st.done && by < 0) return st.copy(at = first)
        val want = if (by < 0 && i > first) cur else cur + by
        val to = st.all.indexOfFirst { it.sentence == want.coerceIn(0, st.all.last().sentence) }
        return st.copy(at = if (to < 0) i else to)
    }

    fun faster(st: State, by: Int): State {
        val i = SPEEDS.indexOfFirst { it >= st.cpm }.let { if (it < 0) SPEEDS.size - 1 else it }
        return st.copy(cpm = SPEEDS[(i + by).coerceIn(0, SPEEDS.size - 1)])
    }

    fun percent(st: State): Int = if (st.all.isEmpty()) 0 else (st.at.coerceAtMost(st.all.size) * 100 / st.all.size)

    /** 남은 시간(초). */
    fun left(st: State): Long = st.all.drop(st.at).sumOf { hold(it, st.cpm) } / 1000

    val SAMPLE = "빠르게 읽기는 글을 한 자리에서 한 토막씩 보여 줍니다. 눈을 옮기지 않아도 되니 훨씬 빨리 읽습니다. " +
        "탭하면 멈추고, 쓸면 한 문장씩 앞뒤로 갑니다. 두 번 톡 하면 빠르기를 바꾸거나 읽을 글을 넣을 수 있습니다. " +
        "책이나 종이를 찍어서 읽을 수도 있고, 휴대폰에서 글을 붙여 넣을 수도 있습니다."
}
