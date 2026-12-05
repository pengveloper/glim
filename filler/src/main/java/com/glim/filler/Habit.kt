package com.glim.filler

/**
 * 말버릇 — 내가 어떤 낱말을 입에 달고 사는지.
 *
 * 발표나 면접을 연습할 때, "약간", "뭔가", "이제" 를 몇 번 말했는지는 스스로 모릅니다.
 * 녹음해서 다시 들어야 아는데, 그때는 이미 늦습니다. 여기서는 말하는 동안 렌즈 구석에
 * 숫자가 올라갑니다. 그것만으로도 버릇이 줄어듭니다.
 *
 * 한 가지 한계가 있습니다. 받아 적기는 "어", "음" 같은 소리를 대개 지워 버립니다.
 * 그래서 그것은 셀 수 없고, 글로 남는 낱말 버릇을 셉니다. 대신 말 빠르기와, 같은 말을
 * 되풀이해 더듬는 것("그 그 그러니까")은 잡습니다.
 */
object Habit {

    /** 뜻 없이 끼어드는 낱말. 문장에서 빼도 뜻이 그대로인 것들입니다. */
    val WORDS = listOf(
        "약간", "뭔가", "이제", "인제", "그냥", "진짜", "되게", "막", "좀", "사실", "솔직히",
        "그니까", "그러니까", "근데", "뭐랄까", "어쨌든", "아무튼", "일단", "뭐", "그", "저", "어", "음", "아",
    )

    /** 한 글자짜리는 다른 뜻으로도 흔히 쓰여서, 혼자 떨어져 있을 때만 셉니다. */
    private val SHORT = setOf("막", "좀", "뭐", "그", "저", "어", "음", "아")

    data class State(
        val counts: Map<String, Int> = emptyMap(),
        val words: Int = 0,
        val syllables: Int = 0,
        /** 말하고 있던 시간(ms). 쉬는 시간은 빼고. */
        val spoke: Long = 0,
        val stutters: Int = 0,
        val turns: Int = 0,
        /** 가장 길었던 한 마디의 낱말 수. */
        val longest: Int = 0,
    ) {
        val fillers: Int get() = counts.values.sum()
    }

    /** 낱말로 가릅니다. 문장 부호는 뗍니다. */
    fun split(said: String): List<String> =
        said.split(Regex("\\s+")).map { it.trim { c -> !c.isLetterOrDigit() } }.filter { it.isNotEmpty() }

    /** 이 낱말이 버릇말이면 그 대표 꼴, 아니면 null. "약간은", "뭔가를" 처럼 토씨가 붙은 것도 봅니다. */
    fun filler(word: String): String? {
        if (word in SHORT) return word
        for (w in WORDS) {
            if (w in SHORT) continue
            if (word == w) return w
            // 토씨 하나쯤 붙은 것까지. 길게 붙었으면 다른 낱말입니다("사실상", "이제부터" 는 뜻이 있습니다).
            if (word.startsWith(w) && word.length - w.length == 1 && word.last() in "은는이가도요만") return w
        }
        return null
    }

    fun syllables(s: String): Int = s.count { it in '가'..'힣' }

    /**
     * 끝난 한 마디를 셉니다.
     * @param ms 그 마디를 말하는 데 걸린 시간. 모르면 0 — 그러면 빠르기에는 넣지 않습니다.
     */
    fun heard(st: State, said: String, ms: Long): State {
        val ws = split(said)
        if (ws.isEmpty()) return st
        val counts = st.counts.toMutableMap()
        var stutter = 0
        for ((i, w) in ws.withIndex()) {
            filler(w)?.let { counts[it] = (counts[it] ?: 0) + 1 }
            // 같은 낱말이 바로 이어지면 더듬은 것입니다. 세 번이어도 한 번으로 셉니다.
            if (i > 0 && w == ws[i - 1] && (i < 2 || ws[i - 2] != w)) stutter++
        }
        val timed = ms in 300..120_000
        return st.copy(
            counts = counts, words = st.words + ws.size,
            syllables = st.syllables + if (timed) syllables(said) else 0,
            spoke = st.spoke + if (timed) ms else 0,
            stutters = st.stutters + stutter, turns = st.turns + 1, longest = maxOf(st.longest, ws.size),
        )
    }

    /** 분당 음절. 발표는 300~350 이 듣기 편하다고 합니다. */
    fun pace(st: State): Int = if (st.spoke < 3000) 0 else Math.round(st.syllables * 60_000.0 / st.spoke).toInt()

    fun paceSay(spm: Int): String = when {
        spm == 0 -> ""
        spm < 240 -> "느림"
        spm <= 370 -> "알맞음"
        spm <= 430 -> "조금 빠름"
        else -> "빠름"
    }

    /** 낱말 백 개에 버릇말이 몇 개인지. */
    fun per100(st: State): Double = if (st.words == 0) 0.0 else st.fillers * 100.0 / st.words

    /** 많이 쓴 차례. */
    fun top(st: State, n: Int = 5): List<Pair<String, Int>> =
        st.counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(n).map { it.key to it.value }

    /** 끝나고 한마디. 가장 고칠 만한 것 하나. */
    fun verdict(st: State): String {
        val t = top(st, 1).firstOrNull()
        val spm = pace(st)
        return when {
            st.words < 30 -> "조금 더 말해 보세요"
            t != null && per100(st) >= 6.0 -> "'${t.first}' 를 ${t.second}번 썼습니다. 그 자리에 숨을 한 번 쉬어 보세요"
            spm > 430 -> "말이 빠릅니다. 문장 끝에서 한 박자 쉬어 보세요"
            st.stutters >= 5 -> "같은 말을 되풀이한 것이 ${st.stutters}번 있습니다"
            spm in 1..239 -> "조금 느립니다. 늘어지지 않게"
            else -> "군말이 적고 빠르기도 좋습니다"
        }
    }
}
