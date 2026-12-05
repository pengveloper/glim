package com.glim.height

import android.content.Context
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Voice

/**
 * 높이 재기 — 밑동을 보고 탭, 꼭대기를 보고 탭.
 *
 * 줄자도 휴대폰도 꺼내지 않습니다. 눈이 곧 각도기입니다.
 * 밑동을 내려다보는 동안에는 거기까지의 거리가, 올려다보는 동안에는 높이가 그 자리에서 바뀝니다.
 *
 *   탭      지금 보는 곳을 잡기
 *   쓸기    내 키 고치기 (눈높이가 여기서 나옵니다)
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private enum class Stage { BASE, TOP, DONE }

    private lateinit var head: Head
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("height", Context.MODE_PRIVATE) }
    private var stage = Stage.BASE
    private var mine = Tall.HEIGHT_DEFAULT
    private var pitch = 0.0
    private var base = 0.0
    private var result: Tall.Result? = null
    private var sensor = true
    private var lastDraw = 0L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        mine = keep.getInt("mine", Tall.HEIGHT_DEFAULT)
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start(fast = false) { look, t ->
            // 손떨림 같은 잔 흔들림을 눌러 둡니다.
            pitch += (look.pitch - pitch) * 0.25
            if (stage != Stage.DONE && t - lastDraw > 120) { lastDraw = t; redraw() }
        }
        draw()
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    override fun tap() {
        when (stage) {
            Stage.BASE -> if (Tall.distance(Tall.eye(mine), pitch) != null) { base = pitch; stage = Stage.TOP }
            Stage.TOP -> {
                val r = Tall.measure(Tall.eye(mine), base, pitch)
                if (r != null) { result = r; stage = Stage.DONE; voice.say("높이 ${Tall.say(r.height)}") }
            }
            Stage.DONE -> { stage = Stage.BASE; result = null }
        }
        draw()
    }

    override fun next() { mine = (mine + 1).coerceAtMost(210); keep.edit().putInt("mine", mine).apply(); draw() }
    override fun prev() { mine = (mine - 1).coerceAtLeast(100); keep.edit().putInt("mine", mine).apply(); draw() }
    override fun hold() = tools("높이 재기", head)
    override fun back(): Boolean { if (stage == Stage.BASE) return false; stage = Stage.BASE; result = null; draw(); return true }

    override fun draw() {
        val eye = Tall.eye(mine)
        if (!sensor) { paint("▲ 높이 재기", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        when (stage) {
            Stage.BASE -> {
                val d = Tall.distance(eye, pitch)
                paint("◆ 높이 재기 1/2", "밑동을 보고 탭",
                    if (d == null) "재려는 것이 바닥에 닿는 자리를\n내려다보세요." else "거기까지의 거리",
                    "내 키 ${mine}cm · 쓸기로 고침 · 길게: 도구",
                    big = if (d == null) "" else Tall.say(d))
            }
            Stage.TOP -> {
                val r = Tall.measure(eye, base, pitch)
                paint("◆ 높이 재기 2/2", "꼭대기를 보고 탭",
                    if (r == null) Tall.why(eye, base, pitch) else "거리 ${Tall.say(r.distance)}",
                    "뒤로 가기: 밑동부터 다시",
                    big = if (r == null) "" else Tall.say(r.height))
            }
            Stage.DONE -> {
                val r = result ?: return
                paint("◆ 높이", listOf(Tall.floors(r.height), Tall.trust(r)).filter { it.isNotEmpty() }.joinToString(" · "),
                    "거리 ${Tall.say(r.distance)}\n눈높이 ${Tall.say(eye)}", "탭: 다시 재기", big = Tall.say(r.height))
            }
        }
    }
}
