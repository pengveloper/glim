package com.glim.room

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.glim.kit.LensActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 이음의 렌즈 화면. 글자만 늘어놓던 화면 대신 직접 그립니다.
 *
 *   ┌ 로고 · 방 이름 ─────────── 12:30 ┐
 *   │ 제목(크게)                         │
 *   │ ∿∿∿ 듣는 중이면 소리 막대           │
 *   │ 본문                               │
 *   │                                   │
 *   └ [톡 말하기] [› 보고 묻기] [길게 메뉴] ┘
 *
 * 렌즈는 검정이 비치고 초록이 빛납니다. 그래서 바탕은 칠하지 않고, 밝기로만 위계를 줍니다.
 * 고르기 같은 잠깐 화면이 뜨면([busy]) 아무것도 그리지 않아 그 글자가 보이게 합니다.
 */
class Face(ctx: Context, private val busy: () -> Boolean) : View(ctx) {

    enum class Mode { IDLE, LISTEN, THINK, ALERT }

    data class Scene(
        val head: String = "", val title: String = "", val body: String = "", val foot: String = "",
        val big: String = "", val hot: Boolean = false, val mode: Mode = Mode.IDLE, val narrow: Boolean = false,
    )

    var scene = Scene()
        set(v) { field = v; invalidate() }

    /** 마이크 소리 크기 0..1 (듣는 중일 때). */
    var level = 0f
        set(v) { field = v; if (scene.mode == Mode.LISTEN) invalidate() }

    private val lens = LensActivity.LENS
    private val dim = LensActivity.DIM
    private val hot = LensActivity.HOT
    private val rule = LensActivity.RULE

    private val sans = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val headP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium }
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold }
    private val bodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans }
    private val bigP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textAlign = Paint.Align.CENTER }
    private val pillP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium }
    private val clock = SimpleDateFormat("HH:mm", Locale.KOREA)
    private var wasBusy = false
    private val tick = object : Runnable {
        override fun run() {
            val b = busy()
            if (b != wasBusy) { wasBusy = b; invalidate() }
            postDelayed(this, if (scene.mode == Mode.IDLE || scene.mode == Mode.ALERT) 1000L else 250L)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (busy()) return
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val u = min(w / 480f, h / 480f).coerceAtLeast(0.6f)
        val pad = 26f * u
        val s = scene
        val accent = if (s.hot) hot else lens
        val now = System.currentTimeMillis()

        // ── 머리줄: 로고 · 방 이름 · 시각
        val barH = 46f * u
        mark(c, pad, barH / 2f, 24f * u)
        headP.textSize = 15f * u; headP.color = if (s.hot) hot else dim
        val time = clock.format(Date(now))
        val timeW = headP.measureText(time)
        headP.color = dim
        c.drawText(time, w - pad - timeW, barH / 2f + headP.textSize * 0.36f, headP)
        headP.color = if (s.hot) hot else dim
        val headX = pad + 34f * u
        val head = TextUtils.ellipsize(s.head, headP, w - pad - timeW - 14f * u - headX, TextUtils.TruncateAt.END).toString()
        c.drawText(head, headX, barH / 2f + headP.textSize * 0.36f, headP)
        // 머리줄 밑 빛줄
        fill.shader = LinearGradient(pad, 0f, w - pad, 0f, intArrayOf(alpha(accent, 0), alpha(accent, 150), alpha(accent, 0)), null, Shader.TileMode.CLAMP)
        c.drawRect(pad, barH + 4f * u, w - pad, barH + 4f * u + max(1f, 1.4f * u), fill)
        fill.shader = null

        var y = barH + 22f * u
        val right = if (s.narrow) w * 0.56f else w - pad
        val textW = (right - pad).toInt().coerceAtLeast(10)

        // ── 제목
        if (s.title.isNotEmpty()) {
            titleP.textSize = 23f * u; titleP.color = accent
            val lay = layout(s.title, titleP, textW, 2, 1.12f)
            val top = y
            c.save(); c.translate(pad, top); lay.draw(c); c.restore()
            y += lay.height + 8f * u
            if (s.mode == Mode.THINK) {
                val last = lay.lineCount - 1
                dots(c, pad + min(lay.getLineWidth(last) + 14f * u, right - 36f * u), top + lay.getLineBaseline(last) - titleP.textSize * 0.3f, u, now, accent)
            }
        } else if (s.mode == Mode.THINK) { dots(c, pad + 4f * u, y + 10f * u, u, now, accent); y += 26f * u }

        // ── 듣는 중: 소리 막대
        if (s.mode == Mode.LISTEN) { y += 4f * u; wave(c, pad, y, textW.toFloat(), 26f * u, u, now, accent); y += 38f * u }

        // ── 큰 숫자(짝짓기)
        if (s.big.isNotEmpty()) {
            bigP.textSize = (if (s.big.length <= 7) 60f else 40f) * u; bigP.color = lens
            bigP.letterSpacing = 0.12f
            y += bigP.textSize * 0.9f
            c.drawText(s.big, pad + textW / 2f, y, bigP)
            y += 18f * u
        }

        // ── 아래 단추들 (먼저 자리를 재어 본문이 덮지 않게)
        val pills = s.foot.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        pillP.textSize = 14f * u
        val pillH = 30f * u
        val rows = pillRows(pills, w - 2 * pad, u)
        val footTop = h - pad * 0.8f - rows.size * (pillH + 8f * u) + 8f * u

        // ── 본문: 줄은 이미 나뉘어 옵니다. 가장 긴 줄이 들어가게 크기를 맞춥니다.
        if (s.body.isNotEmpty()) {
            val lines = s.body.split('\n')
            var size = 20f * u
            bodyP.textSize = size
            val widest = lines.maxOf { bodyP.measureText(it) }
            if (widest > textW) { size *= textW / widest; bodyP.textSize = size }
            val step = size * 1.42f
            val room = footTop - 14f * u - y
            if (lines.size * step > room && room > 0) { size *= room / (lines.size * step); bodyP.textSize = size }
            val st = bodyP.textSize * 1.42f
            bodyP.color = if (s.title.isEmpty()) accent else alpha(lens, 225)
            var by = y + bodyP.textSize
            for (l in lines) {
                if (by > footTop - 6f * u) break
                val mark = l.startsWith("✓") || l.startsWith("✗") || l.startsWith("▸")
                if (mark) bodyP.color = when { l.startsWith("✗") -> hot; l.startsWith("▸") -> lens; else -> alpha(lens, 225) }
                c.drawText(l, pad, by, bodyP)
                if (mark) bodyP.color = if (s.title.isEmpty()) accent else alpha(lens, 225)
                by += st
            }
        }

        // ── 단추
        var py = footTop
        for (row in rows) {
            var px = pad
            for ((label, pw) in row) {
                val r = RectF(px, py, px + pw, py + pillH)
                stroke.color = if (s.hot) alpha(hot, 200) else rule; stroke.strokeWidth = max(1f, 1.5f * u)
                c.drawRoundRect(r, pillH / 2f, pillH / 2f, stroke)
                pillP.color = if (s.hot) hot else dim
                c.drawText(label, px + 12f * u, py + pillH / 2f + pillP.textSize * 0.36f, pillP)
                px += pw + 8f * u
            }
            py += pillH + 8f * u
        }

        if (s.mode == Mode.LISTEN || s.mode == Mode.THINK) postInvalidateOnAnimation()
    }

    /** 단추들을 줄에 나눠 담습니다. 한 줄에 다 안 들어가면 두 줄, 그래도 넘치면 뒤의 것은 뺍니다. */
    private fun pillRows(pills: List<String>, width: Float, u: Float): List<List<Pair<String, Float>>> {
        val rows = ArrayList<ArrayList<Pair<String, Float>>>()
        var cur = ArrayList<Pair<String, Float>>(); var used = 0f
        for (p in pills) {
            var label = p
            var pw = pillP.measureText(label) + 24f * u
            if (pw > width) { label = TextUtils.ellipsize(p, pillP, width - 24f * u, TextUtils.TruncateAt.END).toString(); pw = width }
            if (cur.isNotEmpty() && used + pw > width) { rows.add(cur); cur = ArrayList(); used = 0f }
            if (rows.size >= 2) break
            cur.add(label to pw); used += pw + 8f * u
        }
        if (cur.isNotEmpty() && rows.size < 2) rows.add(cur)
        return rows
    }

    private fun layout(text: String, p: TextPaint, width: Int, maxLines: Int, spacing: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, spacing)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

    /** 로고: 뒤 말풍선(테두리)과 앞 말풍선(채움). */
    private fun mark(c: Canvas, x: Float, cy: Float, size: Float) {
        val k = size / 24f
        stroke.color = alpha(lens, 170); stroke.strokeWidth = 2.2f * k
        c.drawRoundRect(RectF(x + 8f * k, cy - 10f * k, x + 24f * k, cy + 2f * k), 4f * k, 4f * k, stroke)
        fill.color = lens
        val front = RectF(x, cy - 4f * k, x + 16f * k, cy + 8f * k)
        // 앞 말풍선 둘레에 틈을 내어 겹친 것처럼 보이게
        fill.color = 0xFF000000.toInt(); c.drawRoundRect(RectF(front.left - 2f * k, front.top - 2f * k, front.right + 2f * k, front.bottom + 2f * k), 6f * k, 6f * k, fill)
        fill.color = lens; c.drawRoundRect(front, 4f * k, 4f * k, fill)
        val tail = Path().apply { moveTo(x + 3f * k, cy + 7f * k); lineTo(x + 3f * k, cy + 12f * k); lineTo(x + 8f * k, cy + 7f * k); close() }
        c.drawPath(tail, fill)
    }

    /** 생각하는 중: 세 점이 차례로 밝아집니다. */
    private fun dots(c: Canvas, x: Float, y: Float, u: Float, now: Long, color: Int) {
        for (i in 0 until 3) {
            val t = ((now / 160L + i * 2) % 6).toInt()
            fill.color = alpha(color, if (t < 2) 255 else 90)
            c.drawCircle(x + i * 11f * u, y, 3.6f * u, fill)
        }
    }

    /** 듣는 중: 소리 크기에 따라 움직이는 막대. */
    private fun wave(c: Canvas, x: Float, y: Float, width: Float, height: Float, u: Float, now: Long, color: Int) {
        val n = 23
        val gap = width / n
        val lv = level.coerceIn(0f, 1f)
        for (i in 0 until n) {
            val phase = now / 140.0 + i * 0.55
            val mid = 1f - abs(i - n / 2f) / (n / 2f)
            val amp = (0.18f + 0.82f * lv) * (0.35f + 0.65f * mid) * (0.55f + 0.45f * sin(phase).toFloat())
            val bh = max(2.5f * u, height * amp)
            fill.color = alpha(color, (110 + 145 * mid).toInt())
            c.drawRoundRect(RectF(x + i * gap + gap * 0.3f, y + (height - bh) / 2f, x + i * gap + gap * 0.7f, y + (height + bh) / 2f), 2f * u, 2f * u, fill)
        }
    }

    private fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
}
