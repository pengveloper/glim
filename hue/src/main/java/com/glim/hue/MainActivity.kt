package com.glim.hue

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Eye
import com.glim.kit.LensActivity
import com.glim.kit.Tint
import com.glim.kit.Voice

/**
 * 색 이름 — 보는 곳 한가운데의 색을 말로.
 *
 * 옷을 맞춰 입을 때, 전선이나 약 봉지의 색을 볼 때, 익은 과일을 고를 때.
 * 색 이름과 함께, 그 색이 무엇과 헷갈리기 쉬운지도 알려 줍니다.
 *
 *   탭      지금 색을 붙잡고 소리로 읽기 · 다시 탭하면 풀기
 *   길게    도구
 *
 * 조명에 따라 색은 달라 보입니다. 전구 아래에서는 누렇게, 그늘에서는 푸르게 나옵니다.
 * 사진은 찍지 않고 가운데 색만 읽습니다.
 */
class MainActivity : LensActivity() {

    private lateinit var eye: Eye
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("hue", Context.MODE_PRIVATE) }
    private val steady = Hue.Steady()
    private var rgb: Tint.Rgb? = null
    private var luma = 128.0
    private var frozen = false
    private var why = ""
    private var said = ""

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); voice = Voice(this)
        draw()
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없으면 색을 볼 수 없습니다"; draw(); return@need }
            eye.start(onFrame = { f ->
                if (!frozen) {
                    rgb = steady.feed(f.rgb); luma = f.luma
                    val n = Hue.name(rgb!!)
                    if (n != said) { said = n; redraw() }
                }
            }, ready = { why = ""; draw() }, fail = { why = it; draw() })
        }
    }

    override fun onPause() { eye.stop(); super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    override fun tap() {
        frozen = !frozen
        val c = rgb
        if (frozen && c != null) voice.say(Hue.name(c))
        draw()
    }
    override fun hold() = tools("색 이름")

    override fun draw() {
        if (why.isNotEmpty()) { paint("▲ 색 이름", why, hot = true); return }
        val c = rgb
        if (c == null) { paint("◆ 색 이름", "카메라를 켜는 중…"); return }
        val name = Hue.name(c)
        val twins = Hue.twins(name)
        paint(
            "◆ 색 이름" + (if (frozen) " · 붙잡음" else ""),
            if (twins.isEmpty()) "" else "$twins 과 헷갈리기 쉽습니다",
            listOf(Hue.light(luma)).filter { it.isNotEmpty() }.joinToString("\n"),
            "${Hue.hex(c)} · 탭: " + (if (frozen) "풀기" else "붙잡고 읽기") + " · 가운데를 봅니다",
            big = name,
        )
    }
}
