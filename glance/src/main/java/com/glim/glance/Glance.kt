package com.glim.glance

/**
 * 곁눈 — 걷는 동안 둘레에서 새로 눈에 띄는 것만 한 줄로.
 *
 * 낯선 동네를 걸을 때 우리는 대부분을 놓칩니다. 간판을 다 읽지 않고, 골목 안쪽을 보지
 * 않습니다. 이 앱은 걷는 동안 가끔 한 장씩 보고, 말할 만한 것이 있을 때만 한 줄을 띄웁니다.
 * 계속 떠드는 안내가 아니라, 옆에서 가끔 "저기 빵집 있네" 하는 동행에 가깝습니다.
 *
 * 그래서 조용히 있는 법이 중요합니다.
 *  - 가만히 서 있으면 보지 않습니다. 같은 것을 또 볼 뿐입니다.
 *  - 방금 한 말과 비슷한 말은 하지 않습니다.
 *  - 모델이 "없음" 이라고 하면 아무것도 띄우지 않습니다.
 */
object Glance {

    enum class Mode(val say: String, val want: String) {
        AROUND("둘러보기", "가게, 간판, 눈에 띄는 건물이나 물건, 볼거리"),
        SIGNS("간판 읽기", "가게 이름과 간판에 적힌 글자만. 무슨 가게인지 한마디 덧붙인다"),
        CARE("조심할 것", "계단, 턱, 공사, 물웅덩이, 다가오는 차나 자전거처럼 걷는 사람이 조심할 것만"),
    }

    /** 한 번 보고 나서 다음에 볼 때까지 적어도 이만큼(ms). */
    const val GAP_MS = 7000L
    /** 이만큼 가만히 있었으면 보지 않습니다(ms). */
    const val STILL_MS = 4000L
    /** 고개를 이만큼 돌렸으면 서 있어도 새로 봅니다(도). */
    const val TURN = 35.0
    const val KEEP = 6

    fun system(mode: Mode, said: List<String>): String =
        "너는 걷는 사람 옆에서 가끔 한마디 하는 동행이다. 사진은 그 사람의 안경이 방금 찍은 앞모습이다. " +
            "말할 것: ${mode.want}. 그중 가장 눈에 띄는 하나만, 스무 자 안팎의 한 줄로 말한다. 글자는 보이는 대로 읽고 지어내지 않는다. " +
            (if (said.isEmpty()) "" else "방금 이미 말한 것: ${said.joinToString(" / ")}. 같은 것은 다시 말하지 않는다. ") +
            "말할 만한 것이 없으면 '없음' 이라고만 답한다."

    const val ASK = "앞에 눈에 띄는 것 하나만."

    /** 모델의 답을 한 줄로 다듬습니다. 말할 것이 없으면 null. */
    fun line(reply: String): String? {
        val t = reply.trim().lines().firstOrNull { it.isNotBlank() }?.trim()?.trim('"', '\'', '.', '*', '-', ' ') ?: return null
        if (t.isEmpty() || t.replace(" ", "").startsWith("없음") || t.length < 2) return null
        return t.take(48)
    }

    /** 어디에 있는지와 말끝은 같은 것을 말해도 달라집니다. 견줄 때는 떼고 무엇인지만 봅니다. */
    private val FLUFF = listOf("오른쪽에", "왼쪽에", "오른쪽", "왼쪽", "앞쪽에", "앞에", "뒤에", "옆에", "건너편에", "길 건너", "저기", "바로",
        "보입니다", "보여요", "보이네요", "있습니다", "있어요", "있네요", "입니다", "이에요", "예요", "이네요", "네요")

    private fun core(s: String): String {
        var t = s
        for (f in FLUFF) t = t.replace(f, " ")
        return t.split(' ').filter { it.isNotBlank() }.joinToString("") { w -> if (w.length > 2 && w.last() in "이가은는을를") w.dropLast(1) else w }
    }

    private fun grams(s: String): Set<String> {
        val t = core(s).filter { it.isLetterOrDigit() }
        return if (t.length < 2) setOf(t) else (0 until t.length - 1).map { t.substring(it, it + 2) }.toSet()
    }

    /** 두 줄이 같은 것을 말하는지. 글자 두 개씩 겹치는 몫으로 봅니다. */
    fun alike(a: String, b: String): Boolean {
        val x = grams(a); val y = grams(b)
        if (x.isEmpty() || y.isEmpty()) return false
        val both = x.count { it in y }
        return both.toDouble() / minOf(x.size, y.size) >= 0.6
    }

    data class State(
        val lines: List<Pair<Long, String>> = emptyList(),
        val shotAt: Long = 0, val shotYaw: Double = 0.0,
        val movedAt: Long = 0,
        val busy: Boolean = false,
        val shots: Int = 0, val skipped: Int = 0,
    )

    /** 몸이 움직였을 때 부릅니다(걸음이 느껴질 때마다). */
    fun moved(st: State, now: Long): State = st.copy(movedAt = now)

    /** 지금 한 장 볼 때인지. */
    fun due(st: State, yaw: Double, now: Long): Boolean {
        if (st.busy || now - st.shotAt < GAP_MS) return false
        val walking = now - st.movedAt < STILL_MS
        val turned = kotlin.math.abs(com.glim.kit.Geo.delta(st.shotYaw, yaw)) >= TURN
        return st.shotAt == 0L || walking || turned
    }

    fun shot(st: State, yaw: Double, now: Long): State = st.copy(shotAt = now, shotYaw = yaw, busy = true, shots = st.shots + 1)

    /** 답이 왔을 때. @return 새 상태와, 띄울 줄(없으면 null). */
    fun answered(st: State, reply: String?, now: Long): Pair<State, String?> {
        val s = st.copy(busy = false)
        val l = reply?.let { line(it) } ?: return s.copy(skipped = s.skipped + 1) to null
        if (s.lines.takeLast(KEEP).any { alike(it.second, l) }) return s.copy(skipped = s.skipped + 1) to null
        return s.copy(lines = (s.lines + (now to l)).takeLast(KEEP)) to l
    }

    /** 방금 한 말들. 모델에게 "이건 이미 말했다" 고 알려 줄 때 씁니다. */
    fun recent(st: State, now: Long): List<String> = st.lines.filter { now - it.first < 120_000 }.takeLast(3).map { it.second }

    fun ago(ms: Long): String = when {
        ms < 20_000 -> "방금"
        ms < 60_000 -> "${ms / 1000}초 전"
        else -> "${ms / 60_000}분 전"
    }
}
