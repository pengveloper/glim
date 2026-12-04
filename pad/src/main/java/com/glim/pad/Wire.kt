package com.glim.pad

/**
 * 휴대폰이 보내는 조작을 읽습니다.
 *
 * 한 줄에 하나씩, 빈칸으로 나눈 짧은 글입니다. JSON 을 쓰지 않는 이유는 받는 쪽이 안경이고
 * 손가락을 움직일 때마다 묶음이 날아오기 때문입니다. 짧을수록 좋고, 로그에서 읽기도 쉽습니다.
 *
 *   t 240 310              그 자리를 누릅니다
 *   s 240 500 240 160 180  거기서 거기로 180밀리초 동안 쓸어 올립니다
 *   k back                 뒤로 · 홈 · 최근 · 알림
 *   d up                   위 · 아래 · 왼쪽 · 오른쪽 · 확인
 *   x %EC%95%88%EB%85%95   글자를 넣습니다 (퍼센트로 감싼 UTF-8)
 *   c                      글 칸을 비웁니다
 *   e                      확인 · 보내기
 *
 * 좌표는 안경 화면 기준이고, 화면 밖 값은 안으로 당깁니다. 안드로이드에 기대지 않습니다.
 */
object Wire {

    sealed interface Act {
        data class Tap(val x: Int, val y: Int) : Act
        data class Swipe(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val ms: Long) : Act
        /** back, home, recents, notifications */
        data class Global(val name: String) : Act
        /** up, down, left, right, ok */
        data class Pad(val dir: String) : Act
        data class Text(val text: String) : Act
        data object Clear : Act
        data object Enter : Act
    }

    val GLOBALS = setOf("back", "home", "recents", "notifications")
    val DIRS = setOf("up", "down", "left", "right", "ok")

    /** 한 번에 받는 글자 수. 렌즈에 들어갈 만큼이면 충분하고, 더 길면 잘라 둡니다. */
    const val TEXT_MAX = 2000

    /** 쓸기 시간의 범위. 너무 짧으면 안드로이드가 무시하고, 너무 길면 손이 묶입니다. */
    const val MS_MIN = 20L
    const val MS_MAX = 3000L

    /**
     * 묶음 하나를 읽습니다. 못 읽는 줄은 조용히 버리고 나머지를 돌려줍니다.
     * 한 줄이 틀렸다고 묶음 전체를 버리면 손가락이 끊깁니다.
     */
    fun parse(body: String, w: Int, h: Int, max: Int = 200): List<Act> {
        val out = ArrayList<Act>()
        for (raw in body.lineSequence()) {
            if (out.size >= max) break
            val line = raw.trim()
            if (line.isEmpty()) continue
            val p = line.split(' ').filter { it.isNotEmpty() }
            val act = when (p[0]) {
                "t" -> if (p.size >= 3) num(p[1])?.let { x -> num(p[2])?.let { y -> Act.Tap(clamp(x, w), clamp(y, h)) } } else null
                "s" -> if (p.size >= 5) {
                    val a = num(p[1]); val b = num(p[2]); val c = num(p[3]); val d = num(p[4])
                    val ms = if (p.size >= 6) num(p[5])?.toLong() else null
                    if (a != null && b != null && c != null && d != null)
                        Act.Swipe(clamp(a, w), clamp(b, h), clamp(c, w), clamp(d, h), (ms ?: 160L).coerceIn(MS_MIN, MS_MAX))
                    else null
                } else null
                "k" -> if (p.size >= 2 && p[1] in GLOBALS) Act.Global(p[1]) else null
                "d" -> if (p.size >= 2 && p[1] in DIRS) Act.Pad(p[1]) else null
                "x" -> if (p.size >= 2) unescape(p[1]).take(TEXT_MAX).let { if (it.isEmpty()) null else Act.Text(it) } else null
                "c" -> Act.Clear
                "e" -> Act.Enter
                else -> null
            }
            if (act != null) out.add(act)
        }
        return out
    }

    private fun num(s: String): Int? = s.toIntOrNull()

    private fun clamp(v: Int, max: Int) = v.coerceIn(0, (max - 1).coerceAtLeast(0))

    /** 퍼센트로 감싼 UTF-8 을 풉니다. 잘못된 자리는 글자 그대로 둡니다. */
    fun unescape(s: String): String {
        if ('%' !in s && '+' !in s) return s
        val bytes = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) { bytes.add(hex.toByte()); i += 3 }
                    else { bytes.add(c.code.toByte()); i++ }
                }
                c == '+' -> { bytes.add(' '.code.toByte()); i++ }
                else -> {
                    for (b in c.toString().toByteArray(Charsets.UTF_8)) bytes.add(b)
                    i++
                }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /** 렌즈 아랫줄에 보여 줄 짧은 설명. 무엇이 들어왔는지 사람이 바로 알아보게. */
    fun describe(a: Act): String = when (a) {
        is Act.Tap -> "누름 ${a.x},${a.y}"
        is Act.Swipe -> "쓸기 ${a.x1},${a.y1} → ${a.x2},${a.y2}"
        is Act.Global -> when (a.name) {
            "back" -> "뒤로"; "home" -> "홈"; "recents" -> "최근"; else -> "알림"
        }
        is Act.Pad -> when (a.dir) {
            "up" -> "위"; "down" -> "아래"; "left" -> "왼쪽"; "right" -> "오른쪽"; else -> "확인"
        }
        is Act.Text -> "글자 ${a.text.length}자"
        Act.Clear -> "비움"
        Act.Enter -> "확인"
    }
}
