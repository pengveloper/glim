package com.glim.stretch

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Voice

/**
 * 목 풀기 — 여섯 동작, 일 분.
 *
 * 고개가 목표까지 가야 시간이 흐릅니다. 덜 가면 멈추고, 다 채우면 소리가 나고
 * 다음 동작을 말해 줍니다. 화면을 보지 않아도 따라 할 수 있습니다.
 *
 *   탭      지금 자세를 가운데로 다시 잡기
 *   쓸기    동작 건너뛰기
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private var st = Stretch.State()
    private var pose = Stretch.Pose(0.0, 0.0, 0.0)
    private var sensor = true
    private var lastDraw = 0L
    private var said = -1

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (e: Exception) { null }
        draw()
    }

    override fun onResume() {
        super.onResume()
        st = Stretch.State(at = st.at, rounds = st.rounds)
        sensor = head.start(fast = false) { look, t ->
            pose = Stretch.Pose(look.yaw, look.pitch, look.roll)
            st = Stretch.feed(st, pose, t)
            if (st.stepped) {
                try { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 180) } catch (e: Exception) {}
                if (st.at == 0) voice.say("한 바퀴 했습니다. ${st.move.say}")
            }
            if (!st.recenter && said != st.at) { said = st.at; if (!(st.stepped && st.at == 0)) voice.say(st.move.say) }
            if (t - lastDraw > 150 || st.stepped) { lastDraw = t; redraw() }
        }
        draw()
    }

    override fun onPause() { head.stop(); voice.hush(); super.onPause() }
    override fun onDestroy() { voice.shut(); tone?.release(); super.onDestroy() }

    override fun tap() { st = st.copy(base = pose, held = 0, recenter = false); draw() }
    override fun next() { st = st.copy(at = (st.at + 1) % Stretch.ROUND.size, held = 0, recenter = false); draw() }
    override fun prev() { st = st.copy(at = (st.at - 1 + Stretch.ROUND.size) % Stretch.ROUND.size, held = 0, recenter = false); draw() }
    override fun hold() = tools("목 풀기", head)

    override fun draw() {
        if (!sensor) { paint("▲ 목 풀기", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val base = st.base
        val r = if (base == null) 0.0 else Stretch.reach(st.move, base, pose)
        paint(
            "◆ 목 풀기 ${st.at + 1}/${Stretch.ROUND.size}" + (if (st.rounds > 0) " · ${st.rounds}바퀴" else ""),
            st.move.say,
            listOf(
                Stretch.cue(st, r),
                "",
                "가기  " + Lens.bar(r / Stretch.ENOUGH, 22),
                "머물기 " + Lens.bar(st.held.toDouble() / Stretch.HOLD_MS, 22),
            ),
            "탭: 가운데 다시 잡기 · 쓸기: 건너뛰기",
        )
    }
}
