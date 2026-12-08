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
import com.glim.kit.Hud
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
 *   │ › 내가 한 물음(작게)                │
 *   │ 제목(크게)                         │
 *   │ ∿∿∿ 듣는 중이면 소리 막대           │
 *   │ 본문 또는 목록                      │
 *   │                     • • ○ (쪽)     │
 *   └ [톡 말하기] [› 보고 묻기] [길게 메뉴] ┘
 *
 * 렌즈는 검정이 비치고 초록이 빛납니다. 그래서 바탕은 칠하지 않고, 밝기로만 위계를 줍니다.
 * 손짓 확인 같은 잠깐 화면이 뜨면([busy]) 아무것도 그리지 않아 그 글자가 보이게 합니다.
 *
 * 긴 글은 [pages] 가 실제 글자 크기와 화면 높이로 재어 쪽을 나눕니다. 글자를 줄여 우겨넣지 않습니다.
 */
class Face(ctx: Context, private val busy: () -> Boolean) : View(ctx) {

    enum class Mode { IDLE, LISTEN, THINK, ALERT }

    /** 목록 한 줄. @param tone 0 보통, 1 좋음(✓), 2 문제(✗), 3 흐리게 */
    data class Item(val text: String, val right: String = "", val on: Boolean = false, val tone: Int = 0)

    /**
     * @param lead 제목 위의 작은 한 줄(내가 한 물음 같은 것).
     * @param flow 본문을 이 화면 너비로 감아 그립니다(답·글). 끄면 줄을 그대로 두고, 넘치면 줄입니다(점검 결과 같은 것).
     * @param list 본문 대신 고르는 목록.
     * @param at 지금 쪽(0부터), @param of 모두 몇 쪽(2 이상이면 점으로 보여 줍니다).
     * @param key 화면이 바뀌었는지 가리는 이름. 바뀌면 살짝 밝아지며 나타납니다.
     */
    data class Scene(
        val head: String = "", val title: String = "", val body: String = "", val foot: String = "",
        val big: String = "", val hot: Boolean = false, val mode: Mode = Mode.IDLE, val narrow: Boolean = false,
        val lead: String = "", val flow: Boolean = false, val list: List<Item> = emptyList(),
        val at: Int = 0, val of: Int = 0, val key: String = "",
        /** 오른쪽에 큰 고리(듣는 중)나 도는 호(생각 중)를 그립니다. 그만큼 글자 자리가 좁아집니다. */
        val orb: Boolean = false,
    )

    var scene = Scene()
        set(v) {
            val changed = v.key != field.key
            field = v
            if (changed && isAttachedToWindow) { animate().cancel(); alpha = 0.35f; animate().alpha(1f).setDuration(160).start() }
            invalidate()
        }

    /** 마이크 소리 크기 0..1 (듣는 중일 때). */
    var level = 0f
        set(v) { field = v; if (scene.mode == Mode.LISTEN) invalidate() }

    /** 글자 크기 배율(보통 1, 크게 1.2). */
    var scale = 1f
        set(v) { field = v.coerceIn(0.8f, 1.5f); cache = null; invalidate() }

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
    private val leadP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans }
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; setShadowLayer(10f, 0f, 0f, 0x666EF7A0) }
    private val bodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans }
    private val itemP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans }
    private val bigP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textAlign = Paint.Align.CENTER }
    private val pillP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium }
    private val clock = SimpleDateFormat("HH:mm", Locale.KOREA)
    private var wasBusy = false
    private val born = System.currentTimeMillis()
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = object : Runnable {
        override fun run() {
            val b = busy()
            if (b != wasBusy) { wasBusy = b; invalidate() }
            val age = System.currentTimeMillis() - born
            val sweeping = age < 800 || (age % 6000L) < 1000L
            // 훑는 빛·숨 쉬는 고리·시계는 이 박자로 다시 그립니다(듣기·생각은 그리기 쪽에서 매 장면 다시 그림).
            if (!b && (sweeping || scene.orb || age % 60000L < 1100L)) invalidate()
            postDelayed(this, if (sweeping) 33L else if (scene.orb) 66L else if (scene.mode == Mode.IDLE || scene.mode == Mode.ALERT) 1000L else 250L)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); cache = null }

    // ---- 자리 재기 ----

    private val u get() = min(width / 480f, height / 480f).coerceAtLeast(0.6f)
    private val pad get() = 26f * u
    private val barH get() = 46f * u
    private val pillH get() = 32f * u * min(scale, 1.15f)
    private fun bodySize() = 23.5f * u * scale
    private fun bodyStep() = 1.34f
    private fun leadH() = 24f * u * min(scale, 1.2f)

    /** 본문이 들어갈 세로 자리 [위, 아래]. 쪽 나누기와 그리기가 같은 셈을 씁니다. */
    private fun bodyBox(s: Scene, titleH: Float, pillRows: Int): Pair<Float, Float> {
        var y = barH + 20f * u
        if (s.lead.isNotEmpty()) y += leadH() + 4f * u
        if (titleH > 0) y += titleH + 8f * u else if (s.mode == Mode.THINK) y += 26f * u
        if (s.big.isNotEmpty()) y += bigSize(s.big) * 0.9f + 18f * u
        val bottom = height - pad * 0.8f - pillRows * (pillH + 8f * u) + 8f * u - (if (s.of > 1) 16f * u else 4f * u)
        return y to bottom
    }

    private fun bigSize(big: String) = (if (big.length <= 7) 60f else 40f) * u

    private var cache: Triple<String, String, List<String>>? = null

    /**
     * 긴 글을 이 화면에 맞는 쪽으로 나눕니다. [like] 는 그 글을 띄울 화면(물음 줄·단추가 있는지)입니다.
     * 아직 화면 크기를 모르면 null 을 돌려줍니다(그때는 부르는 쪽이 글자 수로 나눕니다).
     */
    fun pages(text: String, like: Scene): List<String>? {
        if (width <= 0 || height <= 0) return null
        val sig = "${width}x$height|$scale|${like.lead.isNotEmpty()}|${like.title}|${like.foot}"
        cache?.let { if (it.first == text && it.second == sig) return it.third }
        val textW = (width - 2 * pad).toInt().coerceAtLeast(10)
        titleP.textSize = 26f * u * scale
        val titleH = if (like.title.isEmpty()) 0f else layout(like.title, titleP, textW, 2, 1.12f).height.toFloat()
        pillP.textSize = 15.5f * u * min(scale, 1.15f)
        val rows = pillRows(splitPills(like.foot), width - 2 * pad, u).size
        val (top, bottom) = bodyBox(like.copy(of = 2), titleH, rows)
        bodyP.textSize = bodySize()
        val lay = flowLayout(text, textW)
        val room = (bottom - top).coerceAtLeast(bodyP.textSize * 2)
        val out = ArrayList<String>()
        var line = 0
        while (line < lay.lineCount) {
            val startTop = lay.getLineTop(line)
            var end = line
            while (end + 1 < lay.lineCount && lay.getLineBottom(end + 1) - startTop <= room) end++
            out.add(text.substring(lay.getLineStart(line), lay.getLineEnd(end)).trim('\n', ' '))
            line = end + 1
        }
        val res = out.filter { it.isNotBlank() }.ifEmpty { listOf("") }
        cache = Triple(text, sig, res)
        return res
    }

    private fun flowLayout(text: String, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, bodyP, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, bodyStep()).setIncludePad(false).build()

    // ---- 그리기 ----

    override fun onDraw(c: Canvas) {
        if (busy()) return
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val u = u; val pad = pad; val barH = barH
        val s = scene
        val accent = if (s.hot) hot else lens
        val now = System.currentTimeMillis()

        // ── 머리줄: 로고 · 방 이름 · 시각
        mark(c, pad, barH / 2f, 24f * u)
        headP.textSize = 16f * u * min(scale, 1.15f)
        val time = clock.format(Date(now))
        val timeW = headP.measureText(time)
        headP.color = dim
        c.drawText(time, w - pad - timeW, barH / 2f + headP.textSize * 0.36f, headP)
        headP.color = if (s.hot) hot else dim
        val headX = pad + 34f * u
        val head = TextUtils.ellipsize(s.head, headP, w - pad - timeW - 14f * u - headX, TextUtils.TruncateAt.END).toString()
        c.drawText(head, headX, barH / 2f + headP.textSize * 0.36f, headP)
        // 모서리 괄호(처음 열 때 가운데서 펼쳐짐)와 훑고 지나가는 빛
        val age = (now - born).toFloat()
        val boot = (age / 600f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
        Hud.brackets(c, RectF(6f * u, 6f * u, w - 6f * u, h - 6f * u), u, alpha(accent, 150), hp, grow = 0.4f + 0.6f * boot)
        val phase = (now % 6000L).toFloat()
        val scan = if (age < 700) age / 700f else if (phase < 900f) phase / 900f else -1f
        Hud.rule(c, pad, w - pad, barH + 4f * u, u, accent, hp, scan, reveal = boot)
        // 따라 듣는 중이면 시각 옆에 작은 고리
        if (s.mode == Mode.LISTEN && !s.orb) Hud.ring(c, w - pad - timeW - 16f * u, barH / 2f, 6f * u, u, accent, hp, level, (now % 4000L) / 4000f, n = 16)

        var y = barH + 20f * u
        val orbR = 40f * u
        val right = when { s.narrow -> w * 0.56f; s.orb -> w - pad - orbR * 2f - 30f * u; else -> w - pad }
        val textW = (right - pad).toInt().coerceAtLeast(10)

        // ── 물음 줄(작게)
        if (s.lead.isNotEmpty()) {
            leadP.textSize = 17.5f * u * min(scale, 1.2f); leadP.color = dim
            val t = TextUtils.ellipsize("› " + s.lead, leadP, textW.toFloat(), TextUtils.TruncateAt.END).toString()
            c.drawText(t, pad, y + leadP.textSize, leadP)
            y += leadH() + 4f * u
        }

        // ── 제목
        var titleH = 0f
        if (s.title.isNotEmpty()) {
            titleP.textSize = 26f * u * scale; titleP.color = accent
            val lay = layout(s.title, titleP, textW, 2, 1.12f)
            val top = y
            c.save(); c.translate(pad, top); lay.draw(c); c.restore()
            titleH = lay.height.toFloat()
            y += titleH + 8f * u
            if (s.mode == Mode.THINK && !s.orb) {
                val last = lay.lineCount - 1
                dots(c, pad + min(lay.getLineWidth(last) + 14f * u, right - 36f * u), top + lay.getLineBaseline(last) - titleP.textSize * 0.3f, u, now, accent)
            }
        } else if (s.mode == Mode.THINK && !s.orb) { dots(c, pad + 4f * u, y + 10f * u, u, now, accent); y += 26f * u }

        // ── 오른쪽 큰 고리: 듣는 중이면 소리에 맞춰 자라고, 생각 중이면 두 겹 호가 돕니다
        if (s.orb) {
            val ocx = w - pad - orbR - 6f * u; val ocy = barH + 22f * u + orbR + 6f * u
            when (s.mode) {
                Mode.LISTEN -> Hud.ring(c, ocx, ocy, orbR, u, accent, hp, level, (now % 6000L) / 6000f)
                Mode.THINK -> Hud.spinner(c, ocx, ocy, orbR * 0.9f, u, accent, hp, (now % 1600L) / 1600f)
                // 기다리는 중: 숨 쉬듯 천천히 도는 고리
                else -> Hud.ring(c, ocx, ocy, orbR * 0.86f, u, alpha(accent, 200), hp, 0.10f + 0.08f * sin(now / 900.0).toFloat(), (now % 24000L) / 24000f, n = 36)
            }
        }

        // ── 큰 숫자(짝짓기)
        if (s.big.isNotEmpty()) {
            bigP.textSize = bigSize(s.big); bigP.color = lens; bigP.letterSpacing = 0.12f
            y += bigP.textSize * 0.9f
            c.drawText(s.big, pad + textW / 2f, y, bigP)
            y += 18f * u
        }

        // ── 아래 단추 자리를 먼저 재어 본문이 덮지 않게
        pillP.textSize = 15.5f * u * min(scale, 1.15f)
        val rows = pillRows(splitPills(s.foot), w - 2 * pad, u)
        val (_, bodyBottom) = bodyBox(s, titleH, rows.size)
        val footTop = h - pad * 0.8f - rows.size * (pillH + 8f * u) + 8f * u

        when {
            s.list.isNotEmpty() -> list(c, s.list, pad, y, textW.toFloat(), bodyBottom, u, accent)
            s.body.isNotEmpty() && s.flow -> {
                bodyP.textSize = bodySize(); bodyP.color = if (s.title.isEmpty() && s.lead.isEmpty()) accent else alpha(lens, 230)
                val lay = flowLayout(s.body, textW)
                c.save(); c.clipRect(0f, y, w, bodyBottom + 4f * u); c.translate(pad, y + 2f * u); lay.draw(c); c.restore()
            }
            s.body.isNotEmpty() -> lines(c, s, pad, y, textW, bodyBottom, u, accent)
        }

        // ── 쪽 점
        if (s.of > 1) pageDots(c, w / 2f, bodyBottom + 10f * u, u, s.at, s.of, accent)

        // ── 단추
        var py = footTop
        for (row in rows) {
            var px = pad
            for ((label, pw) in row) {
                Hud.pill(c, RectF(px, py, px + pw, py + pillH), u, label, if (s.hot) hot else dim, if (s.hot) alpha(hot, 200) else rule, hp, pillP)
                px += pw + 8f * u
            }
            py += pillH + 8f * u
        }

        if (s.mode == Mode.LISTEN || s.mode == Mode.THINK) postInvalidateOnAnimation()
    }

    /** 줄을 그대로 그립니다. 가장 긴 줄이 들어가고 모든 줄이 자리에 들게 크기를 맞춥니다. */
    private fun lines(c: Canvas, s: Scene, x: Float, top: Float, textW: Int, bottom: Float, u: Float, accent: Int) {
        val ls = s.body.split('\n')
        var size = 22f * u * scale
        bodyP.textSize = size
        val widest = ls.maxOf { bodyP.measureText(it) }
        if (widest > textW) { size *= textW / widest; bodyP.textSize = size }
        val room = bottom - top
        if (ls.size * size * 1.42f > room && room > 0) { size *= room / (ls.size * size * 1.42f); bodyP.textSize = size }
        val st = bodyP.textSize * 1.42f
        val base = if (s.title.isEmpty()) accent else alpha(lens, 225)
        var by = top + bodyP.textSize
        for (l in ls) {
            if (by > bottom + 2f * u) break
            bodyP.color = when { l.startsWith("✗") -> hot; l.startsWith("✓") -> alpha(lens, 225); l.startsWith("▸") -> lens; l.startsWith("·") -> dim; else -> base }
            c.drawText(l, x, by, bodyP)
            by += st
        }
    }

    /** 고르는 목록: 고른 줄은 옅은 띠와 왼쪽 막대로, 나머지는 흐리게. 고른 줄이 늘 보이게 창을 옮깁니다. */
    private fun list(c: Canvas, items: List<Item>, x: Float, top: Float, width: Float, bottom: Float, u: Float, accent: Int) {
        itemP.textSize = 21f * u * scale
        val rowH = itemP.textSize * 1.75f
        val fit = ((bottom - top) / rowH).toInt().coerceAtLeast(1)
        val sel = items.indexOfFirst { it.on }.coerceAtLeast(0)
        val from = (sel - fit / 2).coerceIn(0, (items.size - fit).coerceAtLeast(0))
        var y = top
        for (i in from until min(items.size, from + fit)) {
            val it = items[i]
            if (it.on) {
                val r = RectF(x - 8f * u, y + 3f * u, x + width + 4f * u, y + rowH - 3f * u)
                val cut = r.height() * 0.3f
                val band = Path().apply { moveTo(r.left + cut, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom - cut); lineTo(r.right - cut, r.bottom); lineTo(r.left, r.bottom); lineTo(r.left, r.top + cut); close() }
                fill.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(alpha(accent, 70), alpha(accent, 14)), null, Shader.TileMode.CLAMP)
                c.drawPath(band, fill); fill.shader = null
                stroke.color = alpha(accent, 160); stroke.strokeWidth = max(1f, 1.2f * u); c.drawPath(band, stroke)
            }
            itemP.typeface = if (it.on) medium else sans
            itemP.color = when { it.tone == 2 -> hot; it.on -> accent; it.tone == 3 -> dim; else -> alpha(lens, 200) }
            val base = y + rowH / 2f + itemP.textSize * 0.36f
            var rw = 0f
            if (it.right.isNotEmpty()) {
                val rp = TextPaint(itemP).apply { textSize = itemP.textSize * 0.82f; color = if (it.on) accent else dim; typeface = sans }
                rw = rp.measureText(it.right)
                c.drawText(it.right, x + width - rw, base, rp)
                rw += 12f * u
            }
            val label = TextUtils.ellipsize(it.text, itemP, width - rw - 6f * u, TextUtils.TruncateAt.END).toString()
            c.drawText(label, x + 6f * u, base, itemP)
            y += rowH
        }
        // 위아래로 더 있으면 작은 표시
        fill.color = dim
        if (from > 0) tri(c, x + width - 4f * u, top - 2f * u, 5f * u, up = true)
        if (from + fit < items.size) tri(c, x + width - 4f * u, top + fit * rowH + 4f * u, 5f * u, up = false)
    }

    private fun tri(c: Canvas, cx: Float, cy: Float, r: Float, up: Boolean) {
        val p = Path().apply {
            if (up) { moveTo(cx - r, cy + r * 0.5f); lineTo(cx + r, cy + r * 0.5f); lineTo(cx, cy - r * 0.6f) }
            else { moveTo(cx - r, cy - r * 0.5f); lineTo(cx + r, cy - r * 0.5f); lineTo(cx, cy + r * 0.6f) }
            close()
        }
        c.drawPath(p, fill)
    }

    /** 몇 쪽 가운데 어디인지: 지금 쪽만 길쭉하게 밝힙니다. 쪽이 많으면 숫자로. */
    private fun pageDots(c: Canvas, cx: Float, cy: Float, u: Float, at: Int, of: Int, accent: Int) {
        if (of > 9) {
            pillP.color = dim
            val t = "${at + 1} / $of"
            c.drawText(t, cx - pillP.measureText(t) / 2f, cy + pillP.textSize * 0.36f, pillP)
            return
        }
        val seg = 16f * u; val gap = 5f * u; val hgt = 3f * u
        val total = of * seg + (of - 1) * gap
        var x = cx - total / 2f
        for (i in 0 until of) {
            fill.color = if (i == at) accent else if (i < at) alpha(accent, 120) else alpha(lens, 60)
            c.drawRect(x, cy - hgt / 2f, x + seg, cy + hgt / 2f, fill)
            x += seg + gap
        }
    }

    private fun splitPills(foot: String) = foot.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }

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
        val front = RectF(x, cy - 4f * k, x + 16f * k, cy + 8f * k)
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
