package com.glim.tilt

import android.content.Context
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Nod

/**
 * 고개 2048 — 고개를 까딱인 쪽으로 밉니다.
 *
 * 손이 없어도 됩니다. 지하철 손잡이를 잡고, 장을 본 봉지를 들고도 합니다.
 * 고개를 한쪽으로 까딱였다 돌아오면 그쪽으로 한 번 밀립니다.
 *
 *   고개    위·아래·왼쪽·오른쪽으로 밀기
 *   쓸기    왼쪽·오른쪽 (패드로도 됩니다)
 *   탭      끝났을 때 새 판
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private val keep by lazy { getSharedPreferences("tilt", Context.MODE_PRIVATE) }
    private val flick = Nod.Flick()
    private var board = fresh()
    private var top = 0
    private var last = ""
    private var sensor = true

    private fun fresh() = Game.fresh(Math.random(), Math.random(), Math.random(), Math.random())

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this)
        top = keep.getInt("top", 0)
        // 하던 판을 이어 합니다.
        keep.getString("cells", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == Game.N * Game.N }
            ?.let { board = Game.Board(it, keep.getInt("score", 0)) }
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start { look, t -> if (!busy) flick.feed(t, look.yaw, look.pitch)?.let { push(it) } }
        draw()
    }

    override fun onPause() {
        head.stop()
        keep.edit().putString("cells", board.cells.joinToString(",")).putInt("score", board.score).putInt("top", top).apply()
        super.onPause()
    }

    private fun push(way: Nod.Way) {
        val moved = Game.move(board, way) ?: run { last = Game.arrow(way) + " 막힘"; draw(); return }
        board = Game.spawn(moved, Math.random(), Math.random())
        top = maxOf(top, board.score)
        last = Game.arrow(way)
        draw()
    }

    override fun tap() { if (Game.over(board)) { board = fresh(); last = ""; draw() } }
    override fun next() = push(Nod.Way.RIGHT)
    override fun prev() = push(Nod.Way.LEFT)
    override fun hold() = tools("고개 2048", head, listOf("새 판" to { board = fresh(); last = ""; draw() }))

    override fun draw() {
        val over = Game.over(board)
        paint(
            "◆ 2048 · ${board.score}점" + (if (top > 0) " · 최고 $top" else ""),
            when { over -> "더 밀 곳이 없습니다"; board.won -> "2048!"; else -> "" },
            Game.rows(board).joinToString("\n\n"),
            when {
                over -> "탭: 새 판"
                !sensor -> "센서가 없어 쓸기로만 밉니다(왼쪽·오른쪽)"
                else -> "고개를 까딱 $last"
            },
            hot = over,
        )
    }
}
