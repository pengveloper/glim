package com.glim.plan

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Bundle
import android.widget.FrameLayout
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Serve
import com.glim.kit.Sketch
import com.glim.kit.SpotDraw

/**
 * 평면도 — 바닥 모서리를 보고 탭하면 방의 모양과 넓이가 나옵니다.
 *
 * 한 자리에 서서, 벽과 바닥이 만나는 모서리를 차례로 내려다보고 탭합니다. 거리를 재는 장치는 없습니다.
 * 눈높이와 고개를 숙인 각으로 셈합니다(눈높이 ÷ tan). 그래서 처음에 키를 한 번 맞춰 두어야 합니다.
 *
 *   탭            지금 보는 바닥의 점을 찍기 (첫 점 가까이 찍으면 닫힘)
 *   앞으로 쓸기    모양 닫기
 *   뒤로 쓸기      마지막 점 지우기
 *   길게          키 맞추기 · 직각 맞춤 · 휴대폰으로 보기 · 새로 재기
 *
 * 먼 모서리일수록 오차가 큽니다. 찍기 전에 아래 줄의 ± 값을 보세요. 가구에 가려 모서리가 안 보이면
 * 방 가운데쯤으로 자리를 잡고 처음부터 다시 재는 편이 낫습니다(자리를 옮기면 이어 잴 수 없습니다).
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var sketch: Sketch
    private lateinit var pen: SpotDraw
    private val keep by lazy { getSharedPreferences("plan", Context.MODE_PRIVATE) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var heightCm = 170
    private var points: List<Floor.P> = emptyList()
    private var closed = false
    private var yaw = 0.0
    private var pitch = 0.0
    private var yaw0 = Double.NaN
    private var setting = false
    private var flash = ""
    private var flashUntil = 0L
    private var lastDraw = 0L
    private var serve: Serve? = null
    private var k = 1f

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        k = resources.displayMetrics.density
        head = Head(this); pen = SpotDraw(k)
        heightCm = keep.getInt("height", 170)
        points = Floor.read(keep.getString("points", null))
        closed = keep.getBoolean("closed", false) && points.size >= 3
        // 켤 때마다 방위의 0 이 달라지므로, 닫지 않은 채 남은 점들은 이어 잴 수 없습니다.
        if (!closed) points = emptyList()
        setting = !keep.contains("height")
        sketch = Sketch(this) { c, w, h, _ -> if (!busy) render(c, w, h) }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        bare(true)
    }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            yaw = look.yaw; pitch = look.pitch
            if (t - lastDraw >= 40 && !busy) { lastDraw = t; sketch.invalidate() }
        }
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { serve?.stop(); super.onDestroy() }

    private fun eyeM() = Floor.eye(heightCm)
    private fun say(s: String) { flash = s; flashUntil = System.currentTimeMillis() + 3000; sketch.invalidate() }
    private fun store() { keep.edit().putString("points", Floor.write(points)).putBoolean("closed", closed).apply() }

    private fun here(): Floor.P? {
        if (yaw0.isNaN()) return Floor.point(eyeM(), 0.0, pitch, 0.0)
        return Floor.point(eyeM(), yaw, pitch, yaw0)
    }

    override fun tap() {
        if (setting) { setting = false; keep.edit().putInt("height", heightCm).apply(); say("눈높이 ${Floor.meters(eyeM())}"); return }
        if (closed) { points = emptyList(); closed = false; yaw0 = Double.NaN; store(); say("새로 잽니다. 첫 모서리를 보고 탭"); return }
        if (points.isEmpty()) yaw0 = yaw
        val p = here()
        if (p == null) { say("바닥을 더 내려다보세요. 너무 멀면 잴 수 없습니다"); return }
        if (Floor.closes(points, p)) { closed = true; store(); say("닫았습니다 · ${Floor.areaSay(Floor.area(points))}"); return }
        points = points + p
        store()
        if (points.size >= 2) say("벽 ${Floor.meters(Floor.dist(points[points.size - 2], p))}") else sketch.invalidate()
    }

    override fun next() {
        if (setting) { heightCm = (heightCm + 1).coerceAtMost(210); sketch.invalidate(); return }
        if (!closed && points.size >= 3) { closed = true; store(); say("닫았습니다 · ${Floor.areaSay(Floor.area(points))}") }
    }

    override fun prev() {
        if (setting) { heightCm = (heightCm - 1).coerceAtLeast(120); sketch.invalidate(); return }
        if (closed) { closed = false; store(); say("다시 열었습니다"); return }
        if (points.isNotEmpty()) { points = points.dropLast(1); if (points.isEmpty()) yaw0 = Double.NaN; store(); say("마지막 점을 지웠습니다") }
    }

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("키 맞추기 (지금 ${heightCm}cm)" to { setting = true; sketch.invalidate() })
        if (points.size >= 3) items.add("직각 맞춤 (네모난 방일 때)" to {
            val sq = Floor.square(if (closed) points + points.first() else points)
            val gap = Floor.gap(sq)
            if (closed && gap > 0.6) say("직각으로 보기에는 많이 어긋납니다 (${Floor.meters(gap)})")
            else { points = if (closed) sq.dropLast(1) else sq; store(); say(if (closed) "직각으로 맞췄습니다 · 어긋남 ${Floor.meters(gap)}" else "직각으로 맞췄습니다") }
        })
        if (points.size >= 2) items.add("휴대폰으로 보기" to { phone() })
        if (points.isNotEmpty()) items.add("새로 재기" to { points = emptyList(); closed = false; yaw0 = Double.NaN; store(); sketch.invalidate() })
        tools("평면도", head, items)
    }

    /** 같은 Wi-Fi 의 휴대폰에서 그림을 봅니다. 벽 길이와 넓이가 함께 나옵니다. */
    private fun phone() {
        val s = serve ?: Serve(8734, Serve.key()) { _ ->
            val walls = Floor.walls(points, closed).mapIndexed { i, m -> "<li>벽 ${i + 1}: ${Floor.meters(m)}</li>" }.joinToString("")
            val sum = if (closed) "<p><b>${Floor.areaSay(Floor.area(points))}</b> · 눈높이 ${Floor.meters(eyeM())}</p>" else "<p>아직 닫지 않았습니다.</p>"
            Serve.Reply(200, Serve.page("평면도", Floor.svg(points, closed) + sum + "<ol>$walls</ol><p>눈높이와 고개의 각으로 셈한 값입니다. 줄자를 대신하지는 못합니다.</p>"))
        }.also { serve = it; it.start() }
        val url = s.url()
        open(object : Modal {
            override fun draw() = paint("◆ 평면도 · 휴대폰으로 보기", if (url == null) "Wi-Fi 에 붙어 있지 않습니다" else "휴대폰에서 이 주소를 여세요",
                url ?: "안경과 휴대폰이 같은 Wi-Fi 여야 합니다", "탭: 닫기")
            override fun tap() { close() }
        })
    }

    // ---- 그리기 ----

    override fun draw() { sketch.invalidate() }

    private fun dp(v: Float) = v * k

    private fun render(c: Canvas, w: Float, h: Float) {
        if (setting) {
            pen.head(c, w, "평면도 · 처음 한 번")
            pen.label(c, "${heightCm}cm", w / 2, h / 2, 40f, LENS, bold = true)
            pen.foot(c, w, h, listOf("내 키에 맞추세요. 눈높이 ${Floor.meters(eyeM())}" to LENS, "쓸기: 1cm씩 · 탭: 정함" to DIM))
            return
        }
        val p = if (closed) null else here()
        val shown = if (p != null && !closed) points + p else points
        val top = dp(26f); val bottom = h - dp(52f)
        pen.head(c, w, "평면도 · 눈높이 ${Floor.meters(eyeM())}" + if (points.isNotEmpty()) " · 점 ${points.size}" else "")
        if (shown.isNotEmpty()) {
            val v = Floor.fit(shown, w.toDouble(), (bottom - top).toDouble(), dp(22f).toDouble())
            fun x(q: Floor.P) = Floor.sx(v, q).toFloat()
            fun y(q: Floor.P) = top + Floor.sy(v, q).toFloat()
            line.pathEffect = null; line.color = LENS; line.strokeWidth = dp(2.2f)
            for (i in 0 until points.size - 1) c.drawLine(x(points[i]), y(points[i]), x(points[i + 1]), y(points[i + 1]), line)
            if (closed) c.drawLine(x(points.last()), y(points.last()), x(points.first()), y(points.first()), line)
            // 지금 보는 점까지: 아직 정해지지 않은 벽
            if (p != null && points.isNotEmpty()) {
                line.color = DIM; line.strokeWidth = dp(1.4f); line.pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(5f)), 0f)
                c.drawLine(x(points.last()), y(points.last()), x(p), y(p), line)
                line.pathEffect = null
                pen.label(c, Floor.meters(Floor.dist(points.last(), p)), (x(points.last()) + x(p)) / 2, (y(points.last()) + y(p)) / 2 - dp(5f), 12f, HOT)
            }
            fill.color = LENS
            for (q in points) c.drawCircle(x(q), y(q), dp(3.2f), fill)
            if (points.isNotEmpty()) { line.color = HOT; line.strokeWidth = dp(1.4f); c.drawCircle(x(points.first()), y(points.first()), dp(7f), line) }
            if (p != null) { fill.color = HOT; c.drawCircle(x(p), y(p), dp(3.6f), fill) }
            // 서 있는 자리
            val me = Floor.P(0.0, 0.0)
            line.color = DIM; line.strokeWidth = dp(1.2f)
            c.drawCircle(x(me), y(me), dp(4f), line)
            if (closed) {
                val ws = Floor.walls(points, true)
                for (i in points.indices) {
                    val a = points[i]; val b = points[(i + 1) % points.size]
                    pen.label(c, Floor.meters(ws[i]), (x(a) + x(b)) / 2, (y(a) + y(b)) / 2 - dp(4f), 11f, LENS)
                }
            }
        }
        val now = System.currentTimeMillis()
        val rows = ArrayList<Pair<String, Int>>()
        when {
            now < flashUntil -> rows.add(flash to HOT)
            closed -> rows.add(Floor.areaSay(Floor.area(points)) to HOT)
            p == null -> rows.add((if (-pitch < Floor.MIN_DIP) "벽과 바닥이 만나는 모서리를 내려다보세요" else "너무 멉니다. 가까운 모서리부터") to LENS)
            else -> {
                val d = Floor.reach(eyeM(), pitch) ?: 0.0
                val e = Floor.error(eyeM(), pitch)
                rows.add("여기까지 ${Floor.meters(d)}  ±${(e * 100).toInt().coerceAtLeast(1)}cm" to if (e > 0.25) HOT else LENS)
            }
        }
        rows.add((if (closed) "탭: 새로 재기 · 뒤로 쓸기: 다시 열기 · 길게: 더"
                  else if (points.size >= 3) "탭: 찍기 · 앞으로: 닫기 · 뒤로: 지우기"
                  else "탭: 찍기 · 뒤로 쓸기: 지우기 · 길게: 더") to DIM)
        pen.foot(c, w, h, rows)
    }
}
