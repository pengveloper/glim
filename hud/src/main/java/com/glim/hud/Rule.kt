package com.glim.hud

/**
 * 어떤 알림을 띄울지 고릅니다.
 *
 * 휴대폰 알림을 그대로 눈앞에 흘리면 삼십 분 만에 안경을 벗게 됩니다. 쇼핑 앱 광고가
 * 시야 한가운데 뜨는 걸 참을 사람은 없습니다. 기존 HUD 커넥터들이 거기서 멈춥니다 —
 * 켜거나 끄거나 둘 중 하나입니다.
 *
 * 여기서는 앱마다 규칙을 둡니다. 그리고 규칙을 **사람이 안경에서** 고칠 수 있어야
 * 하므로, 규칙 하나가 한 줄로 읽히게 두었습니다. 휴대폰 쪽에서 긴 설정 화면을 열어
 * 체크박스를 누르는 방식이 아닙니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Rule {

    /** 한 앱을 어떻게 다룰지. */
    enum class Show {
        /** 다 띄웁니다. */
        ALL,
        /** 고른 말이 들어 있을 때만. 말을 안 골랐으면 중요 알림만. */
        SOME,
        /** 안 띄웁니다. */
        NONE,
    }

    /**
     * 앱 하나의 규칙.
     *
     * @param app   꾸러미 이름. `*` 는 규칙이 없는 나머지 앱 전부를 뜻합니다
     * @param words 고른 말. 제목이나 본문에 하나라도 들어 있으면 띄웁니다
     * @param quiet 띄우되 소리는 내지 않습니다
     */
    data class One(
        val app: String,
        val show: Show = Show.ALL,
        val words: List<String> = emptyList(),
        val quiet: Boolean = false,
    )

    /**
     * 조용한 시각. [from] 부터 [to] 까지(분 단위, 0 = 자정). 자정을 넘겨도 됩니다 —
     * 23:00~07:00 은 from=1380, to=420 입니다.
     */
    data class Quiet(val from: Int, val to: Int) {
        fun covers(minuteOfDay: Int): Boolean =
            if (from <= to) minuteOfDay in from until to
            else minuteOfDay >= from || minuteOfDay < to
    }

    data class Book(
        val rules: List<One> = emptyList(),
        val quiet: Quiet? = null,
        /** 규칙이 없는 앱을 어떻게 할지. 처음에는 중요한 것만 띄웁니다. */
        val rest: Show = Show.SOME,
    ) {
        fun of(app: String): One? = rules.firstOrNull { it.app == app }
    }

    /** 판정. */
    enum class Verdict { SHOW, SILENT, HIDE }

    /**
     * 이 알림을 띄울지.
     *
     * @param minuteOfDay 지금이 하루 중 몇 분째인지. 조용한 시각을 보는 데 씁니다
     * @param walking     걷는 중인지. 걸을 때는 급한 것만 띄웁니다 — 시야를 가리면 위험합니다
     */
    fun judge(book: Book, n: Note.Item, minuteOfDay: Int = -1, walking: Boolean = false): Verdict {
        val r = book.of(n.app)
        val show = r?.show ?: book.rest

        val pass = when (show) {
            Show.NONE -> false
            Show.ALL -> true
            Show.SOME -> {
                val words = r?.words.orEmpty()
                if (words.isEmpty()) n.big else hits(n, words)
            }
        }
        if (!pass) return Verdict.HIDE

        // 걸을 때는 눈앞을 가리지 않습니다. 중요한 것과 말을 골라 둔 것만 지나갑니다.
        if (walking && !n.big && !(r != null && r.words.isNotEmpty() && hits(n, r.words))) {
            return Verdict.HIDE
        }

        val sleeping = book.quiet != null && minuteOfDay >= 0 && book.quiet.covers(minuteOfDay)
        if (sleeping && !n.big) return Verdict.SILENT
        if (r?.quiet == true) return Verdict.SILENT
        return Verdict.SHOW
    }

    internal fun hits(n: Note.Item, words: List<String>): Boolean {
        val hay = (n.title + " " + n.body).lowercase()
        return words.any { it.isNotBlank() && hay.contains(it.lowercase()) }
    }

    // ---- 글로 주고받기 ----

    /**
     * 규칙 한 벌을 글로. 안경 안에 그대로 저장하고, 휴대폰에서 QR 로 넣을 때도 씁니다.
     *
     *   rest some
     *   quiet 1380 420
     *   app com.kakao.talk all
     *   app com.coupang.mobile some 쿠폰,배송
     *   app com.example.game none
     */
    fun write(b: Book): String = buildString {
        append("rest ").append(b.rest.name.lowercase()).append('\n')
        b.quiet?.let { append("quiet ").append(it.from).append(' ').append(it.to).append('\n') }
        for (r in b.rules) {
            append("app ").append(r.app).append(' ').append(r.show.name.lowercase())
            if (r.words.isNotEmpty()) append(' ').append(r.words.joinToString(","))
            if (r.quiet) append(" quiet")
            append('\n')
        }
    }

    fun read(text: String): Book {
        var rest = Show.SOME
        var quiet: Quiet? = null
        val rules = ArrayList<One>()
        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val bits = line.split(' ').filter { it.isNotBlank() }
            when (bits.firstOrNull()) {
                "rest" -> rest = showOf(bits.getOrNull(1)) ?: rest
                "quiet" -> {
                    val a = bits.getOrNull(1)?.toIntOrNull()
                    val b = bits.getOrNull(2)?.toIntOrNull()
                    if (a != null && b != null && a in 0..1439 && b in 0..1439) quiet = Quiet(a, b)
                }
                "app" -> {
                    val app = bits.getOrNull(1) ?: continue
                    val show = showOf(bits.getOrNull(2)) ?: Show.ALL
                    val tail = bits.drop(3)
                    val isQuiet = tail.contains("quiet")
                    val words = tail.firstOrNull { it != "quiet" }
                        ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    rules.add(One(app, show, words, isQuiet))
                }
                else -> {}
            }
        }
        return Book(rules, quiet, rest)
    }

    private fun showOf(s: String?): Show? = when (s?.lowercase()) {
        "all" -> Show.ALL
        "some" -> Show.SOME
        "none" -> Show.NONE
        else -> null
    }

    /** 규칙을 하나 넣거나 갈아 끼웁니다. 같은 앱의 규칙은 하나만 둡니다. */
    fun set(b: Book, r: One): Book =
        b.copy(rules = b.rules.filter { it.app != r.app } + r)

    /** 사람이 읽을 한 줄. 안경에서 규칙을 훑을 때 씁니다. */
    fun say(r: One, label: String = ""): String {
        val who = label.ifBlank { r.app.substringAfterLast('.') }
        val what = when (r.show) {
            Show.ALL -> "다 띄움"
            Show.NONE -> "안 띄움"
            Show.SOME -> if (r.words.isEmpty()) "중요한 것만" else r.words.joinToString(",") + " 들어가면"
        }
        return who + " · " + what + if (r.quiet) " · 소리 없이" else ""
    }
}
