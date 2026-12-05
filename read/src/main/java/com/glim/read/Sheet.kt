package com.glim.read

/**
 * 읽어 낸 글을 렌즈 쪽으로 나눕니다.
 *
 * 기존 안경 돋보기 앱들은 카메라 그림을 **확대해서** 띄웁니다. 폭 480 에 초록 한 색인
 * 화면에서는 확대한 글자 사진이 원래보다 더 안 읽힙니다 — 해상도가 모자라고 색이 없어
 * 글자 획이 뭉개집니다.
 *
 * 그래서 여기서는 그림을 키우지 않고 **글자로 바꿔서** 렌즈 글꼴로 다시 그립니다.
 * 그러면 약병의 6 포인트 글씨도 렌즈에서는 또렷합니다. 그게 이 앱이 하는 일 전부입니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Sheet {

    /** 한 줄에 들어가는 칸. 한글은 두 칸이라 한국어로는 약 열여덟 자입니다. */
    const val COLS = 36

    /** 한 쪽에 올리는 줄. */
    const val LINES = 7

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

    /**
     * 읽어 낸 글을 다듬습니다. 모델이 가끔 마크다운 표나 머리말을 붙여 보내는데,
     * 그건 약병에 적혀 있던 글이 아니라 모델이 지어낸 꾸밈입니다. 걷어 냅니다.
     */
    fun tidy(raw: String): String {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<String>()
        for (l in lines) {
            var s = l.trim()
            if (s.isEmpty()) { if (out.isNotEmpty() && out.last().isNotEmpty()) out.add(""); continue }
            if (s.startsWith("```")) continue
            // 굵게·기울임 표만 떼고 글자는 그대로 둡니다.
            s = s.replace("**", "").replace("__", "")
            // 제목 표 `##` 는 종이에 없던 것입니다.
            s = s.trimStart('#').trim()
            // 표 울타리 `| 가 | 나 |` 는 칸을 빈칸으로 바꿔 한 줄로 폅니다.
            if (s.startsWith("|") && s.endsWith("|")) {
                if (s.all { it == '|' || it == '-' || it == ' ' || it == ':' }) continue
                s = s.trim('|').split('|').joinToString("  ") { it.trim() }
            }
            out.add(s)
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out.joinToString("\n")
    }

    /** 폭에 맞춰 줄을 접습니다. 낱말이 한 줄보다 길면 글자 단위로 끊습니다. */
    fun wrap(text: String, max: Int = COLS): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            if (para.isBlank()) { out.add(""); continue }
            var line = StringBuilder()
            var w = 0
            for (word in para.split(' ').filter { it.isNotEmpty() }) {
                val ww = width(word)
                if (ww > max) {
                    if (line.isNotEmpty()) { out.add(line.toString()); line = StringBuilder(); w = 0 }
                    var b = StringBuilder(); var bw = 0
                    for (c in word) {
                        val cw = cols(c)
                        if (bw + cw > max) { out.add(b.toString()); b = StringBuilder(); bw = 0 }
                        b.append(c); bw += cw
                    }
                    if (b.isNotEmpty()) { line = b; w = bw }
                    continue
                }
                val add = if (line.isEmpty()) ww else ww + 1
                if (w + add > max) { out.add(line.toString()); line = StringBuilder(word); w = ww }
                else { if (line.isNotEmpty()) line.append(' '); line.append(word); w += add }
            }
            if (line.isNotEmpty()) out.add(line.toString())
        }
        return out
    }

    data class Page(val lines: List<String>, val at: Int, val of: Int)

    /**
     * 쪽으로 나눕니다. 글을 받는 동안에도 계속 다시 나누므로, 이미 보던 쪽은 자리를
     * 지켜야 합니다 — 그래서 줄을 그냥 순서대로 끊습니다. 영리하게 끊으면 글이 더
     * 들어올 때 쪽 경계가 밀려 읽던 자리를 잃습니다.
     */
    fun pages(text: String, cols: Int = COLS, per: Int = LINES): List<Page> {
        // 아직 한 글자도 안 왔을 때. 빈 줄 하나가 아니라 아예 빈 쪽이어야 합니다.
        if (text.isBlank()) return listOf(Page(emptyList(), 1, 1))
        val all = wrap(text, cols)
        if (all.isEmpty()) return listOf(Page(emptyList(), 1, 1))
        val chunks = all.chunked(per)
        return chunks.mapIndexed { i, ls -> Page(ls, i + 1, chunks.size) }
    }

    /**
     * 소리로 읽어 줄 때 끊어 넣을 토막. TTS 는 한 번에 넣을 수 있는 길이가 정해져 있고,
     * 문장 가운데서 끊으면 억양이 어색합니다. 문장 끝에서 끊습니다.
     */
    fun speakable(text: String, max: Int = 300): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        // 문장 끝으로 볼 글자. 한국어는 마침표가 없는 줄도 많아 줄바꿈도 끝으로 봅니다.
        for (part in Regex("(?<=[.!?。！？\\n])").split(text)) {
            if (part.isBlank()) continue
            if (buf.length + part.length > max && buf.isNotEmpty()) {
                out.add(buf.toString().trim()); buf.setLength(0)
            }
            buf.append(part)
        }
        if (buf.isNotBlank()) out.add(buf.toString().trim())
        return out.filter { it.isNotBlank() }
    }

    /** 모델에 줄 지시. 꾸미지 말고 **있는 글자만** 옮겨 적으라고 못 박습니다. */
    fun orders(lang: String): String = if (lang == "en")
        "Transcribe the text in this photo exactly as printed. Output only the text itself, " +
            "keeping line and paragraph breaks. Do not summarise, translate, explain, or add " +
            "headings. If part is too blurry to read, write [읽을 수 없음] there instead of guessing."
    else
        "사진에 적힌 글자를 그대로 옮겨 적는다. 글자 말고는 아무것도 쓰지 않는다. " +
            "줄과 문단이 바뀌는 자리는 그대로 둔다. 요약하거나 번역하거나 설명하지 않고, " +
            "제목이나 목록 표를 새로 붙이지 않는다. 흐려서 못 읽는 자리는 지어내지 말고 " +
            "그 자리에 [읽을 수 없음] 이라고 적는다."

    /** 모델에 보낼 물음. 지시가 본문이라 짧게 둡니다. */
    fun question(lang: String): String =
        if (lang == "en") "Transcribe this." else "여기 적힌 글자를 그대로 옮겨 적어 줘."
}
