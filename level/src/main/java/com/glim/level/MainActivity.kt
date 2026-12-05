package com.glim.level

import android.content.Context
import android.os.Bundle
import android.widget.FrameLayout
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Sketch
import kotlin.math.cos
import kotlin.math.sin

/**
 * 수평 — 세상 기준으로 수평인 선을 렌즈에 긋습니다.
 *
 * 액자를 걸 때 두 손은 액자를 잡고 있습니다. 수평계를 올려놓을 손이 없습니다.
 * 여기서는 눈앞에 수평선이 떠 있고, 고개를 기울여도 선은 제자리를 지킵니다.
 * 그 선에 액자 윗변을 겹쳐 보면 됩니다.
 *
 *   탭      지금을 0 으로 (안경이 얼굴에 비뚤게 얹혔을 때)
 *   쓸기    수평 ↔ 경사
 *   길게    도구
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var sketch: Sketch
    private val keep by lazy { getSharedPreferences("level", Context.MODE_PRIVATE) }
    private val roll = Level.Smooth()
    private val pitch = Level.Smooth()
    private var zeroRoll = 0f
    private var zeroPitch = 0f
    private var incline = false
    private var sensor = true
    private var lastDraw = 0L

    private val r: Double get() = (if (roll.v.isNaN()) 0.0 else roll.v) - zeroRoll
    private val p: Double get() = (if (pitch.v.isNaN()) 0.0 else pitch.v) - zeroPitch

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this)
        zeroRoll = keep.getFloat("roll", 0f); zeroPitch = keep.getFloat("pitch", 0f)
        sketch = Sketch(this) { c, w, h, pen ->
            if (busy) return@Sketch
            val cx = w / 2; val cy = h / 2
            val a = Math.toRadians(if (incline) p else -r)
            val len = w * 0.46f
            val flat = Level.flat(if (incline) p else r)
            // 가운데 눈금: 렌즈에 고정된 기준.
            pen.strokeWidth = 2f
            c.drawLine(cx, cy - 16f, cx, cy + 16f, pen)
            c.drawLine(cx - len, cy - 8f, cx - len, cy + 8f, pen)
            c.drawLine(cx + len, cy - 8f, cx + len, cy + 8f, pen)
            // 수평선: 세상에 고정된 선. 수평이면 굵어집니다.
            pen.strokeWidth = if (flat) 7f else 3f
            val dx = (cos(a) * len).toFloat(); val dy = (sin(a) * len).toFloat()
            c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, pen)
        }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start { look, t ->
            roll.feed(look.roll); pitch.feed(look.pitch)
            if (t - lastDraw > 60) { lastDraw = t; redraw(); sketch.invalidate() }
        }
        draw()
    }

    override fun onPause() { head.stop(); super.onPause() }

    override fun tap() {
        // 수평인 것(문틀, 수평선)을 보며 탭하면 거기가 0 이 됩니다.
        if (incline) zeroPitch = if (pitch.v.isNaN()) 0f else pitch.v.toFloat()
        else zeroRoll = if (roll.v.isNaN()) 0f else roll.v.toFloat()
        keep.edit().putFloat("roll", zeroRoll).putFloat("pitch", zeroPitch).apply()
        draw()
    }

    override fun next() { incline = !incline; draw() }
    override fun prev() = next()
    override fun hold() = tools("수평", head, listOf("0 을 처음으로 되돌리기" to {
        zeroRoll = 0f; zeroPitch = 0f; keep.edit().clear().apply(); draw()
    }))

    override fun draw() {
        if (!sensor) { paint("▲ 수평", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        if (incline) paint("◆ 경사", Level.slope(p), "", listOf(Level.ramp(p), "쓸기: 수평 · 탭: 0 맞춤").filter { it.isNotEmpty() }.joinToString(" · "), big = Level.big(p))
        else paint("◆ 수평", Level.say(r), "", listOf(Level.drop(r), "쓸기: 경사 · 탭: 0 맞춤").filter { it.isNotEmpty() }.joinToString(" · "), big = Level.big(r))
    }
}
