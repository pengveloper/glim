package com.glim.room

/**
 * QR 만들기 — 바이트 모드, 오류 정정 M, 버전 1~20.
 *
 * 짝짓기 주소를 렌즈에 띄워 휴대폰 카메라로 찍게 하려고 넣었습니다. 안경은 바깥과 끊긴
 * 자리에서도 써야 하므로 받아 오는 라이브러리를 쓰지 않습니다.
 * tools/qr.js 와 같은 알고리즘이고, 같은 기준 모눈으로 맞춰 확인합니다.
 *
 * 안드로이드에 기대지 않아 기기 없이 시험합니다.
 */
object Qr {

    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11d
        }
        for (j in 255 until 512) EXP[j] = EXP[j - 255]
    }

    private fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    private fun genPoly(n: Int): IntArray {
        var g = intArrayOf(1)
        for (i in 0 until n) {
            val ng = IntArray(g.size + 1)
            for (j in g.indices) {
                ng[j] = ng[j] xor g[j]
                ng[j + 1] = ng[j + 1] xor mul(g[j], EXP[i])
            }
            g = ng
        }
        return g
    }

    private fun ecBytes(data: IntArray, n: Int): IntArray {
        val g = genPoly(n)
        val buf = IntArray(data.size + n)
        data.copyInto(buf)
        for (i in data.indices) {
            val f = buf[i]
            if (f == 0) continue
            for (j in g.indices) buf[i + j] = buf[i + j] xor mul(g[j], f)
        }
        return buf.copyOfRange(data.size, buf.size)
    }

    /** 버전별: [전체 코드워드, EC/블록, 1군 블록수, 1군 데이터, 2군 블록수, 2군 데이터] — 오류 정정 M. */
    private val M = mapOf(
        1 to intArrayOf(26, 10, 1, 16, 0, 0), 2 to intArrayOf(44, 16, 1, 28, 0, 0),
        3 to intArrayOf(70, 26, 1, 44, 0, 0), 4 to intArrayOf(100, 18, 2, 32, 0, 0),
        5 to intArrayOf(134, 24, 2, 43, 0, 0), 6 to intArrayOf(172, 16, 4, 27, 0, 0),
        7 to intArrayOf(196, 18, 4, 31, 0, 0), 8 to intArrayOf(242, 22, 2, 38, 2, 39),
        9 to intArrayOf(292, 22, 3, 36, 2, 37), 10 to intArrayOf(346, 26, 4, 43, 1, 44),
        11 to intArrayOf(404, 30, 1, 50, 4, 51), 12 to intArrayOf(466, 22, 6, 36, 2, 37),
        13 to intArrayOf(532, 22, 8, 37, 1, 38), 14 to intArrayOf(581, 24, 4, 40, 5, 41),
        15 to intArrayOf(655, 24, 5, 41, 5, 42), 16 to intArrayOf(733, 28, 7, 45, 3, 46),
        17 to intArrayOf(815, 28, 10, 46, 1, 47), 18 to intArrayOf(901, 26, 9, 43, 4, 44),
        19 to intArrayOf(991, 26, 3, 44, 11, 45), 20 to intArrayOf(1085, 26, 3, 41, 13, 42),
    )

    private val ALIGN = mapOf(
        1 to intArrayOf(), 2 to intArrayOf(6, 18), 3 to intArrayOf(6, 22), 4 to intArrayOf(6, 26),
        5 to intArrayOf(6, 30), 6 to intArrayOf(6, 34), 7 to intArrayOf(6, 22, 38), 8 to intArrayOf(6, 24, 42),
        9 to intArrayOf(6, 26, 46), 10 to intArrayOf(6, 28, 50), 11 to intArrayOf(6, 30, 54), 12 to intArrayOf(6, 32, 58),
        13 to intArrayOf(6, 34, 62), 14 to intArrayOf(6, 26, 46, 66), 15 to intArrayOf(6, 26, 48, 70),
        16 to intArrayOf(6, 26, 50, 74), 17 to intArrayOf(6, 30, 54, 78), 18 to intArrayOf(6, 30, 56, 82),
        19 to intArrayOf(6, 30, 58, 86), 20 to intArrayOf(6, 34, 62, 90),
    )

    private fun dataCount(v: Int): Int {
        val t = M.getValue(v)
        return t[0] - t[1] * (t[2] + t[4])
    }

    private fun lenBits(v: Int) = if (v < 10) 8 else 16

    fun version(text: String): Int {
        val n = text.toByteArray(Charsets.UTF_8).size
        for (v in 1..20) if (dataCount(v) >= 2 + lenBits(v) / 8 + n) return v
        return 0
    }

    private class Bits {
        val bytes = ArrayList<Int>()
        var n = 0
        fun put(value: Int, len: Int) {
            for (i in len - 1 downTo 0) {
                val bit = (value ushr i) and 1
                if (n % 8 == 0) bytes.add(0)
                if (bit == 1) bytes[bytes.size - 1] = bytes[bytes.size - 1] or (0x80 ushr (n % 8))
                n++
            }
        }
    }

    private fun codewords(text: String, v: Int): IntArray {
        val body = text.toByteArray(Charsets.UTF_8)
        val b = Bits()
        b.put(4, 4)
        b.put(body.size, lenBits(v))
        for (byte in body) b.put(byte.toInt() and 0xFF, 8)

        val cap = dataCount(v) * 8
        b.put(0, minOf(4, cap - b.n))
        while (b.n % 8 != 0) b.put(0, 1)
        val pad = intArrayOf(0xec, 0x11)
        var k = 0
        while (b.bytes.size < dataCount(v)) b.bytes.add(pad[k++ % 2])
        return b.bytes.toIntArray()
    }

    private fun interleave(data: IntArray, v: Int): IntArray {
        val t = M.getValue(v)
        val ec = t[1]; val g1 = t[2]; val d1 = t[3]; val g2 = t[4]; val d2 = t[5]
        val blocks = ArrayList<IntArray>()
        var p = 0
        repeat(g1) { blocks.add(data.copyOfRange(p, p + d1)); p += d1 }
        repeat(g2) { blocks.add(data.copyOfRange(p, p + d2)); p += d2 }
        val ecs = blocks.map { ecBytes(it, ec) }

        val out = ArrayList<Int>()
        val maxD = maxOf(d1, d2)
        for (j in 0 until maxD) for (b in blocks) if (j < b.size) out.add(b[j])
        for (j in 0 until ec) for (e in ecs) out.add(e[j])
        return out.toIntArray()
    }

    private fun finder(m: Array<Array<Boolean?>>, r: Int, c: Int) {
        for (dr in -1..7) for (dc in -1..7) {
            val rr = r + dr; val cc = c + dc
            if (rr < 0 || cc < 0 || rr >= m.size || cc >= m.size) continue
            m[rr][cc] = (dr in 0..6 && (dc == 0 || dc == 6)) ||
                (dc in 0..6 && (dr == 0 || dr == 6)) ||
                (dr in 2..4 && dc in 2..4)
        }
    }

    private fun alignAt(m: Array<Array<Boolean?>>, r: Int, c: Int) {
        for (dr in -2..2) for (dc in -2..2) m[r + dr][c + dc] = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
    }

    private fun skeleton(v: Int): Array<Array<Boolean?>> {
        val size = v * 4 + 17
        val m = Array(size) { arrayOfNulls<Boolean>(size) }
        finder(m, 0, 0); finder(m, 0, size - 7); finder(m, size - 7, 0)

        for (i in 8 until size - 8) {
            m[6][i] = i % 2 == 0
            m[i][6] = i % 2 == 0
        }

        val a = ALIGN.getValue(v)
        for (r in a) for (c in a) {
            if ((r <= 8 && c <= 8) || (r <= 8 && c >= size - 9) || (r >= size - 9 && c <= 8)) continue
            alignAt(m, r, c)
        }

        m[size - 8][8] = true

        for (i in 0..8) {
            if (m[8][i] == null) m[8][i] = false
            if (m[i][8] == null) m[i][8] = false
        }
        for (i in 0 until 8) {
            if (m[8][size - 1 - i] == null) m[8][size - 1 - i] = false
            if (m[size - 1 - i][8] == null) m[size - 1 - i][8] = false
        }
        if (v >= 7) for (i in 0 until 6) for (k in 0 until 3) {
            m[i][size - 11 + k] = false
            m[size - 11 + k][i] = false
        }
        return m
    }

    private fun place(m: Array<Array<Boolean?>>, free: Array<Array<Boolean?>>, bytes: IntArray) {
        val size = m.size
        var dir = -1
        var row = size - 1
        var bit = 0
        val total = bytes.size * 8
        var col = size - 1
        while (col > 0) {
            if (col == 6) col--
            while (true) {
                for (k in 0 until 2) {
                    val c = col - k
                    if (free[row][c] == null) {
                        m[row][c] = bit < total && ((bytes[bit shr 3] ushr (7 - (bit and 7))) and 1) == 1
                        bit++
                    }
                }
                row += dir
                if (row < 0 || row >= size) { row -= dir; dir = -dir; break }
            }
            col -= 2
        }
    }

    private val MASKS: Array<(Int, Int) -> Boolean> = arrayOf(
        { r, c -> (r + c) % 2 == 0 },
        { r, _ -> r % 2 == 0 },
        { _, c -> c % 3 == 0 },
        { r, c -> (r + c) % 3 == 0 },
        { r, c -> (r / 2 + c / 3) % 2 == 0 },
        { r, c -> (r * c) % 2 + (r * c) % 3 == 0 },
        { r, c -> ((r * c) % 2 + (r * c) % 3) % 2 == 0 },
        { r, c -> ((r + c) % 2 + (r * c) % 3) % 2 == 0 },
    )

    private fun formatBits(mask: Int): Int {
        val data = mask // 오류 정정 M 은 00
        var rem = data shl 10
        for (i in 14 downTo 10) if ((rem ushr i) and 1 == 1) rem = rem xor (0x537 shl (i - 10))
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun versionBits(v: Int): Int {
        var rem = v shl 12
        for (i in 17 downTo 12) if ((rem ushr i) and 1 == 1) rem = rem xor (0x1f25 shl (i - 12))
        return (v shl 12) or rem
    }

    private fun putFormat(m: Array<Array<Boolean?>>, mask: Int) {
        val size = m.size
        val bits = formatBits(mask)
        fun f(k: Int) = ((bits ushr (14 - k)) and 1) == 1

        for (j in 0..5) m[8][j] = f(j)
        m[8][7] = f(6); m[8][8] = f(7); m[7][8] = f(8)
        for (j in 9..14) m[14 - j][8] = f(j)

        for (j in 0..6) m[size - 1 - j][8] = f(j)
        for (j in 7..14) m[8][size - 15 + j] = f(j)

        m[size - 8][8] = true
    }

    private fun putVersion(m: Array<Array<Boolean?>>, v: Int) {
        if (v < 7) return
        val size = m.size
        val bits = versionBits(v)
        for (i in 0 until 18) {
            val on = ((bits ushr i) and 1) == 1
            val r = i / 3; val c = i % 3
            m[r][size - 11 + c] = on
            m[size - 11 + c][r] = on
        }
    }

    private fun penalty(m: Array<BooleanArray>): Int {
        val size = m.size
        var score = 0

        for (r in 0 until size) {
            var run = 1
            for (c in 1 until size) {
                if (m[r][c] == m[r][c - 1]) run++ else { if (run >= 5) score += run - 2; run = 1 }
            }
            if (run >= 5) score += run - 2
        }
        for (c in 0 until size) {
            var run = 1
            for (r in 1 until size) {
                if (m[r][c] == m[r - 1][c]) run++ else { if (run >= 5) score += run - 2; run = 1 }
            }
            if (run >= 5) score += run - 2
        }

        for (r in 0 until size - 1) for (c in 0 until size - 1) {
            val a = m[r][c]
            if (a == m[r][c + 1] && a == m[r + 1][c] && a == m[r + 1][c + 1]) score += 3
        }

        val p1 = booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false)
        val p2 = booleanArrayOf(false, false, false, false, true, false, true, true, true, false, true)
        fun run(get: (Int) -> Boolean) {
            for (x in 0..size - 11) {
                var a = true; var b = true
                for (k in 0 until 11) {
                    if (get(x + k) != p1[k]) a = false
                    if (get(x + k) != p2[k]) b = false
                }
                if (a) score += 40
                if (b) score += 40
            }
        }
        for (r in 0 until size) run { x -> m[r][x] }
        for (c in 0 until size) run { y -> m[y][c] }

        var dark = 0
        for (r in 0 until size) for (c in 0 until size) if (m[r][c]) dark++
        val pct = dark * 100.0 / (size * size)
        score += (kotlin.math.abs(pct - 50) / 5).toInt() * 10
        return score
    }

    /**
     * @param force 덮개 번호 0~7 을 주면 그것만. 없으면 벌점이 가장 낮은 것을 고릅니다.
     * @return true 면 검은 칸. 가장자리 여백은 붙이지 않습니다.
     */
    fun make(text: String, force: Int? = null): Array<BooleanArray> {
        val v = version(text)
        require(v > 0) { "글이 너무 깁니다" }

        val bytes = interleave(codewords(text, v), v)
        val skel = skeleton(v)
        val size = skel.size

        var best: Array<BooleanArray>? = null
        var bestScore = Int.MAX_VALUE
        for (k in 0 until 8) {
            if (force != null && k != force) continue
            val m = Array(size) { r -> skel[r].copyOf() }
            place(m, skel, bytes)
            // 덮개는 자료 칸에만 씌웁니다. 기능 칸은 skeleton 에서 이미 정해졌습니다.
            for (r in 0 until size) for (c in 0 until size) {
                if (skel[r][c] == null && MASKS[k](r, c)) m[r][c] = m[r][c] != true
            }
            putFormat(m, k)
            putVersion(m, v)
            val flat = Array(size) { r -> BooleanArray(size) { c -> m[r][c] == true } }
            val s = penalty(flat)
            if (s < bestScore) { bestScore = s; best = flat }
        }
        return best!!
    }
}
