package com.glim.sky

import android.Manifest
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.widget.FrameLayout
import com.glim.kit.Aim
import com.glim.kit.Fits
import com.glim.kit.Fix
import com.glim.kit.Geo
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Sketch
import com.glim.kit.Sky
import com.glim.kit.Spot
import com.glim.kit.World
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 하늘 — 별자리와 해의 길이 실제 그 자리에 그려집니다.
 *
 * 글자가 아니라 그림입니다. 고개를 들면 별자리 선이 진짜 별 위에 겹치고, 고개를 돌리면
 * 선은 하늘에 붙은 채 흘러갑니다. 땅을 내려다보면 발밑 저편의 하늘이 보입니다 —
 * 밤에 해가 어디 가 있는지, 낮에 오리온이 어디 숨어 있는지.
 *
 *   처음 한 번   밝은 별이나 달을 가운데 동그라미에 넣고 탭 → 무엇인지 고르면 하늘이 맞춰집니다
 *   탭          이름표 켜고 끄기 · 찾던 것 그만 찾기
 *   쓸기        시간을 삼십 분씩 돌리기 (하늘이 돕니다)
 *   길게        찾기, 해 길, 다시 맞추기, 크기 맞추기
 *
 * 해는 맞추는 데 쓰지 않습니다. 똑바로 보면 안 됩니다.
 */
class MainActivity : LensActivity() {

    private enum class Mode { FIT, LOOK, SCALE }

    private val seoul = Geo.At(37.5665, 126.9780)
    private lateinit var head: Head
    private lateinit var spot: Spot
    private lateinit var sketch: Sketch
    private var data: Chart.Data? = null
    private var dome: Dome? = null
    private var aim = Aim.State()
    private var fit = World.Fit()
    private var fix: Fix? = null
    private var yaw = 0.0
    private var pitch = 0.0
    private var roll = 0.0
    private var mode = Mode.FIT
    private var shift = 0
    private var names = true
    private var path = true
    private var target: String? = null
    private var flash = ""
    private var flashUntil = 0L
    private var lastDraw = 0L
    private var k = 1f

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }
    private val shape = Path()
    private val box = RectF()

    private val at: Geo.At get() = fix?.at ?: seoul
    private fun now(): Long = System.currentTimeMillis() + shift * 60_000L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        k = resources.displayMetrics.density
        head = Head(this); spot = Spot(this)
        fit = Fits.load(this)
        fix = spot.saved()
        data = try { Chart.parse(assets.open("sky.txt").bufferedReader().use { it.readText() }, Sky.days(System.currentTimeMillis())) } catch (e: Exception) { null }
        sketch = Sketch(this) { c, w, h, _ -> if (!busy) render(c, w, h) }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        bare(true)
        build()
        every(15_000) { build() }
    }

    /** 하늘을 다시 셈합니다. 고개를 돌리는 동안에는 이것을 그대로 씁니다. */
    private fun build() {
        val d = data ?: return
        dome = Dome(d, at.lat, at.lon, now(), TimeZone.getDefault())
        sketch.invalidate()
    }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            yaw = look.yaw; pitch = look.pitch; roll = look.roll
            head.north?.let { aim = Aim.compass(aim, yaw, it, System.currentTimeMillis()) }
            // 나침반이 있거나 걸어서 방위를 알게 되면 맞추는 화면을 건너뜁니다.
            if (mode == Mode.FIT && Aim.heading(aim, yaw) != null) mode = Mode.LOOK
            if (t - lastDraw >= 33 && !busy) { lastDraw = t; sketch.invalidate() }
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION) {
            spot.start { f ->
                val moved = fix == null || Geo.meters(fix!!.at, f.at) > 20_000
                fix = f
                if (f.from != Fix.From.SAVED) aim = Aim.walked(aim, f.at, f.acc, yaw, f.ms)
                if (moved) build()
            }
        }
    }

    override fun onPause() { head.stop(); spot.stop(); super.onPause() }

    private fun say(what: String) { flash = what; flashUntil = System.currentTimeMillis() + 3500; sketch.invalidate() }

    // ---- 손짓 ----

    override fun tap() {
        val d = dome ?: return
        when (mode) {
            Mode.FIT -> {
                val seenYaw = yaw; val seenPitch = pitch
                val cands = Scope.fitCandidates(d, pitch + fit.pitch0)
                if (cands.isEmpty()) { say("이 높이에는 밝은 것이 없습니다"); return }
                choose("지금 동그라미 안에 있는 것은?", cands.map { t ->
                    "${t.name} · ${Dome.where(t.dir)}" to {
                        aim = Aim.point(aim, seenYaw, t.dir.az, System.currentTimeMillis())
                        fit = fit.copy(pitch0 = (t.dir.alt - seenPitch).coerceIn(-20.0, 20.0)); Fits.save(this, fit)
                        mode = Mode.LOOK; say("하늘을 맞췄습니다")
                    }
                })
            }
            Mode.LOOK -> { if (target != null) target = null else names = !names; sketch.invalidate() }
            Mode.SCALE -> { Fits.save(this, fit); mode = Mode.LOOK; say("크기를 맞췄습니다") }
        }
    }

    private fun step(by: Int) {
        when (mode) {
            Mode.SCALE -> { fit = fit.copy(fov = (fit.fov - by).coerceIn(12.0, 45.0)); sketch.invalidate() }
            Mode.LOOK -> { shift = (shift + by * 30).coerceIn(-24 * 60, 24 * 60); build() }
            Mode.FIT -> {}
        }
    }
    override fun next() = step(1)
    override fun prev() = step(-1)

    override fun back(): Boolean = when {
        target != null -> { target = null; sketch.invalidate(); true }
        shift != 0 -> { shift = 0; build(); true }
        mode == Mode.SCALE -> { fit = Fits.load(this); mode = Mode.LOOK; true }
        else -> false
    }

    override fun hold() {
        val d = dome
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (d != null && mode == Mode.LOOK) items.add("찾기…" to {
            choose("무엇을 찾을까요?", Scope.targets(d).map { t -> "${t.name} · ${Dome.where(t.dir)}" to { target = t.name; sketch.invalidate() } })
        })
        if (shift != 0) items.add("지금으로 (${Scope.shift(shift)})" to { shift = 0; build() })
        items.add("해가 지나는 길: ${if (path) "켜짐" else "꺼짐"}" to { path = !path; sketch.invalidate() })
        items.add("달·별로 다시 맞추기" to { mode = Mode.FIT; aim = Aim.State(); sketch.invalidate() })
        items.add("북쪽을 보고 맞추기 (지금 보는 쪽이 북쪽)" to { aim = Aim.point(aim, yaw, 0.0, System.currentTimeMillis()); mode = Mode.LOOK; say("지금 보는 쪽을 북쪽으로 잡았습니다") })
        items.add("눈높이 맞추기 (먼 데의 눈높이를 보는 중)" to { fit = fit.copy(pitch0 = (-pitch).coerceIn(-20.0, 20.0)); Fits.save(this, fit); say("눈높이를 맞췄습니다") })
        items.add("크기 맞추기" to { mode = Mode.SCALE; sketch.invalidate() })
        tools("하늘", head, items)
    }

    override fun draw() { sketch.invalidate() }

    // ---- 그리기 ----

    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
        text.textSize = sp(size); text.color = color; text.isFakeBoldText = bold; text.textAlign = align
        c.drawText(s, x, y, text)
    }

    private fun lines(c: Canvas, w: Float, top: Float, rows: List<String>, size: Float, color: Int) {
        var y = top
        for (r in rows) { label(c, r, w / 2, y, size, color); y += sp(size) * 1.45f }
    }

    private fun render(c: Canvas, w: Float, h: Float) {
        val d = dome
        if (d == null) { lines(c, w, h / 2, listOf("별 자료를 읽지 못했습니다"), 13f, HOT); return }
        val heading = Aim.heading(aim, yaw)
        if (mode == Mode.FIT || heading == null) { fitScreen(c, w, h, d); return }

        val eye = World.Eye(heading, pitch, roll, w, h, fit)
        val reach = eye.reach
        val m = w * 0.25f

        // 지평선. 그 아래는 땅 너머입니다.
        line.color = DIM; line.strokeWidth = 1.5f * k
        var az = 0
        while (az < 360) {
            val a = World.Dir(az.toDouble(), 0.0)
            if (eye.off(a) < reach + 8) {
                val p = eye.at(a); val q = eye.at(World.Dir(az + 3.0, 0.0))
                if (p != null && q != null) c.drawLine(p.x, p.y, q.x, q.y, line)
            }
            az += 3
        }
        for ((i, name) in listOf("북", "북동", "동", "남동", "남", "남서", "서", "북서").withIndex()) {
            val p = eye.at(World.Dir(i * 45.0, 0.0)) ?: continue
            if (!eye.inside(p, m)) continue
            c.drawLine(p.x, p.y - 5 * k, p.x, p.y + 5 * k, line)
            label(c, name, p.x, p.y - 9 * k, 11f, if (i % 2 == 0) LENS else DIM, i % 2 == 0)
        }

        // 해가 지나는 길: 점선과 정각 표시.
        if (path) {
            fill.color = LENS
            for (mark in d.sunPath) {
                if (eye.off(mark.dir) > reach) continue
                val p = eye.at(mark.dir) ?: continue
                if (mark.hour >= 0) {
                    c.drawCircle(p.x, p.y, 2.6f * k, fill)
                    label(c, "${mark.hour}시", p.x, p.y - 7 * k, 10f, DIM)
                } else c.drawCircle(p.x, p.y, 1.2f * k, fill)
            }
        }

        // 별자리 선.
        line.strokeWidth = 1.2f * k
        for (i in d.figures.indices) {
            if (eye.off(d.centers[i]) > reach + 38) continue
            line.color = DIM
            for (poly in d.figures[i]) {
                var prev = eye.at(poly[0])
                for (j in 1 until poly.size) {
                    val cur = eye.at(poly[j])
                    if (prev != null && cur != null && (eye.inside(prev, m) || eye.inside(cur, m))) c.drawLine(prev.x, prev.y, cur.x, cur.y, line)
                    prev = cur
                }
            }
            if (names) {
                val p = eye.at(d.centers[i])
                if (p != null && eye.inside(p) && (d.data.figures[i].rank <= 2 || eye.off(d.centers[i]) < 8))
                    label(c, d.data.figures[i].name, p.x, p.y, 10f, DIM)
            }
        }

        // 별. 땅 너머의 별은 흐리게.
        val stars = d.data.stars
        for (i in stars.indices) {
            val dir = d.stars[i]
            if (eye.off(dir) > reach) continue
            val p = eye.at(dir) ?: continue
            fill.color = if (dir.alt >= 0) LENS else DIM
            c.drawCircle(p.x, p.y, Scope.radius(stars[i].mag) * k * (if (dir.alt >= 0) 1f else 0.7f), fill)
            if (names && stars[i].mag <= 1.2 && stars[i].name.isNotEmpty() && dir.alt >= 0)
                label(c, stars[i].name.substringBefore('·'), p.x, p.y - 8 * k, 10f, DIM)
        }

        // 해, 달, 행성.
        for (b in d.bodies) {
            if (eye.off(b.dir) > reach + 3) continue
            val p = eye.at(b.dir) ?: continue
            val color = if (b.dir.alt >= 0) LENS else DIM
            line.color = color; fill.color = color; line.strokeWidth = 1.8f * k
            when (b.kind) {
                Dome.Kind.SUN -> {
                    c.drawCircle(p.x, p.y, 8 * k, line)
                    for (r in 0 until 8) {
                        val a = r * Math.PI / 4
                        c.drawLine(p.x + (11 * k * cos(a)).toFloat(), p.y + (11 * k * sin(a)).toFloat(), p.x + (15 * k * cos(a)).toFloat(), p.y + (15 * k * sin(a)).toFloat(), line)
                    }
                }
                Dome.Kind.MOON -> moon(c, eye, p, d)
                else -> { c.drawCircle(p.x, p.y, 5 * k, line); c.drawCircle(p.x, p.y, 2 * k, fill) }
            }
            label(c, b.name, p.x, p.y + 24 * k, 11f, color, true)
        }

        // 찾는 것: 화면 안이면 고리, 밖이면 가장자리의 화살표.
        val goal = target?.let { n -> d.things.firstOrNull { it.name == n } }
        var guide = ""
        if (goal != null) {
            guide = World.guide(eye.look, goal.dir)
            val e = eye.edge(goal.dir, 18 * k)
            line.color = HOT; line.strokeWidth = 2.2f * k; fill.color = HOT
            if (e == null) { eye.at(goal.dir)?.let { c.drawCircle(it.x, it.y, 18 * k, line) } }
            else {
                c.save(); c.translate(e.x, e.y); c.rotate(e.angle)
                shape.reset(); shape.moveTo(12 * k, 0f); shape.lineTo(-8 * k, -9 * k); shape.lineTo(-8 * k, 9 * k); shape.close()
                c.drawPath(shape, fill); c.restore()
                label(c, "${Math.round(eye.off(goal.dir))}°", (e.x + (w / 2 - e.x) * 0.16f), (e.y + (h / 2 - e.y) * 0.16f) + 4 * k, 11f, HOT, true)
            }
        }

        // 가운데 표시와 그 자리의 이름.
        line.color = DIM; line.strokeWidth = 1.2f * k
        val cx = w / 2; val cy = h / 2
        c.drawLine(cx - 9 * k, cy, cx - 4 * k, cy, line); c.drawLine(cx + 4 * k, cy, cx + 9 * k, cy, line)
        c.drawLine(cx, cy - 9 * k, cx, cy - 4 * k, line); c.drawLine(cx, cy + 4 * k, cx, cy + 9 * k, line)

        val nowMs = System.currentTimeMillis()
        val bottom = h - 12 * k
        when {
            mode == Mode.SCALE -> lines(c, w, bottom - sp(13f) * 1.5f, listOf("크기 맞추기 · 시야 ${Math.round(fit.fov)}°", "쓸어서 선을 별에 맞추고 탭"), 12f, HOT)
            nowMs < flashUntil -> label(c, flash, cx, bottom, 13f, HOT, true)
            goal != null -> { label(c, goal.name + " · " + guide, cx, bottom - sp(11f) * 1.5f, 14f, HOT, true); label(c, Dome.where(goal.dir) + " · 탭: 그만 찾기", cx, bottom, 10.5f, DIM) }
            else -> {
                val hit = Scope.pick(d, eye.look)
                if (hit != null) {
                    label(c, hit.name, cx, bottom - sp(11f) * 1.5f, 15f, LENS, true)
                    label(c, Lens.clip(listOf(hit.note, Dome.where(hit.dir)).filter { it.isNotEmpty() }.joinToString(" · "), 44), cx, bottom, 10.5f, DIM)
                } else label(c, "${Geo.compass(eye.look.az)}쪽 ${Math.round(eye.look.az)}° · 높이 ${Math.round(eye.look.alt)}°", cx, bottom, 10.5f, DIM)
            }
        }

        // 위쪽: 돌린 시간, 방위를 얼마나 믿을 수 있는지, 낮인지.
        val top = 16 * k
        if (shift != 0) label(c, clock(now()) + " (" + Scope.shift(shift) + ")", 10 * k, top, 11f, HOT, true, Paint.Align.LEFT)
        else d.dark().let { if (it.isNotEmpty()) label(c, it, 10 * k, top, 10f, DIM, false, Paint.Align.LEFT) }
        val trust = Aim.trust(aim, nowMs)
        if (trust != Aim.Trust.GOOD) label(c, Aim.say(trust), w - 10 * k, top, 10f, DIM, false, Paint.Align.RIGHT)
        if (fix == null) label(c, "서울 하늘", w - 10 * k, top + sp(10f) * 1.5f, 10f, DIM, false, Paint.Align.RIGHT)
    }

    /** 달의 모양. 해가 있는 쪽이 밝습니다. */
    private fun moon(c: Canvas, eye: World.Eye, p: World.P, d: Dome) {
        val r = 9 * k
        c.drawCircle(p.x, p.y, r, line)
        // 달에서 해 쪽으로 조금 간 점을 화면에 놓아 보면 밝은 쪽이 어디인지 나옵니다.
        val toward = World.arc(d.moon, d.sun, 2.0).getOrNull(1)?.let { eye.at(it) }
        val turn = if (toward == null) 0f else Math.toDegrees(atan2((toward.y - p.y).toDouble(), (toward.x - p.x).toDouble())).toFloat()
        val lit = d.moonLit
        val rx = (abs(1 - 2 * lit) * r).toFloat()
        c.save(); c.translate(p.x, p.y); c.rotate(turn)
        shape.reset()
        box.set(-r, -r, r, r); shape.addArc(box, -90f, 180f)
        box.set(-rx, -r, rx, r); shape.arcTo(box, 90f, if (lit >= 0.5) 180f else -180f)
        shape.close()
        c.drawPath(shape, fill)
        c.restore()
    }

    private fun fitScreen(c: Canvas, w: Float, h: Float, d: Dome) {
        val cx = w / 2; val cy = h / 2
        line.color = LENS; line.strokeWidth = 2f * k
        c.drawCircle(cx, cy, 22 * k, line)
        c.drawLine(cx - 34 * k, cy, cx - 26 * k, cy, line); c.drawLine(cx + 26 * k, cy, cx + 34 * k, cy, line)
        c.drawLine(cx, cy - 34 * k, cx, cy - 26 * k, line); c.drawLine(cx, cy + 26 * k, cx, cy + 34 * k, line)
        val day = d.sun.alt > -4
        lines(c, w, 22 * k, if (day) listOf("하늘 맞추기", "낮에는 별이 안 보입니다.", "두 번 톡 해서 '북쪽을 보고 맞추기' 를", "쓰거나, 조금 걸으면 맞춰집니다.")
            else listOf("하늘 맞추기", "달이나 밝은 별을", "동그라미 안에 넣고 탭"), 12.5f, LENS)
        val hint = Scope.brightest(d).joinToString(" · ") { "${it.name} ${Math.round(it.dir.alt)}°" }
        val nowMs = System.currentTimeMillis()
        if (nowMs < flashUntil) label(c, flash, cx, h - 34 * k, 12.5f, HOT, true)
        else if (!day && hint.isNotEmpty()) label(c, "지금 밝은 것(높이): $hint", cx, h - 34 * k, 10.5f, DIM)
        label(c, "지금 보는 높이 ${Math.round(pitch + fit.pitch0)}° · 길게: 다른 방법", cx, h - 14 * k, 10.5f, DIM)
    }

    private fun clock(ms: Long): String {
        val c = Calendar.getInstance(); c.timeInMillis = ms
        val hr = c.get(Calendar.HOUR_OF_DAY)
        return (if (hr < 12) "오전 " else "오후 ") + (if (hr % 12 == 0) 12 else hr % 12) + ":%02d".format(c.get(Calendar.MINUTE))
    }
}
