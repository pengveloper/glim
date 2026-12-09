package com.glim.room

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.glim.kit.Hud
import kotlin.math.max
import kotlin.math.min

/**
 * 이음의 렌즈 화면. 모든 Glim 앱과 같은 HUD 모양말([Hud])로 직접 그립니다.
 *
 *   ┌ ⬡ 기본 대화 ////  ───╲____ ▮▮▮▮ │ 12:30 ┐
 *   │ READY                         ◎ 고리    │  처음 화면: 왼쪽 글, 오른쪽 원자로 고리
 *   │ 톡 하고 말하세요                          │
 *   │            ◎ (크게)                     │  듣기·생각: 고리가 가운데로, 글은 그 아래
 *   │ › 물음 · 답(쪽 레일)                     │  답: 왼쪽 레일로 몇 쪽인지
 *   └ ///─ [◉│말하기] [»│보고 묻기] [◎│메뉴] ─/// ┘  독: 손짓 표식 + 할 일
 *
 * 렌즈는 초록 한 색이고 검정은 비칩니다. 그래서 바탕은 칠하지 않고 밝기 네 단계로만 위계를 줍니다.
 * 손짓 확인 같은 잠깐 화면이 뜨면([busy]) 아무것도 그리지 않아 그 글자가 보이게 합니다.
 *
 * 긴 글은 [pages] 가 실제 글자 크기와 화면 높이로 재어 쪽을 나눕니다. 글자를 줄여 우겨넣지 않습니다.
 */
class Face(ctx: Context, private val busy: () -> Boolean) : View(ctx), Hud.Live {

    enum class Mode { IDLE, LISTEN, THINK, ALERT }

    /** 목록 한 줄. @param tone 0 보통, 1 좋음(✓), 2 문제(✗), 3 흐리게 */
    data class Item(val text: String, val right: String = "", val on: Boolean = false, val tone: Int = 0)

    /**
     * @param lead 제목 위의 작은 한 줄(내가 한 물음 같은 것).
     * @param flow 본문을 이 화면 너비로 감아 그립니다(답·글). 끄면 줄을 그대로 두고, 넘치면 줄입니다(점검 결과 같은 것).
     * @param list 본문 대신 고르는 목록.
     * @param at 지금 쪽(0부터), @param of 모두 몇 쪽(2 이상이면 왼쪽 레일로 보여 줍니다).
     * @param key 화면이 바뀌었는지 가리는 이름. 바뀌면 제목이 왼쪽에서부터 훑으며 나타납니다.
     * @param orb 원자로 고리를 그립니다. 듣기·생각이면 가운데 크게, 그 밖에는 오른쪽에.
     * @param kick 제목 위의 작은 영문 표지. 비우면 화면에 맞게 고릅니다.
     */
    /**
     * 연결 진행. @param steps 마디 이름, @param at 지금 마디(모두 끝났으면 steps.size), @param bad 막힌 마디(-1 이면 없음),
     * @param from·until 숫자가 살아 있는 동안(밀리초 시각, 0 이면 안 보임), @param retryAt 저절로 다시 해 보는 시각.
     */
    data class Link(val steps: List<String>, val at: Int, val bad: Int = -1, val from: Long = 0, val until: Long = 0, val retryAt: Long = 0) {
        val done get() = at >= steps.size && bad < 0
    }

    data class Scene(
        val head: String = "", val title: String = "", val body: String = "", val foot: String = "",
        val big: String = "", val hot: Boolean = false, val mode: Mode = Mode.IDLE, val narrow: Boolean = false,
        val lead: String = "", val flow: Boolean = false, val list: List<Item> = emptyList(),
        val at: Int = 0, val of: Int = 0, val key: String = "",
        val orb: Boolean = false, val kick: String = "", val link: Link? = null,
    )

    var scene = Scene()
        set(v) {
            val old = field
            val changed = v.key != old.key
            val now = System.currentTimeMillis()
            if (v.mode != old.mode) modeAt = now
            field = v
            if (changed) {
                // 같은 글의 쪽만 바뀌면 그 방향으로 미끄러지고, 새 화면이면 제목이 훑으며·본문이 위에서부터 나타납니다.
                val turn = v.of > 1 && v.of == old.of && v.at != old.at && base(v.key) == base(old.key)
                if (turn) { slideDir = if (v.at > old.at) 1 else -1; slideAt = now }
                else {
                    keyAt = now; printAt = now; listY = Float.NaN
                    if (isAttachedToWindow) { animate().cancel(); alpha = 0.4f; animate().alpha(1f).setDuration(150).start() }
                }
            }
            kick()
            invalidate()
        }

    private fun base(k: String) = k.trimEnd { it.isDigit() || it == '-' }
    private var modeAt = System.currentTimeMillis()
    private var slideAt = 0L
    private var slideDir = 0
    private var printAt = 0L
    private var listY = Float.NaN
    private var listFrom = -1

    /** 마이크 소리 크기 0..1 (듣는 중일 때). */
    var level = 0f
        set(v) { field = v; if (scene.mode == Mode.LISTEN) invalidate() }

    /** 글자 크기 배율(보통 1, 크게 1.2). */
    var scale = 1f
        set(v) { field = v.coerceIn(0.8f, 1.5f); cache = null; invalidate() }

    private fun g(a: Int) = Hud.g(a)

    private val techFace = Hud.tech(ctx)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val leadP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.sans }
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.bold }
    private val bodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.sans }
    private val itemP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.sans }
    private val bigP = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val dockP = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var wasBusy = false
    private val born = System.currentTimeMillis()
    private var keyAt = born

    private val tick = object : Runnable {
        override fun run() {
            Hud.Status.update(context)
            val b = busy()
            if (b != wasBusy) { wasBusy = b; invalidate() }
            val now = System.currentTimeMillis()
            val age = now - born
            val sweeping = age < 900 || (age % SWEEP_EVERY) < SWEEP_MS
            val s = scene
            val hero = s.orb && (s.mode == Mode.LISTEN || s.mode == Mode.THINK)
            val fast = sweeping || hero || s.mode == Mode.ALERT || (s.link?.done == true && now - keyAt < 1800) || now - keyAt < 450 || now - printAt < 450 ||
                now - slideAt < 260 || Hud.Touch.busy(now) || listMoving
            if (!b) invalidate()
            postDelayed(this, when { fast -> 33L; s.orb || s.link != null -> 66L; s.mode == Mode.LISTEN -> 66L; else -> 1000L })
        }
    }

    override fun kick() { removeCallbacks(tick); if (isAttachedToWindow) post(tick) }
    private var listMoving = false

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Hud.Status.update(context, force = true); Hud.Touch.watch(this); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); cache = null }

    // ---- 자리 재기 ----

    private val u get() = Hud.unit(width, height)
    private val pad get() = 26f * u
    private fun bodySize(s: Scene) = (if (s.orb) 19f else if (s.link != null) 18f else 22.5f) * u * scale
    private val bodyStep = 1.38f
    private fun leadH() = 28f * u * min(scale, 1.2f)
    private fun titleSize() = 26f * u * scale
    private fun bigSize(big: String) = (if (big.length <= 7) 62f else 44f) * u

    private fun dock(s: Scene) = Hud.dock(width.toFloat(), height.toFloat(), u, s.foot, scale, dockP)

    /** 본문이 들어갈 세로 자리 [위, 아래]. 쪽 나누기와 그리기가 같은 셈을 씁니다. */
    private fun bodyBox(s: Scene, titleH: Float): Pair<Float, Float> {
        var y = Hud.topH(u)
        if (s.link != null) y += Hud.chainH(u)
        if (kickFor(s).isNotEmpty()) y += 20f * u
        if (s.lead.isNotEmpty()) y += leadH()
        if (titleH > 0) y += titleH + 8f * u
        if (s.big.isNotEmpty()) y += bigSize(s.big) * 0.95f + 28f * u
        return y to dock(s).contentBottom
    }

    private fun kickFor(s: Scene): String = when {
        s.kick.isNotEmpty() -> s.kick
        s.orb && s.mode == Mode.IDLE -> "READY"
        s.orb && s.mode == Mode.ALERT -> "OFFLINE"
        s.link != null && s.link.bad >= 0 -> "LINK FAILED"
        else -> ""
    }

    private fun textRight(s: Scene): Float {
        val w = width.toFloat()
        return when {
            s.narrow -> w * 0.56f
            s.orb && (s.mode == Mode.IDLE || s.mode == Mode.ALERT) -> { val (cx, _, r) = sideCore(s); cx - r - 22f * u }
            else -> w - pad
        }
    }

    /** 처음 화면의 오른쪽 고리 [가운데 x, 가운데 y, 반지름]. */
    private fun sideCore(s: Scene): Triple<Float, Float, Float> {
        val top = Hud.topH(u); val bottom = dock(s).contentBottom
        val r = min(44f * u, (bottom - top) * 0.32f)
        return Triple(width - pad - r - 8f * u, top + r + 18f * u, r)
    }

    private var cache: Triple<String, String, List<String>>? = null

    /**
     * 긴 글을 이 화면에 맞는 쪽으로 나눕니다. [like] 는 그 글을 띄울 화면(물음 줄·단추가 있는지)입니다.
     * 아직 화면 크기를 모르면 null 을 돌려줍니다(그때는 부르는 쪽이 글자 수로 나눕니다).
     */
    fun pages(text: String, like: Scene): List<String>? {
        if (width <= 0 || height <= 0) return null
        val sig = "${width}x$height|$scale|${like.lead.isNotEmpty()}|${like.title}|${like.foot}|${like.orb}"
        cache?.let { if (it.first == text && it.second == sig) return it.third }
        val textW = (textRight(like) - pad).toInt().coerceAtLeast(10)
        titleP.textSize = titleSize()
        val titleH = if (like.title.isEmpty()) 0f else layout(like.title, titleP, textW, 2, 1.18f).height.toFloat()
        val (top, bottom) = bodyBox(like.copy(of = 2), titleH)
        bodyP.textSize = bodySize(like)
        val lay = flowLayout(like.copy(of = 2), text, textW)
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

    @Suppress("UNUSED_PARAMETER")
    private fun flowLayout(s: Scene, text: String, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, bodyP, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, bodyStep).setIncludePad(false).build()

    // ---- 그리기 ----

    override fun onDraw(c: Canvas) {
        if (busy()) return
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val u = u; val pad = pad
        val s = scene
        val now = System.currentTimeMillis()
        val t = (now % 3_600_000L) / 1000f
        val age = (now - born).toFloat()
        val boot = Hud.ease(age / 600f)
        val phase = (now % SWEEP_EVERY).toFloat()
        val scan = if (age < 800) age / 800f else if (phase < SWEEP_MS) phase / SWEEP_MS else -1f
        val alert = s.mode == Mode.ALERT
        val hero = s.orb && (s.mode == Mode.LISTEN || s.mode == Mode.THINK)

        Hud.frameTop(c, w, h, u, s.head, alert, working = s.mode == Mode.THINK, t = t, boot = boot, scan = scan,
            p = p, tp = tp, techFace = techFace, live = if (s.mode == Mode.LISTEN && !s.orb) level else -1f)
        val d = dock(s)
        Hud.drawDock(c, w, u, d, alert, t, Hud.ease((age - 150f) / 500f), p, dockP)
        val top = Hud.topH(u)
        val bottom = d.contentBottom
        Hud.rails(c, w, u, top, bottom, p)

        if (hero) { heroScreen(c, s, top, bottom, t); return }

        // 쪽 넘김: 글이 넘긴 방향에서 미끄러져 들어옵니다.
        val sl = (now - slideAt) / 220f
        val sliding = sl in 0f..1f && slideDir != 0
        if (sliding) {
            val e = Hud.ease(sl)
            c.saveLayerAlpha(0f, top, w, bottom + 4f * u, (90 + 165 * e).toInt())
            c.translate(slideDir * (1f - e) * 30f * u, 0f)
        }
        content(c, s, w, u, pad, top, bottom, t, now)
        if (sliding) c.restore()
    }

    private fun content(c: Canvas, s: Scene, w: Float, u: Float, pad: Float, top: Float, bottom: Float, t: Float, now: Long) {
        val link = s.link
        if (link != null && link.done) { linked(c, s, link, w, u, pad, top, bottom, t, now); return }

        var y = top
        var right = textRight(s)
        if (s.orb) { val (cx, cy, r) = sideCore(s); Hud.core(c, cx, cy, r, u, Hud.CoreMode.IDLE, t, 0f, p) }

        // 쪽 레일과 쪽 번호
        if (s.of > 1 && s.flow) {
            Hud.rail(c, pad - 12f * u, top + 2f * u, bottom, u, s.at, s.of, p)
            tp.clearShadowLayer(); tp.typeface = techFace; tp.textSize = 13f * u; tp.color = g(Hud.L2 + 40)
            val pg = "%02d / %02d".format(s.at + 1, s.of)
            val pw = tp.measureText(pg)
            c.drawText(pg, w - pad - pw, y + 15f * u, tp)
            if (s.lead.isNotEmpty()) right = min(right, w - pad - pw - 12f * u)
        }
        val textW = (right - pad).toInt().coerceAtLeast(10)

        // 연결 단계 사슬
        if (link != null) { Hud.chain(c, pad - 10f * u, right + 10f * u, y, link.steps, link.at, link.bad, u, t, p, tp); y += Hud.chainH(u) }

        val k = kickFor(s)
        if (k.isNotEmpty()) { Hud.kicker(c, pad, y + 11f * u, k, u, false, tp, techFace); y += 20f * u }

        // ── 물음 줄(작게)
        if (s.lead.isNotEmpty()) {
            leadP.textSize = 17f * u * min(scale, 1.2f); leadP.color = g(Hud.L2 + 30)
            c.drawText(TextUtils.ellipsize("› " + s.lead, leadP, textW.toFloat(), TextUtils.TruncateAt.END).toString(), pad, y + 16f * u, leadP)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = g(Hud.L1)
            c.drawLine(pad, y + 22f * u, pad + min(textW.toFloat(), 120f * u), y + 22f * u, p)
            y += leadH()
        }

        // ── 제목: 화면이 바뀌면 왼쪽부터 훑으며 나타납니다
        var titleH = 0f
        if (s.title.isNotEmpty()) {
            titleP.textSize = titleSize(); titleP.color = g(Hud.L4)
            titleP.setShadowLayer(9f * u, 0f, 0f, g(120))
            val lay = layout(s.title, titleP, textW, 2, 1.18f)
            val reveal = Hud.ease((now - keyAt) / 280f)
            c.save(); c.clipRect(0f, y, pad + textW * reveal + 2f * u, y + lay.height + 4f * u)
            c.translate(pad, y); lay.draw(c); c.restore()
            if (reveal < 1f) {
                p.style = Paint.Style.FILL; p.color = g(Hud.L4); Hud.glow(p, 8f * u)
                val ex = pad + textW * reveal
                c.drawRect(ex, y, ex + 2f * u, y + lay.height, p); Hud.noGlow(p)
            }
            titleH = lay.height.toFloat()
            y += titleH + 8f * u
        }

        // ── 큰 숫자(짝짓기)
        if (s.big.isNotEmpty()) {
            bigP.typeface = techFace; bigP.textSize = bigSize(s.big); bigP.letterSpacing = 0.06f; bigP.color = g(Hud.L4)
            bigP.setShadowLayer(12f * u, 0f, 0f, g(160))
            val bw = bigP.measureText(s.big)
            val bx = pad + (right - pad - bw) / 2f
            val by = y + bigP.textSize * 0.95f
            c.drawText(s.big, bx, by, bigP)
            Hud.corners(c, RectF(bx - 14f * u, y + 4f * u, bx + bw + 8f * u, by + 12f * u), 10f * u, u, g(Hud.L2 + 40), p)
            y = by + 26f * u
            // 숫자가 살아 있는 시간: 줄어드는 막대와 남은 시간
            if (link != null && link.until > link.from && link.from > 0) {
                val left = ((link.until - now) / (link.until - link.from).toFloat()).coerceIn(0f, 1f)
                val bl = bx - 14f * u; val br = bx + bw + 8f * u; val byy = y - 8f * u
                p.style = Paint.Style.FILL; p.color = g(Hud.L1); c.drawRect(bl, byy, br, byy + 2f * u, p)
                p.color = g(if (left < 0.2f) Hud.L4 else Hud.L3); c.drawRect(bl, byy, bl + (br - bl) * left, byy + 2f * u, p)
                val sec = ((link.until - now) / 1000L).coerceAtLeast(0L)
                tp.clearShadowLayer(); tp.typeface = techFace; tp.textSize = 12f * u; tp.color = g(Hud.L2 + 40)
                val lt = "%d:%02d".format(sec / 60, sec % 60)
                c.drawText(lt, br - tp.measureText(lt), byy + 14f * u, tp)
                y += 10f * u
            }
        }

        when {
            s.list.isNotEmpty() -> list(c, s.list, pad + 14f * u, y, textW - 28f * u, bottom, u)
            s.body.isNotEmpty() && s.flow -> {
                bodyP.textSize = bodySize(s)
                bodyP.color = when { s.orb -> g(Hud.L2 + 50); s.title.isEmpty() && s.lead.isEmpty() -> g(Hud.L4); else -> g(Hud.L3) }
                val lay = flowLayout(s, s.body, textW)
                // 새 글은 위에서부터 인쇄되듯 나타납니다(빛나는 선이 내려가며).
                val pr = Hud.ease((now - printAt) / 380f)
                val shown = y + (bottom + 4f * u - y) * pr
                if (pr < 1f) {
                    p.style = Paint.Style.FILL; p.color = g(Hud.L3); Hud.glow(p, 7f * u)
                    c.drawRect(pad - 4f * u, shown - 1f * u, pad + textW, shown + 1f * u, p); Hud.noGlow(p)
                }
                c.save(); c.clipRect(0f, y, w, min(shown, bottom + 4f * u)); c.translate(pad, y)
                // "◆ JASYNQ …" 처럼 표지로 시작하는 줄은 밝게
                if (s.body.startsWith("◆")) {
                    val end = lay.getLineEnd(0)
                    lay.draw(c)
                    c.save(); c.clipRect(0f, 0f, w, lay.getLineBottom(0).toFloat()); bodyP.color = g(Hud.L4)
                    flowLayout(s, s.body.substring(0, end), textW).draw(c); c.restore()
                } else lay.draw(c)
                c.restore()
            }
            s.body.isNotEmpty() -> lines(c, s, pad, y, textW, bottom - if (link != null && link.retryAt > now) 22f * u else 0f, u)
        }
        // 저절로 다시 해 보기까지 남은 초
        if (link != null && link.retryAt > now) {
            val sec = ((link.retryAt - now + 999) / 1000L)
            val by = bottom - 6f * u
            tp.clearShadowLayer(); tp.typeface = Hud.sans; tp.textSize = 14f * u; tp.color = g(Hud.L2 + 50)
            c.drawText("${sec}초 뒤 저절로 다시 해 봅니다", pad, by - 6f * u, tp)
            val span = min(textW.toFloat(), 220f * u)
            val k2 = ((link.retryAt - now) / 15000f).coerceIn(0f, 1f)
            p.style = Paint.Style.FILL; p.color = g(Hud.L1); c.drawRect(pad, by, pad + span, by + 2f * u, p)
            p.color = g(Hud.L3); c.drawRect(pad, by, pad + span * k2, by + 2f * u, p)
        }
    }

    /** 이어짐: 사슬이 모두 차고, 가운데에서 고리가 퍼지며 ✓ 이 그려집니다. */
    private fun linked(c: Canvas, s: Scene, link: Link, w: Float, u: Float, pad: Float, top: Float, bottom: Float, t: Float, now: Long) {
        var y = top
        Hud.chain(c, pad - 10f * u, w - pad + 10f * u, y, link.steps, link.at, -1, u, t, p, tp)
        y += Hud.chainH(u)
        val tw = (w - 2 * pad).toInt()
        titleP.textSize = 26f * u * scale; titleP.color = g(Hud.L4); titleP.setShadowLayer(9f * u, 0f, 0f, g(120))
        bodyP.textSize = 17f * u * scale; bodyP.color = g(Hud.L2 + 60)
        val tl = layoutCenter(s.title, titleP, tw, 1, 1.1f)
        val bl = if (s.body.isNotEmpty()) layoutCenter(s.body, bodyP, tw, 2, 1.3f) else null
        val textH = 18f * u + tl.height + (bl?.height ?: 0)
        val room = bottom - y
        val r = ((room - textH - 24f * u) / 2.5f).coerceIn(24f * u, 48f * u)
        val cy = y + 8f * u + r * 1.25f
        Hud.success(c, w / 2f, cy, r, u, (now - keyAt).toFloat(), t, p)
        var ty = cy + r * 1.25f + 8f * u
        Hud.kicker(c, w / 2f, ty + 6f * u, s.kick.ifEmpty { "LINK ESTABLISHED" }, u, true, tp, techFace)
        ty += 14f * u
        c.save(); c.translate(pad, ty); tl.draw(c); c.restore(); ty += tl.height
        if (bl != null) { c.save(); c.translate(pad, ty); bl.draw(c); c.restore() }
    }

    /** 듣기·생각: 고리를 가운데 크게, 그 아래 표지와 글. 남는 높이로 고리 크기를 정합니다. */
    private fun heroScreen(c: Canvas, s: Scene, top: Float, bottom: Float, t: Float) {
        val u = u; val pad = pad; val w = width.toFloat()
        val tw = (w - 2 * pad).toInt()
        val listen = s.mode == Mode.LISTEN
        titleP.textSize = 26f * u * scale; titleP.color = g(Hud.L4); titleP.setShadowLayer(9f * u, 0f, 0f, g(120))
        bodyP.textSize = 18f * u * scale
        val tl = if (s.title.isNotEmpty()) layoutCenter(s.title, titleP, tw, 2, 1.15f) else null
        val bodyLines = if (s.lead.isNotEmpty()) 1 else 2
        val bl = if (s.body.isNotEmpty()) layoutCenter(s.body, bodyP, tw, bodyLines, 1.3f) else null
        val textH = 18f * u + (tl?.height ?: 0) + (if (s.lead.isNotEmpty()) bodyP.textSize * 1.35f else 0f) + (bl?.height ?: 0)
        val room = bottom - top
        val kk = if (listen) 3.02f else 2f
        val ex = (if (listen) 28f else 26f) * u
        val r = ((room - textH - ex - 8f * u) / kk).coerceIn(28f * u, 58f * u)
        val gh = r * kk + ex + textH
        val y0 = top + max(0f, (room - gh) / 2f)
        val cy = y0 + (r * kk + ex) / 2f
        val cm = if (listen) Hud.CoreMode.LISTEN else Hud.CoreMode.THINK
        Hud.core(c, w / 2f, cy, r, u, cm, t, level, p)
        Hud.readouts(c, w / 2f, cy, r, u, cm, (System.currentTimeMillis() - modeAt) / 1000f, level, t, p, tp, techFace)
        var y = y0 + r * kk + ex
        Hud.kicker(c, w / 2f, y + 6f * u, s.kick.ifEmpty { if (listen) "LISTENING" else "THINKING" }, u, true, tp, techFace)
        y += 16f * u
        if (tl != null) { c.save(); c.translate(pad, y); tl.draw(c); c.restore(); y += tl.height }
        if (s.lead.isNotEmpty()) {
            bodyP.color = g(Hud.L2 + 40)
            val q = TextUtils.ellipsize("“" + s.lead + "”", bodyP, tw.toFloat(), TextUtils.TruncateAt.END).toString()
            c.drawText(q, w / 2f - bodyP.measureText(q) / 2f, y + bodyP.textSize * 0.95f, bodyP)
            y += bodyP.textSize * 1.35f
        }
        if (bl != null) { bodyP.color = g(Hud.L2 + 60); c.save(); c.translate(pad, y); layoutCenter(s.body, bodyP, tw, bodyLines, 1.3f).draw(c); c.restore() }
    }

    /** 줄을 그대로 그립니다. 가장 긴 줄이 들어가고 모든 줄이 자리에 들게 크기를 맞춥니다. */
    private fun lines(c: Canvas, s: Scene, x: Float, top: Float, textW: Int, bottom: Float, u: Float) {
        val ls = s.body.split('\n')
        var size = 20f * u * scale
        bodyP.textSize = size; bodyP.typeface = Hud.sans
        val widest = ls.maxOf { bodyP.measureText(it) }
        if (widest > textW) { size *= textW / widest; bodyP.textSize = size }
        val room = bottom - top
        if (ls.size * size * 1.45f > room && room > 0) { size *= room / (ls.size * size * 1.45f); bodyP.textSize = size }
        val st = bodyP.textSize * 1.45f
        var by = top + bodyP.textSize
        for (l in ls) {
            if (by > bottom + 2f * u) break
            bodyP.typeface = if (l.startsWith("✗") || l.startsWith("▸")) Hud.medium else Hud.sans
            bodyP.color = when {
                l.startsWith("✗") || l.startsWith("▸") -> g(Hud.L4)
                l.startsWith("·") -> g(Hud.L2 + 20)
                s.title.isEmpty() && !l.startsWith("✓") -> g(Hud.L4)
                else -> g(Hud.L3)
            }
            c.drawText(l, x, by, bodyP)
            by += st
        }
        bodyP.typeface = Hud.sans
    }

    /** 고르는 목록: 번호, 고른 줄은 빛나는 띠와 ▶, 많으면 오른쪽 스크롤 레일. 고른 줄이 늘 보이게 창을 옮깁니다. */
    private fun list(c: Canvas, items: List<Item>, x: Float, top: Float, width: Float, bottom: Float, u: Float) {
        itemP.textSize = 21f * u * scale
        val ts = itemP.textSize
        val rowH = ts * 1.72f
        val fit = ((bottom - top) / rowH).toInt().coerceAtLeast(1)
        val sel = items.indexOfFirst { it.on }.coerceAtLeast(0)
        val from = (sel - fit / 2).coerceIn(0, (items.size - fit).coerceAtLeast(0))
        var y = top
        tp.clearShadowLayer()
        // 고른 줄의 띠는 옮길 때 미끄러져 따라갑니다(창이 넘어가면 바로).
        val target = top + (sel - from) * rowH
        listY = if (listY.isNaN() || from != listFrom) target else listY + (target - listY) * 0.4f
        listFrom = from
        listMoving = kotlin.math.abs(listY - target) > 0.5f
        if (items.getOrNull(sel)?.on == true) Hud.band(c, RectF(x - 4f * u, listY + 3f * u, x + width, listY + rowH - 3f * u), u, p)
        for (i in from until min(items.size, from + fit)) {
            val it = items[i]
            val cy = y + rowH / 2f
            tp.typeface = techFace; tp.textSize = ts * 0.72f; tp.color = g(if (it.on) Hud.L4 else Hud.L2)
            c.drawText("%02d".format(i + 1), x + 6f * u, cy + ts * 0.26f, tp)
            val nx = x + 6f * u + tp.measureText("00") + 8f * u
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = g(if (it.on) Hud.L2 + 40 else Hud.L1)
            c.drawLine(nx, cy - ts * 0.42f, nx, cy + ts * 0.42f, p)
            var rw = 0f
            if (it.right.isNotEmpty()) {
                tp.typeface = Hud.sans; tp.textSize = ts * 0.78f; tp.color = g(if (it.on) Hud.L3 else Hud.L2 + 10)
                rw = min(tp.measureText(it.right), width * 0.42f)
                val rt = TextUtils.ellipsize(it.right, tp, rw, TextUtils.TruncateAt.END).toString()
                c.drawText(rt, x + width - 10f * u - rw, cy + ts * 0.3f, tp)
                rw += 16f * u
            }
            itemP.typeface = if (it.on) Hud.medium else Hud.sans
            itemP.color = g(when { it.tone == 2 || it.on -> Hud.L4; it.tone == 3 -> Hud.L2; else -> Hud.L3 - 25 })
            val label = TextUtils.ellipsize((if (it.tone == 2) "! " else "") + it.text, itemP, max(10f, width - (nx - x) - rw - 16f * u), TextUtils.TruncateAt.END).toString()
            c.drawText(label, nx + 9f * u, cy + ts * 0.36f, itemP)
            y += rowH
        }
        // 더 있으면 오른쪽 스크롤 레일
        if (items.size > fit) {
            val rx = x + width + 8f * u
            val span = fit * rowH - 8f * u
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, u); p.color = g(Hud.L1)
            c.drawLine(rx, top + 4f * u, rx, top + 4f * u + span, p)
            p.style = Paint.Style.FILL
            for (k in 0..8) c.drawRect(rx + 3f * u, top + 4f * u + span * k / 8f, rx + 6f * u, top + 4f * u + span * k / 8f + max(1f, 0.8f * u), p)
            val th = max(14f * u, span * fit / items.size)
            val ty = top + 4f * u + (span - th) * (from / max(1f, (items.size - fit).toFloat()))
            p.color = g(Hud.L3); c.drawRect(rx - 1.5f * u, ty, rx + 1.5f * u, ty + th, p)
        }
    }

    private fun layout(text: String, p: TextPaint, width: Int, maxLines: Int, spacing: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, spacing)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

    private fun layoutCenter(text: String, p: TextPaint, width: Int, maxLines: Int, spacing: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, spacing)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

    companion object {
        private const val SWEEP_EVERY = 8000L
        private const val SWEEP_MS = 1000L
    }
}
