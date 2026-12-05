package com.glim.neck

import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Voice

/**
 * 거북목 — 오래 숙이고 있으면 알려 줍니다.
 *
 * 자세 교정 기기는 목이나 등에 따로 붙여야 합니다. 안경은 이미 머리에 있습니다.
 * 책을 읽거나 휴대폰을 볼 때 이 앱을 켜 두면, 삼 분을 이어서 숙였을 때 한마디 합니다.
 * 잠깐 고개를 든 것은 쉰 것으로 치지 않습니다.
 *
 *   탭      소리 알림 켜고 끄기
 *   길게    도구 (기록 지우기, 머리 맞추기)
 *
 * 화면이 떠 있는 동안에만 봅니다. 기록은 앱을 닫으면 사라집니다.
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var st = Neck.State()
    private var pitch = 0.0
    private var sound = true
    private var sensor = true
    private var lastDraw = 0L
    private var hotUntil = 0L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start(fast = false) { look, t ->
            pitch += (look.pitch - pitch) * 0.2
            val (s, nudge) = Neck.feed(st, pitch, t)
            st = s
            if (nudge) { hotUntil = t + 8000; if (sound) voice.say(Neck.nudge(st)) }
            if (t - lastDraw > 500 || nudge) { lastDraw = t; redraw() }
        }
        draw()
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    override fun tap() { sound = !sound; if (!sound) voice.hush(); draw() }
    override fun hold() = tools("거북목", head, listOf("기록 지우기" to { st = Neck.State(); draw() }))

    override fun draw() {
        if (!sensor) { paint("▲ 거북목", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val hot = SystemClock.elapsedRealtime() < hotUntil
        paint(
            (if (hot) "▲ " else "◆ ") + "거북목 · " + Neck.pose(pitch),
            if (hot) "고개를 들어 주세요" else "목에 ${Math.round(Neck.load(pitch))}kg",
            listOf(
                "이어서 숙인 시간  ${Neck.span(st.streak)}",
                "가장 길게        ${Neck.span(st.longest)}",
                "숙인 몫          ${Neck.share(st)}%  (${Neck.span(st.watched)} 가운데)",
                "알림             ${st.nudges}번",
            ),
            "탭: 소리 ${if (sound) "켜짐" else "꺼짐"} · 길게: 도구",
            hot = hot,
        )
    }
}
