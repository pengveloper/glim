package com.glim.filler

import android.Manifest
import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Ears
import com.glim.kit.Lens
import com.glim.kit.LensActivity

/**
 * 말버릇 — 말하는 동안 렌즈 구석에서 숫자가 올라갑니다.
 *
 * 발표나 면접 연습용입니다. "약간", "뭔가", "이제" 를 몇 번 말했는지, 얼마나 빠른지,
 * 같은 말을 되풀이했는지 봅니다. 받아 적은 글은 세고 나면 버립니다.
 *
 *   탭      멈춤 · 다시 (멈추면 총평이 뜹니다)
 *   길게    도구 (처음부터)
 */
class MainActivity : LensActivity() {

    private lateinit var ears: Ears
    private var st = Habit.State()
    private var on = false
    private var why = ""
    private var began = 0L
    private var lastHit = ""

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this)
        draw(); listen()
    }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { why = "마이크 권한이 없으면 들을 수 없습니다"; draw(); return@need }
            why = ""; on = true; began = 0
            ears.keep("ko-KR", object : Ears.To {
                override fun hearing(said: String) { if (began == 0L && said.isNotBlank()) began = SystemClock.elapsedRealtime() }
                override fun heard(said: String) {
                    val now = SystemClock.elapsedRealtime()
                    if (said.isNotBlank()) {
                        val before = st.counts
                        st = Habit.heard(st, said, if (began == 0L) 0 else now - began)
                        // 방금 늘어난 것을 한 번 짚어 줍니다. 그 자리에서 알아야 고칩니다.
                        lastHit = st.counts.filter { (k, v) -> v > (before[k] ?: 0) }.keys.joinToString(" ")
                        draw()
                    }
                    began = 0
                }
                override fun failed(reason: String) { on = false; why = reason; draw() }
            })
            draw()
        }
    }

    override fun onPause() { super.onPause(); if (on) { ears.stop(); on = false; redraw() } }
    override fun onDestroy() { ears.stop(); super.onDestroy() }

    override fun tap() { if (on) { ears.stop(); on = false; draw() } else listen() }
    override fun hold() = tools("말버릇", extra = listOf("처음부터" to { st = Habit.State(); lastHit = ""; draw() }))

    override fun draw() {
        if (why.isNotEmpty()) { paint("▲ 말버릇", why, "", "탭: 다시", hot = true); return }
        val spm = Habit.pace(st)
        val rows = Habit.top(st, 4).map { Lens.row(it.first, "${it.second}번", 24) }
        val body = if (st.words == 0) "말을 시작하세요.\n'어', '음' 은 받아 적기가 지워서 셀 수 없고,\n글로 남는 버릇말을 셉니다."
            else (rows + listOfNotNull(
                if (st.stutters > 0) Lens.row("되풀이", "${st.stutters}번", 24) else null,
                if (spm > 0) Lens.row("빠르기", "분당 ${spm}음절 ${Habit.paceSay(spm)}", 24) else null,
            )).joinToString("\n")
        paint(
            "◆ 말버릇 · " + (if (on) "듣는 중" else "멈춤") + " · 낱말 ${st.words}",
            if (on) (if (lastHit.isEmpty()) "" else "방금: $lastHit") else Habit.verdict(st),
            body,
            if (on) "탭: 멈추고 총평" else "탭: 이어서 · 길게: 처음부터",
            big = if (st.words == 0) "" else st.fillers.toString(),
        )
    }
}
