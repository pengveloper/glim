package com.glim.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 렌즈 HUD 의 그림 도구. 모든 Glim 앱이 같은 모양말을 쓰도록 한곳에 둡니다.
 *
 * 렌즈는 검정이 비치고 초록이 빛나므로, 면을 칠하지 않고 선과 밝기로만 그립니다.
 * 모서리 괄호, 눈금, 훑고 지나가는 빛, 육각 표지, 단추 알약이 기본 낱말입니다.
 */
object Hud {

    fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** 네 모서리의 괄호. [grow] 0..1 로 가운데에서 펼쳐지며 나타납니다. */
    fun brackets(c: Canvas, r: RectF, u: Float, color: Int, p: Paint, grow: Float = 1f) {
        val arm = 18f * u * grow
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 2f * u); p.color = color; p.strokeCap = Paint.Cap.SQUARE
        val cx = r.centerX(); val cy = r.centerY()
        val l = cx + (r.left - cx) * grow; val t = cy + (r.top - cy) * grow
        val rr = cx + (r.right - cx) * grow; val b = cy + (r.bottom - cy) * grow
        c.drawLine(l, t, l + arm, t, p); c.drawLine(l, t, l, t + arm, p)
        c.drawLine(rr, t, rr - arm, t, p); c.drawLine(rr, t, rr, t + arm, p)
        c.drawLine(l, b, l + arm, b, p); c.drawLine(l, b, l, b - arm, p)
        c.drawLine(rr, b, rr - arm, b, p); c.drawLine(rr, b, rr, b - arm, p)
    }

    /** 가운데가 밝고 양끝이 사라지는 가로줄. [scan] 0..1 이면 그 자리를 밝은 빛이 지나갑니다. */
    fun rule(c: Canvas, x0: Float, x1: Float, y: Float, u: Float, color: Int, p: Paint, scan: Float = -1f, reveal: Float = 1f) {
        val end = x0 + (x1 - x0) * reveal.coerceIn(0f, 1f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(x0, 0f, x1, 0f, intArrayOf(alpha(color, 30), alpha(color, 170), alpha(color, 30)), null, Shader.TileMode.CLAMP)
        c.drawRect(x0, y, end, y + max(1f, 1.3f * u), p)
        p.shader = null
        // 작은 눈금
        p.color = alpha(color, 120)
        var x = x0; var i = 0
        while (x <= end) { val h = if (i % 4 == 0) 4f * u else 2f * u; c.drawRect(x, y + 2f * u, x + max(1f, u), y + 2f * u + h, p); x += 12f * u; i++ }
        if (scan in 0f..1f) {
            val sx = x0 + (x1 - x0) * scan; val w = 46f * u
            p.shader = LinearGradient(sx - w, 0f, sx + w, 0f, intArrayOf(alpha(color, 0), alpha(color, 255), alpha(color, 0)), null, Shader.TileMode.CLAMP)
            c.drawRect(sx - w, y - u, sx + w, y + max(2f, 2.4f * u), p)
            p.shader = null
        }
    }

    /** 육각 표지. 안에 작은 점 하나. [spin] 이 있으면 바깥에 도는 호를 그립니다(일하는 중). */
    fun emblem(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, p: Paint, spin: Float = -1f) {
        val hex = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians((60.0 * i) - 90.0)
            val x = cx + r * Math.cos(a).toFloat(); val y = cy + r * Math.sin(a).toFloat()
            if (i == 0) hex.moveTo(x, y) else hex.lineTo(x, y)
        }
        hex.close()
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, r * 0.16f); p.color = color; p.strokeJoin = Paint.Join.ROUND
        c.drawPath(hex, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx, cy, r * 0.32f, p)
        if (spin >= 0f) {
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, r * 0.12f); p.color = alpha(color, 200)
            val o = RectF(cx - r * 1.55f, cy - r * 1.55f, cx + r * 1.55f, cy + r * 1.55f)
            c.drawArc(o, spin * 360f, 70f, false, p)
            c.drawArc(o, spin * 360f + 180f, 70f, false, p)
        }
    }

    /** 고리 눈금: [n] 개의 짧은 바퀴살. [level] 0..1 만큼 밖으로 자라고 밝아집니다(듣는 중 같은 것). */
    fun ring(c: Canvas, cx: Float, cy: Float, r: Float, u: Float, color: Int, p: Paint, level: Float, turn: Float, n: Int = 48) {
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until n) {
            val a = Math.toRadians(i * 360.0 / n + turn * 360.0)
            val wave = (0.5f + 0.5f * Math.sin(i * 0.9 + turn * 12.0).toFloat())
            val len = r * (0.10f + 0.34f * level.coerceIn(0f, 1f) * wave)
            p.strokeWidth = max(1f, 1.8f * u); p.color = alpha(color, (90 + 165 * level.coerceIn(0f, 1f) * wave).toInt())
            val cos = Math.cos(a).toFloat(); val sin = Math.sin(a).toFloat()
            c.drawLine(cx + cos * r, cy + sin * r, cx + cos * (r + len), cy + sin * (r + len), p)
        }
        p.strokeWidth = max(1f, 1.4f * u); p.color = alpha(color, 160)
        c.drawCircle(cx, cy, r * 0.82f, p)
        p.color = alpha(color, 80)
        c.drawCircle(cx, cy, r * 0.56f, p)
    }

    /** 생각하는 중: 마주 도는 두 겹의 끊긴 호. */
    fun spinner(c: Canvas, cx: Float, cy: Float, r: Float, u: Float, color: Int, p: Paint, t: Float) {
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        val o = RectF(cx - r, cy - r, cx + r, cy + r)
        p.strokeWidth = max(1.5f, 2.6f * u); p.color = color
        for (k in 0 until 3) c.drawArc(o, t * 360f + k * 120f, 70f, false, p)
        val i = RectF(cx - r * 0.66f, cy - r * 0.66f, cx + r * 0.66f, cy + r * 0.66f)
        p.strokeWidth = max(1f, 1.6f * u); p.color = alpha(color, 150)
        for (k in 0 until 4) c.drawArc(i, -t * 540f + k * 90f, 40f, false, p)
        p.style = Paint.Style.FILL; p.color = color
        c.drawCircle(cx, cy, r * 0.14f, p)
    }

    /** 손짓 안내를 짧게: "앞으로 쓸기: 다음" → "› 다음". */
    fun shortFoot(foot: String): String = foot
        .replace("앞으로 쓸기: ", "› ").replace("뒤로 쓸기: ", "‹ ")
        .replace("길게 누르기: ", "길게 ").replace("길게: ", "길게 ")
        .replace("뒤로 가기: ", "뒤로 ").replace("탭: ", "탭 ").replace("톡: ", "톡 ")
        .replace("쓸기: ", "쓸기 ").replace("뒤로: ", "뒤로 ")

    fun pills(foot: String): List<String> = shortFoot(foot).split(" · ").map { it.trim() }.filter { it.isNotEmpty() }

    /** 알약들을 너비에 맞춰 줄에 나눕니다(두 줄까지, 넘치면 뒤의 것은 뺍니다). */
    fun pillRows(labels: List<String>, width: Float, u: Float, tp: TextPaint): List<List<Pair<String, Float>>> {
        val rows = ArrayList<ArrayList<Pair<String, Float>>>()
        var cur = ArrayList<Pair<String, Float>>(); var used = 0f
        for (s in labels) {
            var label = s; var w = tp.measureText(label) + 24f * u
            if (w > width) { label = TextUtils.ellipsize(s, tp, width - 24f * u, TextUtils.TruncateAt.END).toString(); w = width }
            if (cur.isNotEmpty() && used + w > width) { rows.add(cur); cur = ArrayList(); used = 0f }
            if (rows.size >= 2) break
            cur.add(label to w); used += w + 8f * u
        }
        if (cur.isNotEmpty() && rows.size < 2) rows.add(cur)
        return rows
    }

    /** 알약 하나: 양끝이 각진 HUD 단추. 첫 글자 앞에 작은 표식. */
    fun pill(c: Canvas, r: RectF, u: Float, label: String, color: Int, edge: Int, p: Paint, tp: TextPaint) {
        val cut = r.height() * 0.32f
        val path = Path().apply {
            moveTo(r.left + cut, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom - cut)
            lineTo(r.right - cut, r.bottom); lineTo(r.left, r.bottom); lineTo(r.left, r.top + cut); close()
        }
        p.style = Paint.Style.FILL; p.color = alpha(edge, 34); c.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.3f * u); p.color = edge; c.drawPath(path, p)
        tp.color = color
        c.drawText(label, r.left + 12f * u, r.centerY() + tp.textSize * 0.36f, tp)
    }

    val clock = SimpleDateFormat("HH:mm", Locale.KOREA)
}

/**
 * 모든 Glim 앱의 렌즈 테두리: 머리줄(육각 표지·제목·시각), 모서리 괄호, 훑는 빛, 아래 단추.
 * 글자 자리는 [LensActivity] 가 그대로 그리고, 이것은 그 둘레만 그립니다.
 */
class HudFrame(ctx: Context) : View(ctx) {

    var head = ""; set(v) { if (field != v) { field = v; invalidate() } }
    var foot = ""; set(v) { if (field != v) { field = v; relayout(); invalidate() } }
    var hot = false; set(v) { if (field != v) { field = v; invalidate() } }
    /** 일하는 중이면 표지 둘레에 호가 돕니다. */
    var working = false; set(v) { if (field != v) { field = v; invalidate() } }
    /** 위·아래 테두리가 차지하는 높이가 바뀌면(단추 줄 수) 글자 자리를 맞추라고 알립니다. */
    var onInsets: ((top: Int, bottom: Int) -> Unit)? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val headP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val pillP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val born = System.currentTimeMillis()
    private var lastInsets = -1 to -1

    private val u get() = (min(width, height) / 480f).coerceAtLeast(0.6f)
    private val pad get() = 22f * u
    private val barH get() = 40f * u
    private val pillH get() = 28f * u

    private val tick = object : Runnable {
        override fun run() { invalidate(); postDelayed(this, if (animating()) 33L else 1000L) }
    }

    private fun animating(): Boolean {
        val t = System.currentTimeMillis() - born
        return t < 700 || working || (t % SWEEP_EVERY) < SWEEP_MS
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); relayout() }

    private fun rows(): List<List<Pair<String, Float>>> {
        pillP.textSize = 13.5f * u
        return Hud.pillRows(Hud.pills(foot), width - 2 * pad, u, pillP)
    }

    private fun relayout() {
        if (width <= 0) return
        val top = (barH + 14f * u).toInt()
        val n = rows().size
        val bottom = (pad * 0.7f + n * (pillH + 7f * u) + (if (n == 0) 6f * u else 6f * u)).toInt()
        if (lastInsets != top to bottom) { lastInsets = top to bottom; onInsets?.invoke(top, bottom) }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val u = u; val pad = pad; val barH = barH
        val now = System.currentTimeMillis()
        val age = (now - born).toFloat()
        val boot = (age / 600f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
        val accent = if (hot) LensActivity.HOT else LensActivity.LENS
        val dim = if (hot) Hud.alpha(LensActivity.HOT, 200) else LensActivity.DIM

        // 모서리 괄호
        Hud.brackets(c, RectF(6f * u, 6f * u, w - 6f * u, h - 6f * u), u, Hud.alpha(accent, 150), p, grow = 0.4f + 0.6f * boot)

        // 머리줄: 육각 표지 · 제목 · 시각
        val cy = barH / 2f + 4f * u
        val spin = if (working) ((now % 1200L) / 1200f) else -1f
        Hud.emblem(c, pad + 8f * u, cy, 8f * u, accent, p, spin)
        headP.textSize = 15f * u
        val time = Hud.clock.format(Date(now))
        val tw = headP.measureText(time)
        headP.color = dim
        c.drawText(time, w - pad - tw, cy + headP.textSize * 0.36f, headP)
        headP.color = if (hot) LensActivity.HOT else accent
        val hx = pad + 24f * u
        val label = TextUtils.ellipsize(head.removePrefix("◆ ").removePrefix("◆"), headP, w - pad - tw - 14f * u - hx, TextUtils.TruncateAt.END).toString()
        c.drawText(label, hx, cy + headP.textSize * 0.36f, headP)
        val phase = (now % SWEEP_EVERY).toFloat()
        val scan = if (phase < SWEEP_MS && age > 700) phase / SWEEP_MS else if (age < 700) age / 700f else -1f
        Hud.rule(c, pad, w - pad, barH + 2f * u, u, accent, p, scan, reveal = boot)

        // 아래 단추
        val rs = rows()
        var y = h - pad * 0.7f - rs.size * (pillH + 7f * u) + 7f * u
        for (row in rs) {
            var x = pad
            for ((s, pw) in row) {
                Hud.pill(c, RectF(x, y, x + pw, y + pillH), u, s, if (hot) LensActivity.HOT else dim, if (hot) Hud.alpha(LensActivity.HOT, 190) else LensActivity.RULE, p, pillP)
                x += pw + 8f * u
            }
            y += pillH + 7f * u
        }
    }

    companion object {
        private const val SWEEP_EVERY = 6000L
        private const val SWEEP_MS = 900L
    }
}
