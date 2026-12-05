package com.glim.tilt

import com.glim.kit.Nod

/**
 * 2048 의 규칙. 고개를 까딱인 쪽으로 타일이 밀립니다.
 *
 * 버스 손잡이를 잡고 서 있을 때, 손이 없어도 할 수 있는 놀이입니다.
 * 규칙은 원래 것 그대로입니다: 같은 수가 부딪치면 합쳐지고, 한 번 밀 때 한 타일은
 * 한 번만 합쳐지며, 무언가 움직였을 때만 새 타일이 나옵니다.
 */
object Game {

    const val N = 4

    /** @param cells 왼쪽 위부터 줄 차례로 16칸. 0 은 빈칸. */
    data class Board(val cells: List<Int>, val score: Int = 0) {
        fun at(r: Int, c: Int): Int = cells[r * N + c]
        val best: Int get() = cells.maxOrNull() ?: 0
        val won: Boolean get() = best >= 2048
    }

    /** 한 줄을 앞쪽(0번)으로 밉니다. @return 민 줄과 얻은 점수. */
    fun slide(line: List<Int>): Pair<List<Int>, Int> {
        val nums = line.filter { it != 0 }
        val out = ArrayList<Int>(N)
        var gain = 0
        var i = 0
        while (i < nums.size) {
            if (i + 1 < nums.size && nums[i] == nums[i + 1]) {
                out.add(nums[i] * 2); gain += nums[i] * 2; i += 2
            } else { out.add(nums[i]); i++ }
        }
        while (out.size < line.size) out.add(0)
        return out to gain
    }

    /** 미는 쪽에서부터 세운 칸 번호들. 줄 네 개. */
    private fun lanes(way: Nod.Way): List<List<Int>> = (0 until N).map { k ->
        (0 until N).map { j ->
            when (way) {
                Nod.Way.LEFT -> k * N + j
                Nod.Way.RIGHT -> k * N + (N - 1 - j)
                Nod.Way.UP -> j * N + k
                Nod.Way.DOWN -> (N - 1 - j) * N + k
            }
        }
    }

    /** @return 아무것도 움직이지 않았으면 null. */
    fun move(b: Board, way: Nod.Way): Board? {
        val cells = b.cells.toMutableList()
        var gain = 0
        for (lane in lanes(way)) {
            val (slid, g) = slide(lane.map { b.cells[it] })
            gain += g
            lane.forEachIndexed { i, idx -> cells[idx] = slid[i] }
        }
        return if (cells == b.cells) null else Board(cells, b.score + gain)
    }

    /** 빈칸 하나에 새 타일. 열에 아홉은 2, 하나는 4. @param pick 0..1 두 개: 어느 칸, 어느 수. */
    fun spawn(b: Board, pickCell: Double, pickValue: Double): Board {
        val empty = b.cells.indices.filter { b.cells[it] == 0 }
        if (empty.isEmpty()) return b
        val idx = empty[(pickCell * empty.size).toInt().coerceIn(0, empty.size - 1)]
        return b.copy(cells = b.cells.toMutableList().also { it[idx] = if (pickValue < 0.9) 2 else 4 })
    }

    fun fresh(a: Double, b: Double, c: Double, d: Double): Board =
        spawn(spawn(Board(List(N * N) { 0 }), a, b), c, d)

    /** 어느 쪽으로도 밀 수 없으면 끝입니다. */
    fun over(b: Board): Boolean = Nod.Way.values().all { move(b, it) == null }

    /** 렌즈에 올릴 네 줄. 칸마다 다섯 칸 폭, 빈칸은 가운뎃점. */
    fun rows(b: Board): List<String> = (0 until N).map { r ->
        (0 until N).joinToString(" ") { c ->
            val v = b.at(r, c)
            (if (v == 0) "·" else v.toString()).padStart(5)
        }
    }

    fun arrow(way: Nod.Way): String = when (way) {
        Nod.Way.UP -> "↑"; Nod.Way.DOWN -> "↓"; Nod.Way.LEFT -> "←"; Nod.Way.RIGHT -> "→"
    }
}
