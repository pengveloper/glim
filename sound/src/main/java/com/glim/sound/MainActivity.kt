package com.glim.sound

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 소리 알림 — 사이렌, 경보음, 갑자기 큰 소리를 눈으로.
 *
 * 이어폰을 끼고 걸을 때, 귀가 잘 안 들릴 때를 위한 것입니다. 알아채면 렌즈가 밝아지고
 * 안경이 떱니다. 소리는 받아 적지 않고 모양(크기, 높이, 되풀이)만 봅니다.
 *
 *   탭      지금 뜬 알림 지우기
 *   길게    도구
 *
 * 놓칠 수도, 잘못 울릴 수도 있습니다. 이것만 믿고 길을 건너지는 마세요.
 */
class MainActivity : LensActivity() {

    private val mic = Mic(16000, 1024)
    private var st = Alert.State()
    private var why = ""
    private var level = 0.0
    private var last: Alert.Kind? = null
    private var hotUntil = 0L
    private val log = ArrayList<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.KOREA)
    private var lastDraw = 0L

    override fun onCreate(saved: Bundle?) { super.onCreate(saved); draw() }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            why = when {
                !ok -> "마이크 권한이 없으면 소리를 들을 수 없습니다"
                !mic.start { buf, rate ->
                    val f = Alert.frame(buf, buf.size, rate)
                    val t = SystemClock.elapsedRealtime()
                    ui.post { heard(f, t) }
                } -> "마이크를 열지 못했습니다"
                else -> ""
            }
            draw()
        }
    }

    private fun heard(f: Alert.Frame, t: Long) {
        val (s, kind) = Alert.feed(st, f, t)
        st = s; level = Alert.level(f.db)
        if (kind != null) {
            last = kind; hotUntil = t + 7000
            log.add(0, clock.format(Date()) + "  " + kind.say); while (log.size > 20) log.removeAt(log.size - 1)
            val wave = when (kind) {
                Alert.Kind.SIREN -> longArrayOf(0, 500, 150, 500, 150, 500)
                Alert.Kind.ALARM -> longArrayOf(0, 200, 100, 200, 100, 200, 100, 200)
                Alert.Kind.LOUD -> longArrayOf(0, 350)
            }
            try { (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(VibrationEffect.createWaveform(wave, -1)) } catch (e: Exception) {}
            redraw()
        } else if (t - lastDraw > 400) { lastDraw = t; redraw() }
    }

    override fun onPause() { mic.stop(); super.onPause() }

    override fun tap() { hotUntil = 0; draw() }
    override fun hold() = tools("소리 알림", extra = listOf("기록 지우기" to { log.clear(); draw() }))

    override fun draw() {
        if (why.isNotEmpty()) { paint("▲ 소리 알림", why, hot = true); return }
        val k = last
        if (k != null && SystemClock.elapsedRealtime() < hotUntil) {
            paint("▲ 소리 알림", k.hint, log.drop(1).take(3).joinToString("\n"), "탭: 지우기", big = k.say, hot = true)
            return
        }
        paint("◆ 소리 알림 · 듣는 중  " + Lens.bar(level, 8),
            "",
            if (log.isEmpty()) listOf("사이렌, 경보음, 갑자기 큰 소리를", "알아채면 렌즈가 밝아지고 떱니다.", "", "소리는 받아 적지 않습니다.")
            else log.take(Lens.LINES),
            "이것만 믿고 길을 건너지는 마세요")
    }
}
