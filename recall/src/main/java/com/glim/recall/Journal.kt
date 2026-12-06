package com.glim.recall

import java.util.Calendar
import java.util.TimeZone

/**
 * 안경이 본 것의 기록 — 글로만.
 *
 * 한 장을 보면 모델이 한 줄로 적습니다: 어디인지 | 눈에 띄는 물건과 그 자리 | 읽히는 글자.
 * 사진은 그 자리에서 버립니다. 남는 것은 "부엌 식탁 | 식탁 위에 열쇠와 검은 지갑" 같은 글뿐이고,
 * 그것도 며칠 뒤에는 지웁니다.
 *
 * 적지 않는 것을 정해 두었습니다. 사람은 수만 적고 생김새나 이름은 적지 않습니다.
 * 카드 번호나 비밀번호처럼 보이는 긴 숫자는 모델에게 적지 말라고 하고, 그래도 적혀 오면 여기서 가립니다.
 *
 * 물으면 기록에서 답합니다. 답에는 근거가 된 줄이 따라붙어서, 맞는지 눈으로 볼 수 있습니다.
 */
object Journal {

    const val MAX = 3000
    /** 같은 것을 이어서 보고 있으면 줄을 늘리지 않고 하나로 잇습니다. 그 사이의 한도(ms). */
    const val JOIN_MS = 10 * 60_000L

    /** @param from 처음 본 때. @param to 마지막으로 본 때. */
    data class Entry(val from: Long, val to: Long, val text: String, val lat: Double? = null, val lon: Double? = null)

    val SYSTEM = "너는 안경 카메라가 방금 찍은 사진을, 나중에 그 사람이 찾아볼 수 있게 한 줄로 적는다. " +
        "꼴: 어디인지 | 눈에 띄는 물건과 그 자리 | 읽히는 글자. 예: 부엌 식탁 | 식탁 위에 열쇠와 검은 지갑, 의자에 회색 가방 | 달력 '12월'. " +
        "물건은 잃어버리기 쉬운 작은 것(열쇠, 지갑, 안경, 리모컨, 충전기, 약, 우산)부터 적고, 무엇의 위·옆·안에 있는지 적는다. " +
        "가게나 건물이면 간판의 이름을 그대로 적는다. " +
        "사람은 '사람 둘' 처럼 수만 적고 생김새, 옷차림, 이름은 적지 않는다. " +
        "카드 번호, 비밀번호, 주민등록번호, 계좌 번호처럼 보이는 숫자와 화면 속 메시지의 내용은 적지 않는다. " +
        "칠십 자를 넘기지 않는다. 흐리거나 어두워서 알 수 없으면 '없음' 이라고만 답한다."

    const val ASK = "지금 보이는 것을 적어 줘."

    /** 긴 숫자를 가립니다. 전화번호나 카드 번호가 기록에 남지 않게. 시각이나 값 같은 짧은 숫자는 둡니다. */
    fun scrub(s: String): String = Regex("\\d(?:[\\d\\- ]{5,}\\d)").replace(s) { m ->
        if (m.value.count { it.isDigit() } >= 7) "(숫자 가림)" else m.value
    }

    /** 모델의 답을 기록 한 줄로. 적을 것이 없으면 null. */
    fun line(reply: String): String? {
        // 줄을 감싼 따옴표와 끝에 남은 칸막이를 뗍니다. 글 속의 작은따옴표('12월')는 건드리지 않습니다.
        val t = reply.trim().lines().firstOrNull { it.isNotBlank() }?.trim()?.trim('"', '`', '*', '-', ' ')?.trimEnd('|', ' ') ?: return null
        if (t.length < 4 || t.replace(" ", "").startsWith("없음")) return null
        return scrub(t.replace(Regex("\\s+"), " ")).take(120)
    }

    private fun grams(s: String): Set<String> {
        val t = s.filter { it.isLetterOrDigit() }
        return if (t.length < 2) setOf(t) else (0 until t.length - 1).map { t.substring(it, it + 2) }.toSet()
    }

    /** 두 줄이 거의 같은 장면인지. */
    fun alike(a: String, b: String): Boolean {
        val x = grams(a); val y = grams(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x.count { it in y }.toDouble() / minOf(x.size, y.size) >= 0.7
    }

    /** 새로 본 것을 넣습니다. 방금 것과 거의 같으면 줄을 늘리지 않고 '마지막으로 본 때' 만 옮깁니다. */
    fun add(all: List<Entry>, text: String, now: Long, lat: Double? = null, lon: Double? = null): List<Entry> {
        val last = all.lastOrNull()
        if (last != null && now - last.to <= JOIN_MS && alike(last.text, text)) {
            // 더 자세한 쪽을 남깁니다.
            return all.dropLast(1) + last.copy(to = now, text = if (text.length > last.text.length) text else last.text)
        }
        return (all + Entry(now, now, text, lat, lon)).takeLast(MAX)
    }

    fun expire(all: List<Entry>, now: Long, keepDays: Int): List<Entry> = all.filter { now - it.to <= keepDays * 86_400_000L }

    /** 그때부터 본 것을 지웁니다. 보면 안 될 것을 봤을 때. */
    fun forget(all: List<Entry>, since: Long): List<Entry> = all.filter { it.to < since }

    fun write(all: List<Entry>): String = all.joinToString("\n") {
        listOf(it.from, it.to, it.lat?.let { v -> "%.5f".format(v) } ?: "", it.lon?.let { v -> "%.5f".format(v) } ?: "", it.text.replace('\t', ' ').replace('\n', ' ')).joinToString("\t")
    }

    fun read(s: String?): List<Entry> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 5 || p[4].isBlank()) return@mapNotNull null
        Entry(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null, p[4], p[2].toDoubleOrNull(), p[3].toDoubleOrNull())
    }

    // ---- 묻기 ----

    private val STOP = setOf("어디", "어딨", "뒀지", "뒀더라", "뒀어", "뒀나", "있어", "있지", "있었지", "있나", "뭐였지", "뭐지", "뭐야", "뭐였더라",
        "아까", "그", "그거", "내", "나", "좀", "본", "봤어", "봤지", "봤더라", "언제", "찾아줘", "찾아", "알려줘", "기억", "나니", "나", "혹시", "오늘", "어제", "두었지", "놨지", "놨더라")
    /** 한 글자지만 찾을 만한 물건. */
    private val ONE = setOf("약", "책", "차", "컵", "펜", "키", "빗", "칼", "솔")
    private val TAILS = listOf("에서", "으로", "이랑", "한테", "까지", "부터", "은", "는", "이", "가", "을", "를", "에", "의", "도", "로", "와", "과", "랑")

    /** 물음에서 찾을 낱말만. "내 열쇠 어디 뒀지?" → [열쇠] */
    fun words(q: String): List<String> = q.split(Regex("\\s+")).map { it.trim { c -> !c.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        .map { w -> TAILS.firstOrNull { w.length > it.length + 1 && w.endsWith(it) }?.let { w.dropLast(it.length) } ?: w }
        .filter { it !in STOP && (it.length >= 2 || it in ONE) }
        .distinct()

    /**
     * 물음에 쓸 기록을 고릅니다. 낱말이 들어 있는 줄과 가장 최근의 줄들. 시간 차례로 돌려줍니다.
     * 기록이 적으면 전부 줍니다 — "가게" 를 물었는데 기록에는 "빵집" 이라고 적혀 있을 수 있어서, 고르는 것은 모델이 더 잘합니다.
     */
    fun pick(all: List<Entry>, q: String, n: Int = 30, recent: Int = 12): List<Entry> {
        if (all.size <= 60) return all
        val w = words(q)
        val hits = all.filter { e -> w.any { e.text.contains(it) } }.takeLast(n)
        return (hits + all.takeLast(recent)).distinct().sortedBy { it.to }
    }

    private fun cal(ms: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone).also { it.timeInMillis = ms }

    fun clock(ms: Long, zone: TimeZone): String {
        val c = cal(ms, zone); val h = c.get(Calendar.HOUR_OF_DAY)
        return (if (h < 12) "오전 " else "오후 ") + (if (h % 12 == 0) 12 else h % 12) + ":%02d".format(c.get(Calendar.MINUTE))
    }

    private fun dayGap(ms: Long, now: Long, zone: TimeZone): Int {
        val a = cal(ms, zone); val b = cal(now, zone)
        for (c in listOf(a, b)) { c.set(Calendar.HOUR_OF_DAY, 12); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0) }
        return Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
    }

    private fun day(ms: Long, now: Long, zone: TimeZone): String = when (dayGap(ms, now, zone)) {
        0 -> "오늘"; 1 -> "어제"; 2 -> "그저께"
        else -> cal(ms, zone).let { "${it.get(Calendar.MONTH) + 1}월 ${it.get(Calendar.DAY_OF_MONTH)}일" }
    }

    /** 큰 글자로 띄울 "얼마 전". 시간 셈은 모델에게 맡기지 않고 여기서 합니다. */
    fun ago(ms: Long, now: Long, zone: TimeZone): String {
        val gap = now - ms
        return when {
            gap < 90_000 -> "방금"
            gap < 3_600_000 -> "${gap / 60_000}분 전"
            dayGap(ms, now, zone) == 0 -> "${gap / 3_600_000}시간 전"
            else -> day(ms, now, zone)
        }
    }

    fun whenSay(ms: Long, now: Long, zone: TimeZone): String = day(ms, now, zone) + " " + clock(ms, zone)

    const val ANSWER_SYSTEM = "너는 안경이 적어 둔 기록만 보고 답한다. 기록에 없는 것은 지어내지 않고 '기록에 없습니다' 라고 답한다. " +
        "같은 물건이 여러 번 나오면 가장 나중 기록을 따른다. 답은 한두 문장으로 짧게, 언제인지는 말하지 않는다(시각은 따로 보여 준다). " +
        "맨 끝에 근거로 삼은 기록의 번호 하나를 [3] 처럼 붙인다."

    /** 모델에게 줄 글: 번호를 붙인 기록과 물음. */
    fun question(q: String, picked: List<Entry>, now: Long, zone: TimeZone): String = buildString {
        append("지금: ").append(whenSay(now, now, zone)).append('\n').append("기록:\n")
        picked.forEachIndexed { i, e -> append('[').append(i + 1).append("] ").append(whenSay(e.to, now, zone)).append(" — ").append(e.text).append('\n') }
        append("물음: ").append(q.trim())
    }

    /** @param cite 근거가 된 줄. 기록에 없다고 했거나 번호가 없으면 null. */
    data class Answer(val text: String, val cite: Entry?, val missing: Boolean)

    fun answer(reply: String, picked: List<Entry>): Answer {
        val m = Regex("\\[(\\d{1,3})]").findAll(reply).lastOrNull()
        val text = reply.replace(Regex("\\s*\\[\\d{1,3}]"), "").replace(Regex("\\s+"), " ").trim()
        val missing = text.replace(" ", "").contains("기록에없")
        val cite = if (missing) null else m?.groupValues?.get(1)?.toIntOrNull()?.let { picked.getOrNull(it - 1) }
        return Answer(text.ifEmpty { "답을 받지 못했습니다" }, cite, missing || text.isEmpty())
    }

    /** "리모컨 찾아줘" → "리모컨". 찾을 것을 말하지 않았으면 빈 글. */
    // ---- 오늘 하루 ----

    const val DAY_SYSTEM = "너는 안경이 오늘 적어 둔 기록만 보고 하루를 돌아본다. 기록에 없는 것은 지어내지 않는다. " +
        "꼭 세 줄로 쓴다. 첫 줄은 오늘 어디서 무엇을 했는지, 둘째 줄은 눈에 띈 것, 셋째 줄은 잊지 말아야 할 것(없으면 '없음'). " +
        "줄마다 서른 자 안팎. 머리 번호, 꾸밈 기호, 다른 말을 쓰지 않는다."

    /** 오늘 자정부터 지금까지 적힌 것. */
    fun today(all: List<Entry>, now: Long, zone: TimeZone): List<Entry> {
        val c = cal(now, zone)
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis
        return all.filter { it.to >= from && it.from <= now }
    }

    /** 하루치를 모델에 보낼 글로. 너무 많으면 고르게 솎아 [max] 줄만 보냅니다. */
    fun dayAsk(entries: List<Entry>, zone: TimeZone, max: Int = 60): String {
        val picked = if (entries.size <= max) entries else (0 until max).map { entries[it * entries.size / max] }
        return "오늘의 기록(시각 순):\n" + picked.joinToString("\n") { clock(it.from, zone) + " " + it.text } + "\n\n오늘 하루를 세 줄로."
    }

    /** 답에서 세 줄만. 번호와 기호는 벗깁니다. */
    fun dayLines(reply: String?): List<String> = reply.orEmpty().lines()
        .map { it.trim().replace(Regex("^(?:[-*•]\\s*|\\d{1,2}[.)]\\s*|(?:첫|둘|셋)째\\s*줄?\\s*[:：]\\s*)"), "").trim().trim('*', '"') }
        .filter { it.isNotEmpty() }.take(3).map { if (it.length <= 44) it else it.take(43) + "…" }

    fun target(q: String): String = words(q).joinToString(" ").take(20)

    /** 지금 찾아 달라는 말인지. */
    fun wantsFind(q: String): Boolean = q.replace(" ", "").let { it.contains("찾아줘") || it.contains("찾아봐") || it.contains("찾아주") }

    /** 휴대폰에서 보는 쪽에 쓸, 날마다 묶은 줄들. 새 것이 위로. */
    fun days(all: List<Entry>, now: Long, zone: TimeZone, q: String = ""): List<Pair<String, List<Entry>>> {
        val w = q.trim()
        val out = LinkedHashMap<String, ArrayList<Entry>>()
        for (e in all.reversed()) if (w.isEmpty() || e.text.contains(w)) out.getOrPut(day(e.to, now, zone)) { ArrayList() }.add(e)
        return out.map { it.key to it.value }
    }
}
