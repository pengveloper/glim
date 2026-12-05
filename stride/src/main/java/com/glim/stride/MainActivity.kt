package com.glim.stride

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Pose
import com.glim.kit.Voice

/**
 * 달리기 폼 — 케이던스, 위아래 튐, 좌우 고름.
 *
 * 달리는 동안 렌즈에는 숫자 하나(분당 걸음)만 크게 뜹니다. 고칠 것이 있으면 한 줄로,
 * 그리고 삼십 초에 한 번 소리로 말해 줍니다. 박자를 켜면 목표 걸음에 맞춰 똑딱입니다.
 *
 *   탭      박자 켜고 끄기
 *   쓸기    목표 걸음 고치기 (5씩)
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("stride", Context.MODE_PRIVATE) }
    private var st = Stride.State()
    private var goal = 176
    private var beat = false
    private var beater: Runnable? = null
    private var sensor = true
    private var lastDraw = 0L
    private var lastSaid = 0L
    private var startedAt = 0L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 60) } catch (e: Exception) { null }
        goal = keep.getInt("goal", 176)
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start(onRaw = { a, t ->
            val (s, step) = Stride.feed(st, Pose.lift(a, head.gravity), t)
            st = s
            if (step && startedAt == 0L) startedAt = t
            if (t - lastDraw > 700) {
                lastDraw = t; redraw()
                // 달리는 중에는 렌즈를 읽기 어렵습니다. 고칠 것이 있을 때만 가끔 말로.
                val tip = Stride.coach(st, goal)
                if (Stride.running(st) && t - lastSaid > 30_000 && !tip.startsWith("좋습니다")) { lastSaid = t; voice.say(tip) }
            }
        }) { _, _ -> }
        draw()
    }

    private fun tick() {
        stop(beater)
        if (!beat) return
        beater = every(Stride.beat(goal)) { try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 30) } catch (e: Exception) {} }
    }

    override fun onPause() { head.stop(); stop(beater); super.onPause() }
    override fun onDestroy() { voice.shut(); tone?.release(); super.onDestroy() }

    override fun tap() { beat = !beat; tick(); draw() }
    private fun aim(d: Int) { goal = (goal + d).coerceIn(140, 200); keep.edit().putInt("goal", goal).apply(); tick(); draw() }
    override fun next() = aim(5)
    override fun prev() = aim(-5)
    override fun hold() = tools("달리기 폼", head, listOf("처음부터 다시 재기" to { st = Stride.State(); startedAt = 0; draw() }))

    override fun draw() {
        if (!sensor) { paint("▲ 달리기 폼", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val spm = Stride.cadence(st)
        val b = Stride.bounce(st)
        paint(
            "◆ 달리기 폼 · 목표 $goal" + (if (beat) " ♪" else ""),
            Stride.coach(st, goal),
            if (spm == 0) "" else listOf(
                "위아래 튐  " + (if (b > 0) "%.1fcm".format(b) else "–"),
                "좌우 차    ${Stride.uneven(st)}%",
                "걸음       ${st.total}" + (if (startedAt > 0) " · " + Lens.clock((st.at - startedAt) / 1000) else ""),
            ).joinToString("\n"),
            "탭: 박자 · 쓸기: 목표 걸음",
            big = if (spm == 0) "–" else spm.toString(),
        )
    }
}
