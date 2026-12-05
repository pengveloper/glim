package com.glim.bus

/**
 * 둘레 정류소와 버스 도착 시각.
 *
 * 해외 안경 커뮤니티에도 대중교통 안내가 있지만, 구글 지도를 쓰기 때문에 한국에서는
 * 거의 쓸모가 없습니다. 한국 버스는 실시간 도착 정보가 **공개 API** 로 열려 있는데
 * 아무도 안경에 붙이지 않았습니다. 정류소에 서서 휴대폰을 꺼내 앱을 열고 정류소를
 * 찾는 그 삼십 초가, 안경이 없애려던 바로 그 삼십 초입니다.
 *
 * 어려운 자리는 통신이 아니라 **도착 메시지를 사람 말로 읽는 것**입니다. 서울시 API 는
 * `"3분26초후[2번째 전]"`, `"곧 도착"`, `"출발대기"`, `"운행종료"` 처럼 사람이 읽으라고
 * 만든 글을 그대로 줍니다. 폭 서른여섯 칸 렌즈에 그걸 그대로 올리면 한 줄이 넘고,
 * 정렬도 못 합니다. 그래서 풀어서 숫자로 바꿉니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Bus {

    /** 한 줄에 들어가는 칸. 한글은 두 칸입니다. */
    const val COLS = 36

    /** 한 화면에 올리는 노선 수. */
    const val LINES = 5

    /** 둘레 정류소를 이만큼 안에서 찾습니다(m). 더 넓히면 고르는 데 시간이 더 듭니다. */
    const val NEAR = 500

    // ---- 모델 ----

    data class Stop(
        /** 서울은 정류소 고유 ID, 전국은 nodeId. */
        val id: String,
        /** 정류소에 붙어 있는 다섯 자리 번호. 사람이 눈으로 맞춰 보는 번호라 꼭 보여 줍니다. */
        val ars: String,
        val name: String,
        val meters: Int = -1,
        /** 어느 방향인지. "역삼역 방면" 처럼. 모르면 빈 글. */
        val toward: String = "",
    )

    /** 한 노선의 다음 차 둘. */
    data class Line(
        val name: String,
        val kind: String = "",
        val first: Coming? = null,
        val second: Coming? = null,
    )

    /**
     * 다음 차 한 대.
     *
     * @param seconds 남은 초. 모르면 -1
     * @param stops   몇 정류장 앞인지. 모르면 -1
     * @param state   오지 않는 경우의 까닭. 빈 글이면 오는 중
     * @param low     저상버스
     * @param crowd   혼잡도. 0 모름, 1 여유, 2 보통, 3 혼잡
     */
    data class Coming(
        val seconds: Int = -1,
        val stops: Int = -1,
        val state: String = "",
        val low: Boolean = false,
        val crowd: Int = 0,
    ) {
        val soon: Boolean get() = state.isEmpty() && seconds in 0..59
    }

    // ---- 도착 메시지 풀기 ----

    private val MIN_SEC = Regex("(\\d+)\\s*분\\s*(\\d+)\\s*초")
    private val MIN_ONLY = Regex("(\\d+)\\s*분")
    private val SEC_ONLY = Regex("(\\d+)\\s*초")
    private val STOPS = Regex("\\[\\s*(\\d+)\\s*번째\\s*전\\s*\\]")

    /**
     * 서울시 API 가 주는 사람용 글을 풉니다.
     *
     *   "3분26초후[2번째 전]"  →  seconds 206, stops 2
     *   "곧 도착"              →  seconds 0
     *   "출발대기"             →  state "출발 대기"
     *   "운행종료"             →  state "운행 끝"
     *
     * 못 알아들으면 글을 그대로 [state] 에 담습니다. 틀린 숫자를 지어내느니 원문을
     * 보여 주는 편이 낫습니다 — 버스는 놓치면 십 분을 더 기다립니다.
     */
    fun readMsg(raw: String?): Coming {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return Coming(state = "정보 없음")

        if (s.contains("곧") && s.contains("도착")) return Coming(seconds = 0, stops = stopsIn(s))
        if (s.contains("출발대기") || s.contains("출발 대기")) return Coming(state = "출발 대기")
        if (s.contains("운행종료") || s.contains("운행 종료")) return Coming(state = "운행 끝")
        if (s.contains("회차대기")) return Coming(state = "회차 대기")

        MIN_SEC.find(s)?.let {
            val m = it.groupValues[1].toIntOrNull() ?: 0
            val sec = it.groupValues[2].toIntOrNull() ?: 0
            return Coming(seconds = m * 60 + sec, stops = stopsIn(s))
        }
        MIN_ONLY.find(s)?.let {
            val m = it.groupValues[1].toIntOrNull() ?: 0
            return Coming(seconds = m * 60, stops = stopsIn(s))
        }
        SEC_ONLY.find(s)?.let {
            return Coming(seconds = it.groupValues[1].toIntOrNull() ?: 0, stops = stopsIn(s))
        }
        return Coming(state = s)
    }

    private fun stopsIn(s: String): Int =
        STOPS.find(s)?.groupValues?.get(1)?.toIntOrNull() ?: -1

    /** 전국 API 는 숫자로 줍니다. 그쪽은 풀 것이 없습니다. */
    fun fromSeconds(seconds: Int, stops: Int = -1, low: Boolean = false): Coming =
        if (seconds < 0) Coming(state = "정보 없음") else Coming(seconds, stops, "", low)

    // ---- 사람이 읽을 꼴 ----

    /**
     * 남은 시간을 짧게. 렌즈에서는 초 단위가 쓸모없습니다 — 읽는 사이에 지나갑니다.
     * 1분 안쪽만 "곧" 으로 하고 나머지는 분만 보여 줍니다.
     */
    fun say(c: Coming?): String {
        if (c == null) return "―"
        if (c.state.isNotEmpty()) return c.state
        if (c.seconds < 0) return "―"
        if (c.seconds < 60) return "곧"
        return "${c.seconds / 60}분"
    }

    /** 몇 정류장 앞인지. 모르면 빈 글. */
    fun stopsSay(c: Coming?): String =
        if (c == null || c.stops < 0) "" else "${c.stops}정류장"

    fun crowdSay(n: Int): String = when (n) {
        1 -> "여유"
        2 -> "보통"
        3 -> "혼잡"
        else -> ""
    }

    fun metersSay(m: Int): String = when {
        m < 0 -> ""
        m < 1000 -> "${(m + 5) / 10 * 10}m"
        else -> String.format("%.1fkm", m / 1000.0)
    }

    // ---- 줄 세우기 ----

    /**
     * 빨리 오는 것부터. 안 오는 것(운행 끝·출발 대기)은 맨 뒤로 밀고, 그중에서는
     * 노선 이름 순으로 둡니다. 정류소에 서 있는 사람에게 중요한 것은 **다음에 뭐가
     * 오는가** 하나뿐입니다.
     */
    fun sort(lines: List<Line>): List<Line> =
        lines.sortedWith(
            compareBy<Line> { l ->
                val c = l.first
                if (c == null || c.state.isNotEmpty() || c.seconds < 0) Int.MAX_VALUE else c.seconds
            }.thenBy { natural(it.name) }
        )

    /**
     * 노선 이름을 사람이 생각하는 차례로. "100" 이 "1100" 보다 앞이고, "N15" 와 "7016"
     * 이 섞여도 어지럽지 않게 숫자 쪽을 자릿수로 맞춥니다.
     */
    internal fun natural(name: String): String = buildString {
        var i = 0
        while (i < name.length) {
            val c = name[i]
            if (c.isDigit()) {
                var j = i
                while (j < name.length && name[j].isDigit()) j++
                val num = name.substring(i, j)
                append(num.padStart(6, '0'))
                i = j
            } else { append(c); i++ }
        }
    }

    /** 가까운 정류소부터. 거리를 모르는 것은 뒤로. */
    fun near(stops: List<Stop>, max: Int = 8): List<Stop> =
        stops.asSequence()
            .filter { it.name.isNotBlank() }
            .distinctBy { it.id }
            .sortedBy { if (it.meters < 0) Int.MAX_VALUE else it.meters }
            .take(max)
            .toList()

    // ---- 렌즈 ----

    fun cols(c: Char): Int {
        val k = c.code
        return when {
            k in 0x1100..0x115F -> 2
            k in 0x2E80..0xA4CF -> 2
            k in 0xAC00..0xD7A3 -> 2
            k in 0xF900..0xFAFF -> 2
            k in 0xFE30..0xFE6F -> 2
            k in 0xFF00..0xFF60 -> 2
            k in 0xFFE0..0xFFE6 -> 2
            else -> 1
        }
    }

    fun width(s: String): Int = s.sumOf { cols(it) }

    fun clip(s: String, max: Int): String {
        if (width(s) <= max) return s
        val b = StringBuilder()
        var w = 0
        for (c in s) {
            val cw = cols(c)
            if (w + cw > max - 1) break
            b.append(c); w += cw
        }
        return b.toString() + "…"
    }

    /**
     * 한 노선을 한 줄로. 왼쪽에 노선 이름, 오른쪽에 남은 시간 둘.
     * 가운데를 빈칸으로 메워 시간이 오른쪽에 **세로로 줄 맞춰** 보이게 합니다 —
     * 그래야 흘깃 봐도 가장 빠른 것이 눈에 들어옵니다.
     */
    fun row(l: Line, max: Int = COLS): String {
        val right = buildString {
            append(say(l.first))
            val two = say(l.second)
            if (two != "―" && l.second != null) append("·").append(two)
        }
        val left = clip(l.name, max - width(right) - 1)
        val gap = (max - width(left) - width(right)).coerceAtLeast(1)
        return left + " ".repeat(gap) + right
    }

    /** 정류소 한 곳의 노선들을 렌즈 쪽으로. */
    fun page(lines: List<Line>, at: Int, rows: Int = LINES, max: Int = COLS): List<String> {
        if (lines.isEmpty()) return listOf("이 정류소에 오는 버스가 없습니다.")
        val from = (at / rows) * rows
        return lines.drop(from).take(rows).mapIndexed { i, l ->
            (if (from + i == at) "▸" else " ") + row(l, max - 1)
        }
    }

    /** 정류소 목록을 렌즈 쪽으로. */
    fun stopPage(stops: List<Stop>, at: Int, rows: Int = LINES, max: Int = COLS): List<String> {
        if (stops.isEmpty()) return listOf("둘레에 정류소가 없습니다.")
        val from = (at / rows) * rows
        return stops.drop(from).take(rows).mapIndexed { i, s ->
            val mark = if (from + i == at) "▸ " else "  "
            val dist = metersSay(s.meters)
            val name = clip(s.name, max - 2 - width(dist) - 1)
            val gap = (max - 2 - width(name) - width(dist)).coerceAtLeast(1)
            mark + name + " ".repeat(gap) + dist
        }
    }

    /** 아랫줄. 고른 노선의 자세한 것. */
    fun foot(l: Line?): String {
        if (l == null) return ""
        val c = l.first ?: return l.kind
        val bits = ArrayList<String>(4)
        if (l.kind.isNotBlank()) bits.add(l.kind)
        stopsSay(c).let { if (it.isNotEmpty()) bits.add(it) }
        if (c.low) bits.add("저상")
        crowdSay(c.crowd).let { if (it.isNotEmpty()) bits.add(it) }
        return bits.joinToString(" · ")
    }
}
