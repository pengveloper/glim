package com.glim.tilt

import com.glim.kit.Checks
import com.glim.kit.Nod

object Check : Checks() {
    private fun board(vararg v: Int) = Game.Board(v.toList())

    fun run(): Int {
        start()
        part("Game · 2048 의 규칙")
        same("붙인다", Game.slide(listOf(0, 2, 0, 2)), listOf(4, 0, 0, 0) to 4)
        same("한 번 밀 때 한 번만 합친다", Game.slide(listOf(2, 2, 2, 2)), listOf(4, 4, 0, 0) to 8)
        same("합친 것은 또 합치지 않는다", Game.slide(listOf(4, 2, 2, 0)), listOf(4, 4, 0, 0) to 4)
        same("앞쪽부터 합친다", Game.slide(listOf(2, 2, 2, 0)), listOf(4, 2, 0, 0) to 4)
        same("다른 수는 그대로", Game.slide(listOf(2, 4, 8, 16)), listOf(2, 4, 8, 16) to 0)
        same("빈 줄", Game.slide(listOf(0, 0, 0, 0)), listOf(0, 0, 0, 0) to 0)

        val b = board(
            2, 0, 0, 2,
            0, 4, 4, 0,
            8, 0, 0, 0,
            0, 0, 0, 16)
        same("왼쪽", Game.move(b, Nod.Way.LEFT)!!.cells, listOf(4, 0, 0, 0, 8, 0, 0, 0, 8, 0, 0, 0, 16, 0, 0, 0))
        same("오른쪽", Game.move(b, Nod.Way.RIGHT)!!.cells, listOf(0, 0, 0, 4, 0, 0, 0, 8, 0, 0, 0, 8, 0, 0, 0, 16))
        same("위", Game.move(b, Nod.Way.UP)!!.cells, listOf(2, 4, 4, 2, 8, 0, 0, 16, 0, 0, 0, 0, 0, 0, 0, 0))
        same("아래", Game.move(b, Nod.Way.DOWN)!!.cells, listOf(0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 2, 8, 4, 4, 16))
        same("점수", Game.move(b, Nod.Way.LEFT)!!.score, 12)
        ok("안 움직이면 null", Game.move(board(2, 0, 0, 0, 4, 0, 0, 0, 2, 0, 0, 0, 4, 0, 0, 0), Nod.Way.LEFT) == null)

        val s = Game.spawn(board(2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0.0, 0.5)
        same("빈칸 가운데 첫 자리에 2", s.cells[1], 2)
        same("열에 하나는 4", Game.spawn(board(2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0.999, 0.95).cells[15], 4)
        same("찬 칸에는 놓지 않는다", s.cells[0], 2)
        val full = board(2, 4, 2, 4, 4, 2, 4, 2, 2, 4, 2, 4, 4, 2, 4, 2)
        ok("꽉 차면 그대로", Game.spawn(full, 0.5, 0.5) == full)
        ok("꽉 차고 합칠 것도 없으면 끝", Game.over(full))
        ok("합칠 것이 있으면 끝이 아니다", !Game.over(board(2, 2, 4, 8, 4, 8, 16, 32, 2, 4, 8, 16, 4, 8, 16, 32)))
        same("새 판에는 둘", Game.fresh(0.1, 0.1, 0.7, 0.1).cells.count { it != 0 }, 2)
        ok("2048 이면 이긴 것", board(2048, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0).won && !b.won)

        val rows = Game.rows(board(2, 0, 16, 1024, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2048))
        same("줄 꼴", rows[0], "    2     ·    16  1024")
        ok("네 줄이 같은 폭", rows.size == 4 && rows.all { it.length == 23 }, rows.map { it.length })
        same("화살표", Nod.Way.values().map { Game.arrow(it) }, listOf("↑", "↓", "←", "→"))

        // 아무렇게나 천 번 밀어도 규칙이 깨지지 않습니다: 합은 줄지 않고 칸은 2의 거듭제곱.
        var g = Game.fresh(0.3, 0.2, 0.8, 0.4); var seed = 12345L; var bad = 0
        fun rnd(): Double { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return seed / 2147483648.0 }
        repeat(1000) {
            val before = g.cells.sum()
            val m = Game.move(g, Nod.Way.values()[(rnd() * 4).toInt()])
            if (m != null) {
                if (m.cells.sum() != before) bad++
                g = Game.spawn(m, rnd(), rnd())
                if (g.cells.any { it != 0 && (it and (it - 1)) != 0 }) bad++
            } else if (Game.over(g)) g = Game.fresh(rnd(), rnd(), rnd(), rnd())
        }
        same("천 번을 밀어도 규칙대로", bad, 0)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
