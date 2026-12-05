package com.glim.act

import com.glim.kit.Deed

/**
 * 보고 시키기의 곁가지: 말없이 고르는 길과 지난 일의 기록.
 * 할 일의 꼴과 그것을 다시 재는 일은 공통 뼈대의 [Deed] 가 합니다.
 */
object Wish {

    /** 말하기 곤란한 자리에서 고르는 길. 고르면 그 말을 한 것처럼 됩니다. */
    val QUICK = listOf(
        "일정에 넣어줘", "연락처에 넣어줘", "이 와이파이에 붙여줘", "여기 가는 길 알려줘", "이 글 복사해줘", "이 주소 열어줘", "이 번호로 전화",
    )

    const val MAX = 20

    /** @param line [Deed.write] 가 낸 한 줄. */
    data class Past(val at: Long, val line: String, val ok: Boolean, val msg: String)

    fun add(all: List<Past>, p: Past): List<Past> = (listOf(p) + all).take(MAX)

    fun write(all: List<Past>): String = all.joinToString("\n") {
        listOf(it.at, if (it.ok) 1 else 0, it.msg.replace('\t', ' ').replace('\n', ' '), it.line.replace('\t', ' ').replace('\n', ' ')).joinToString("\t")
    }

    fun read(s: String?): List<Past> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 4 || p[3].isBlank()) return@mapNotNull null
        Past(p[0].toLongOrNull() ?: return@mapNotNull null, p[3], p[1] == "1", p[2])
    }

    /** 목록의 한 줄: "✓ 일정 · 겨울 재즈의 밤". 읽을 수 없게 된 기록은 건너뜁니다. */
    fun row(p: Past): String? = when (val d = Deed.parse(p.line)) {
        is Deed.Parsed.Ok -> (if (p.ok) "✓ " else "✗ ") + Deed.line(d.deed)
        is Deed.Parsed.No -> null
    }

    fun ago(ms: Long): String = when {
        ms < 60_000 -> "방금"
        ms < 3_600_000 -> "${ms / 60_000}분 전"
        ms < 86_400_000 -> "${ms / 3_600_000}시간 전"
        else -> "${ms / 86_400_000}일 전"
    }

    /** 카드를 소리로 읽을 말. 눈이 바쁠 때 듣고 끄덕이면 됩니다. */
    fun speak(c: Deed.Card): String = listOf(c.head, c.big, c.title, c.warn).filter { it.isNotBlank() }.joinToString(". ") + ". 끄덕이면 합니다."
}
