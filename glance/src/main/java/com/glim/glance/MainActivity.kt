package com.glim.glance

import android.Manifest
import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Eye
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Pose
import com.glim.kit.Voice
import kotlin.math.abs

/**
 * 곁눈 — 걷는 동안 새로 눈에 띄는 것만 한 줄로.
 *
 *   탭      지금 한 번 보기
 *   쓸기    무엇을 볼지: 둘러보기 · 간판 읽기 · 조심할 것
 *   길게    소리로 읽기 켜고 끄기, 도구
 *
 * 걷고 있을 때만, 칠 초에 한 번쯤 봅니다. 가만히 서 있으면 쉬고, 말할 것이 없으면
 * 아무것도 띄우지 않습니다. 사진은 내 모델에만 가고 남기지 않습니다.
 * '조심할 것' 은 놓칠 수 있습니다. 이것만 믿고 걷지는 마세요.
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var eye: Eye
    private lateinit var mind: Mind
    private lateinit var voice: Voice
    private var st = Glance.State()
    private var mode = Glance.Mode.AROUND
    private var yaw = 0.0
    private var speak = false
    private var why = ""
    private var cam = false

    private fun now() = SystemClock.elapsedRealtime()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); eye = Eye(this); mind = Mind(this); voice = Voice(this)
        every(1000) { if (cam && Glance.due(st, yaw, now())) look(); if (!busy) draw() }
        draw()
    }

    override fun onResume() {
        super.onResume()
        head.start(fast = false, onRaw = { a, t ->
            // 걸음이 느껴지면 움직인 것으로 봅니다.
            if (abs(Pose.lift(a, head.gravity)) > 1.3) st = Glance.moved(st, t)
        }) { l, _ -> yaw = l.yaw }
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없으면 볼 수 없습니다"; draw() }
            else eye.start(ready = { cam = true; why = "" }, fail = { why = it; draw() })
        }
    }

    override fun onPause() { head.stop(); eye.stop(); cam = false; mind.cancel(); st = st.copy(busy = false); super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    private fun look() {
        if (st.busy || !cam) return
        val t = now()
        val said = Glance.recent(st, t)
        st = Glance.shot(st, yaw, t)
        eye.shot(ok = { jpeg ->
            mind.ask(Glance.system(mode, said), Glance.ASK, jpeg, tokens = 50, max = 80, to = object : Mind.To {
                override fun done(whole: String) {
                    val (s, line) = Glance.answered(st, whole, now())
                    st = s; why = ""
                    if (line != null && speak) voice.say(line)
                    redraw()
                }
                override fun failed(reason: String) { st = Glance.answered(st, null, now()).first; why = reason; redraw() }
            })
        }, fail = { st = Glance.answered(st, null, now()).first; why = it; redraw() })
    }

    override fun tap() { st = st.copy(shotAt = 0); look(); draw() }

    private fun turn(by: Int) {
        val all = Glance.Mode.values()
        mode = all[(mode.ordinal + by + all.size) % all.size]
        st = st.copy(shotAt = 0)
        draw()
    }
    override fun next() = turn(1)
    override fun prev() = turn(-1)
    override fun hold() = tools("곁눈", extra = listOf(
        "소리로 읽기: ${if (speak) "켜짐" else "꺼짐"}" to { speak = !speak; if (!speak) voice.hush(); draw() },
        "지운다" to { st = Glance.State(); draw() },
    ))

    override fun draw() {
        val t = now()
        if (why.isNotEmpty() && st.lines.isEmpty()) { paint("▲ 곁눈 · ${mode.say}", why, "", "탭: 다시", hot = true); return }
        val rows = st.lines.reversed().take(Lens.LINES / 2).flatMap { (at, text) -> listOf(Lens.clip(text), "  " + Glance.ago(t - at)) }
        val walking = t - st.movedAt < Glance.STILL_MS
        paint(
            "◆ 곁눈 · ${mode.say}" + (if (speak) " ♪" else ""),
            "",
            if (rows.isEmpty()) listOf("걸으면 가끔 한 장씩 봅니다.", "말할 것이 있을 때만 여기에 뜹니다.") else rows,
            (if (st.busy) "보는 중…" else if (walking) "걷는 중" else "서 있음 · 쉬는 중") + " · 쓸기: 무엇을 볼지" +
                (if (mode == Glance.Mode.CARE) " · 이것만 믿지 마세요" else ""),
        )
    }
}
