package com.glim.caption

import android.Manifest
import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Ears
import com.glim.kit.LensActivity

/**
 * 실시간 자막 — 들리는 말을 그대로 글로.
 *
 * 해외 안경에서 가장 많이 쓰이는 기능인데 한국어판이 없었습니다. 시끄러운 식당,
 * 마스크 쓴 상대, 웅얼거리는 강연, 잘 안 들리는 귀를 위한 것입니다.
 *
 *   탭          되짚다가 지금으로 · 멈췄으면 다시 듣기
 *   뒤로 쓸기   지난 줄 되짚기 (그 사이에도 계속 받아 적습니다)
 *   앞으로 쓸기 되짚던 자리에서 앞으로
 *   길게        멈춤 · 멈춘 채로 길게: 듣는 말 바꾸기, 지우기
 *
 * 받아 적은 글은 어디에도 남기지 않습니다. 앱을 닫으면 사라집니다.
 */
class MainActivity : LensActivity() {

    private val tongues = listOf("ko-KR" to "한국어", "en-US" to "영어", "ja-JP" to "일본어", "zh-CN" to "중국어")

    private lateinit var ears: Ears
    private var st = Flow.State()
    private var on = false
    private var why = ""
    private var lang = 0
    private var meter = 0

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this)
        draw()
        listen()
    }

    override fun onPause() { super.onPause(); halt() }
    override fun onDestroy() { ears.stop(); super.onDestroy() }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { why = "마이크 권한이 없으면 받아 적을 수 없습니다"; on = false; draw(); return@need }
            why = ""; on = true
            ears.keep(tongues[lang].first, object : Ears.To {
                override fun hearing(said: String) { st = Flow.hearing(st, said, SystemClock.elapsedRealtime()); draw() }
                override fun heard(said: String) {
                    val now = SystemClock.elapsedRealtime()
                    st = if (said.isBlank()) Flow.broke(st, now) else Flow.heard(st, said, now)
                    draw()
                }
                override fun failed(reason: String) { on = false; why = reason; draw() }
                override fun level(v: Float) {
                    val m = (v * 3.99f).toInt()
                    if (m != meter) { meter = m; if (!busy) draw() }
                }
            })
            draw()
        }
    }

    private fun halt() {
        if (!on) return
        ears.stop(); on = false; meter = 0
        st = Flow.broke(st, SystemClock.elapsedRealtime())
        redraw()
    }

    override fun tap() {
        when {
            st.reading -> { st = Flow.live(st); draw() }
            !on -> listen()
        }
    }

    override fun prev() { st = Flow.back(st); draw() }
    override fun next() { st = Flow.forward(st); draw() }

    override fun hold() {
        if (on) { halt(); return }
        choose("실시간 자막", listOf(
            "다시 듣기" to { listen() },
            "듣는 말: ${tongues[lang].second} → ${tongues[(lang + 1) % tongues.size].second}" to {
                lang = (lang + 1) % tongues.size; listen()
            },
            "모두 지우기" to { st = Flow.clear(st); draw() },
            "입력 배우기" to { learn() },
        ))
    }

    override fun draw() {
        val bars = if (on) "  " + "▮".repeat(meter) + "▯".repeat(3 - meter) else ""
        val empty = st.past.isEmpty() && st.now.whole.isEmpty()
        val body = when {
            why.isNotEmpty() -> why
            empty && on -> "듣고 있습니다.\n말소리가 들리면 여기에 글로 흐릅니다."
            empty -> "멈춰 있습니다."
            else -> Flow.view(st).joinToString("\n")
        }
        paint(
            head = (if (why.isEmpty()) "◆ " else "▲ ") + "자막 · " + tongues[lang].second + bars,
            body = body,
            foot = if (why.isNotEmpty()) "탭: 다시 듣기" else Flow.foot(st, on),
            hot = why.isNotEmpty(),
        )
    }
}
