package com.glim.count

import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Pose
import com.glim.kit.Voice

/**
 * 횟수 — 운동을 세어 줍니다. 손은 운동에만 쓰세요.
 *
 * 스쿼트·팔굽혀펴기·줄넘기는 머리가 위아래로 밀리는 힘으로, 윗몸일으키기는 고개
 * 각도로 셉니다. 하나 할 때마다 소리 내어 세어 주므로 렌즈를 볼 필요가 없습니다.
 *
 *   탭      0 으로
 *   쓸기    종목 바꾸기
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var st = Reps.State()
    private var pitch = 0.0
    private var sensor = true

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start(
            onRaw = { a, t -> if (!st.kind.byPitch) feed(Pose.lift(a, head.gravity), t) },
            onLook = { look, t -> pitch = look.pitch; if (st.kind.byPitch) feed(pitch, t) },
        )
        draw()
    }

    private fun feed(v: Double, t: Long) {
        val (s, hit) = Reps.feed(st, v, t)
        st = s
        if (hit) {
            if (Reps.speaks(st.kind, st.count)) voice.say(Reps.word(st.count))
            redraw()
        }
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    override fun tap() { st = Reps.reset(st); draw() }

    private fun kind(step: Int) {
        val all = Reps.Kind.values()
        st = Reps.reset(st, all[(st.kind.ordinal + step + all.size) % all.size])
        voice.say(st.kind.say)
        draw()
    }
    override fun next() = kind(1)
    override fun prev() = kind(-1)
    override fun hold() = tools("횟수", head)

    override fun draw() {
        if (!sensor) { paint("▲ 횟수", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val pace = Reps.pace(st)
        paint(
            "◆ 횟수 · ${st.kind.say}",
            if (pace > 0) "분당 ${pace}번" else if (st.count == 0) "시작하세요" else "",
            "",
            "탭: 0 으로 · 쓸기: 종목 · 소리로 세어 줍니다",
            big = st.count.toString(),
        )
    }
}
