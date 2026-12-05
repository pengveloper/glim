package com.glim.tune

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.widget.FrameLayout
import com.glim.kit.LensActivity
import com.glim.kit.Mic
import com.glim.kit.Sketch
import kotlin.math.abs

/**
 * 조율 — 바늘이 눈앞에 떠 있습니다.
 *
 * 두 손은 줄과 줄감개에 두고, 고개를 숙이지 않고 맞춥니다.
 * 가운데 선에 바늘이 오면 굵어집니다.
 *
 *   쓸기    악기 고르기 (모든 음 · 기타 · 우쿨렐레 · 바이올린 · 베이스)
 *   탭      기준음 고치기 (440 → 441 → 442 → 438 → 439)
 *   길게    도구
 *
 * 소리는 그 자리에서 음높이만 재고 버립니다. 어디에도 남기지 않습니다.
 */
class MainActivity : LensActivity() {

    private val mic = Mic(16000, 2048)
    private val steady = Pitch.Steady()
    private val keep by lazy { getSharedPreferences("tune", Context.MODE_PRIVATE) }
    private lateinit var sketch: Sketch
    private var tool = Pitch.Tool.GUITAR
    private var a4 = 440
    private var note: Pitch.Note? = null
    private var hz = 0.0
    private var why = ""
    @Volatile private var needle = Float.NaN

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        tool = Pitch.Tool.values()[keep.getInt("tool", Pitch.Tool.GUITAR.ordinal).coerceIn(0, Pitch.Tool.values().size - 1)]
        a4 = keep.getInt("a4", 440)
        sketch = Sketch(this) { c, w, h, pen ->
            if (busy) return@Sketch
            val y = h * 0.45f; val half = w * 0.45f; val cx = w / 2
            // 눈금: −50, −25, 0, +25, +50 센트.
            pen.strokeWidth = 2f
            c.drawLine(cx - half, y, cx + half, y, pen)
            for (k in -2..2) {
                val x = cx + half * k / 2f
                val len = if (k == 0) 26f else 12f
                c.drawLine(x, y - len, x, y + len, pen)
            }
            val n = needle
            if (!n.isNaN()) {
                val x = cx + half * (n.coerceIn(-50f, 50f) / 50f)
                pen.strokeWidth = if (abs(n) <= Pitch.IN_TUNE) 9f else 4f
                c.drawLine(x, y - 44f, x, y + 44f, pen)
            }
        }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        draw()
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            why = when {
                !ok -> "마이크 권한이 없으면 소리를 들을 수 없습니다"
                !mic.start(raw = true) { buf, rate ->
                    val f = Pitch.detect(buf, buf.size, rate)
                    ui.post { heard(f) }
                } -> "마이크를 열지 못했습니다"
                else -> ""
            }
            draw()
        }
    }

    private fun heard(f: Double?) {
        val v = steady.feed(f)
        if (v == null) { if (note != null) { note = null; needle = Float.NaN; redraw(); sketch.invalidate() }; return }
        hz = v
        val n = Pitch.against(v, tool, a4.toDouble())
        note = n; needle = n.cents.toFloat()
        redraw(); sketch.invalidate()
    }

    override fun onPause() { mic.stop(); super.onPause() }

    private fun pick(step: Int) {
        val all = Pitch.Tool.values()
        tool = all[(tool.ordinal + step + all.size) % all.size]
        keep.edit().putInt("tool", tool.ordinal).apply(); draw()
    }
    override fun next() = pick(1)
    override fun prev() = pick(-1)
    override fun tap() {
        a4 = when (a4) { 440 -> 441; 441 -> 442; 442 -> 438; 438 -> 439; else -> 440 }
        keep.edit().putInt("a4", a4).apply(); draw()
    }
    override fun hold() = tools("조율")

    override fun draw() {
        if (why.isNotEmpty()) { paint("▲ 조율", why, hot = true); return }
        val n = note
        val head = "◆ 조율 · ${tool.say} · 라=$a4"
        if (n == null) {
            paint(head, "줄을 하나 튕기세요", "", "쓸기: 악기 · 탭: 기준음", big = "–")
            return
        }
        val which = Pitch.stringNo(n, tool)
        paint(head,
            listOf(which, Pitch.advice(n.cents)).filter { it.isNotEmpty() }.joinToString(" · "),
            "", "%+.0f센트 · %.1fHz · %s".format(n.cents, hz, n.ab),
            big = n.ko)
    }
}
