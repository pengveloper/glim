package com.glim.doze

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Voice

/**
 * 꾸벅 — 졸면 깨웁니다.
 *
 * 고개가 힘없이 떨어졌다 홱 들리는 것, 숙인 채 꼼짝 않는 것을 알아채면
 * 소리와 떨림과 말로 깨웁니다. 책을 보려고 숙인 것과는 가려냅니다.
 *
 *   탭      깨우는 소리 켜고 끄기
 *   길게    도구
 *
 * 공부하거나 밤새 일할 때를 위한 것입니다. 운전 중 안전장치가 아닙니다.
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private var st = Doze.State()
    private val times = ArrayList<Long>()
    private var loud = true
    private var sensor = true
    private var lastDraw = 0L
    private var hotUntil = 0L
    private var lastAlarm: Doze.Alarm? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 100) } catch (e: Exception) { null }
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start { look, t ->
            val (s, alarm) = Doze.feed(st, look.pitch, t)
            st = s
            if (alarm != null) wake(alarm, t)
            if (t - lastDraw > 1000) { lastDraw = t; redraw() }
        }
        draw()
    }

    private fun wake(a: Doze.Alarm, t: Long) {
        times.add(t); lastAlarm = a; hotUntil = t + 6000
        if (loud) {
            try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900) } catch (e: Exception) {}
            voice.say(Doze.say(a))
        }
        try {
            (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
                ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 500), -1))
        } catch (e: Exception) {}
        redraw()
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { voice.shut(); tone?.release(); super.onDestroy() }

    override fun tap() { loud = !loud; if (!loud) voice.hush(); draw() }
    override fun hold() = tools("꾸벅", head, listOf("기록 지우기" to { st = Doze.State(); times.clear(); draw() }))

    override fun draw() {
        if (!sensor) { paint("▲ 꾸벅", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val now = SystemClock.elapsedRealtime()
        val recent = times.count { now - it < 10 * 60_000L }
        val hot = now < hotUntil
        paint(
            (if (hot) "▲ " else "◆ ") + "꾸벅 · 지켜보는 중",
            if (hot) Doze.say(lastAlarm ?: Doze.Alarm.NOD) else Doze.mood(recent),
            listOf(
                "꾸벅       ${st.nods}번",
                "축 처짐    ${st.slumps}번",
                "최근 10분  ${recent}번",
                "지켜본 시간 ${Lens.clock(st.watched / 1000)}",
            ),
            "탭: 소리 ${if (loud) "켜짐" else "꺼짐"} · 운전 중 안전장치가 아닙니다",
            hot = hot,
        )
    }
}
