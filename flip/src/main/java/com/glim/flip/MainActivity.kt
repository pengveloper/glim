package com.glim.flip

import android.content.Context
import android.graphics.Canvas
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.widget.FrameLayout
import com.glim.kit.Fits
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Nod
import com.glim.kit.Serve
import com.glim.kit.Sketch
import com.glim.kit.SpotDraw
import com.glim.kit.Spots
import com.glim.kit.World
import java.net.HttpURLConnection
import java.net.URL

/**
 * 눈짓 스위치 — 보고 끄덕이면 켜집니다.
 *
 * 스탠드를 보면 렌즈에 "스탠드"가 뜨고, 끄덕이면 켜집니다. 손도 말도 쓰지 않습니다.
 * 안경이 하는 일은 그 자리에 붙여 둔 주소를 부르는 것뿐입니다. 홈 어시스턴트의 웹훅이나 스마트 플러그의
 * 주소처럼 이미 쓰고 있는 것을 휴대폰에서 넣어 두면 됩니다.
 *
 *   보고 끄덕임    그 스위치를 켜거나 끄기 (탭으로도)
 *   가로젓기       물리기
 *   길게          스위치 붙이기 · 기준 맞추기 · 휴대폰에서 넣기 · 떼기
 *
 * 나침반이 없는 안경에서는 켤 때마다 방위가 달라집니다. 그래서 켜면 먼저 아는 스위치 하나를 보고 탭해서
 * 기준을 맞춥니다. 붙인 자리는 그때 서 있던 곳에서 본 방향이라, 자리를 옮기면 가까운 물건은 어긋납니다.
 */
class MainActivity : LensActivity() {

    private enum class Mode { LOOK, PLACE, ALIGN }

    private lateinit var head: Head
    private lateinit var sketch: Sketch
    private lateinit var pen: SpotDraw
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("flip", Context.MODE_PRIVATE) }

    @Volatile private var list: List<Switches.One> = emptyList()
    @Volatile private var spots: List<Spots.One> = emptyList()
    private var fit = World.Fit()
    private var skew = Double.NaN
    private var mode = Mode.LOOK
    private var target = ""
    private var yaw = 0.0
    private var pitch = 0.0
    private var roll = 0.0
    private var focus: String? = null
    private var nod = Nod.Watch()
    private var glance = Spots.Glance()
    private var flash = ""
    private var flashUntil = 0L
    private var lastDraw = 0L
    private var sending = false
    private var serve: Serve? = null
    @Volatile private var pageMsg = ""
    private val serveKey by lazy { Serve.key() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); pen = SpotDraw(resources.displayMetrics.density)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (e: Exception) { null }
        fit = Fits.load(this)
        load()
        sketch = Sketch(this) { c, w, h, _ -> if (!busy) render(c, w, h) }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        bare(true)
        // 붙여 둔 것이 있으면 기준부터 맞춥니다.
        spots.firstOrNull()?.let { mode = Mode.ALIGN; target = it.id }
    }

    private fun load() {
        list = Switches.read(keep.getString("list", null))
        spots = Spots.read(keep.getString("spots", null)).filter { s -> list.any { it.id == s.id } }
    }
    private fun store() { keep.edit().putString("list", Switches.write(list)).putString("spots", Spots.write(spots)).apply() }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            yaw = look.yaw; pitch = look.pitch; roll = look.roll
            if (mode == Mode.LOOK && !busy && !skew.isNaN()) {
                val az = Spots.room(yaw, skew)
                focus = Spots.pick(spots, az, pitch + fit.pitch0, within = 7.0, held = focus)?.one?.id
                val fire = glance.feed(t, focus, nod.feed(t, look.yaw, look.pitch))
                if (fire != null) fire(fire)
            }
            if (t - lastDraw >= 40 && !busy) { lastDraw = t; sketch.invalidate() }
        }
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { serve?.stop(); tone?.release(); super.onDestroy() }

    private fun say(s: String) { flash = s; flashUntil = System.currentTimeMillis() + 3200; ui.post { sketch.invalidate() } }
    private fun beep(t: Int) { try { tone?.startTone(t, 120) } catch (e: Exception) {} }
    private fun name(id: String) = list.firstOrNull { it.id == id }?.name ?: "?"

    /** 그 스위치의 주소를 부릅니다. 받아 주었을 때만 켬·끔이 바뀝니다. */
    private fun fire(id: String, then: ((String) -> Unit)? = null) {
        val sw = list.firstOrNull { it.id == id } ?: return
        if (sending) return
        sending = true
        val shot = Switches.next(sw)
        beep(ToneGenerator.TONE_PROP_BEEP)
        say("${sw.name} · ${shot.verb}…")
        Thread({ com.glim.kit.Hud.Work.job {
            var status = 0
            try {
                val c = URL(shot.call.url).openConnection() as HttpURLConnection
                c.requestMethod = shot.call.method; c.connectTimeout = 5000; c.readTimeout = 7000
                if (shot.call.method == "POST") {
                    c.doOutput = true
                    val body = shot.call.body.toByteArray(Charsets.UTF_8)
                    if (shot.call.body.trimStart().startsWith("{")) c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body) }
                }
                status = c.responseCode
                c.disconnect()
            } catch (e: Exception) { status = 0 }
            ui.post {
                sending = false
                val (next, text) = Switches.after(sw, shot, status)
                list = list.map { if (it.id == id) next else it }
                store()
                beep(if (status in 200..299) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK)
                say(text); then?.invoke(text)
            }
        }}, "flip-send").start()
    }

    override fun tap() {
        val az = if (skew.isNaN()) yaw else Spots.room(yaw, skew)
        when (mode) {
            Mode.PLACE -> {
                if (skew.isNaN()) skew = 0.0
                spots = Spots.put(spots, Spots.One(target, Spots.room(yaw, skew), pitch + fit.pitch0, name(target)))
                store(); mode = Mode.LOOK; say("${name(target)} · 여기에 붙였습니다")
            }
            Mode.ALIGN -> {
                val s = spots.firstOrNull { it.id == target }
                if (s != null) { skew = Spots.skew(s, yaw); fit = fit.copy(pitch0 = (s.alt - pitch).coerceIn(-20.0, 20.0)); Fits.save(this, fit) }
                mode = Mode.LOOK; glance = Spots.Glance(); nod = Nod.Watch(); say("기준을 맞췄습니다")
            }
            Mode.LOOK -> Spots.pick(spots, az, pitch + fit.pitch0, within = 7.0, held = focus)?.let { fire(it.one.id) }
        }
    }

    override fun back(): Boolean = if (mode != Mode.LOOK && !skew.isNaN()) { mode = Mode.LOOK; sketch.invalidate(); true } else false

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (list.isNotEmpty()) items.add("스위치 붙이기 (그 물건을 보고 탭)" to {
            choose("무엇을 붙일까요?", list.map { s -> (s.name + if (spots.any { it.id == s.id }) " · 다시 붙이기" else "") to { target = s.id; mode = Mode.PLACE; sketch.invalidate() } })
        })
        if (spots.isNotEmpty()) items.add("기준 맞추기" to {
            choose("무엇을 보고 맞출까요?", spots.map { s -> name(s.id) to { target = s.id; mode = Mode.ALIGN; sketch.invalidate() } })
        })
        items.add("스위치 넣기 (휴대폰)" to { phone() })
        if (spots.isNotEmpty()) items.add("붙인 것 떼기" to {
            choose("무엇을 뗄까요?", spots.map { s -> name(s.id) to { spots = Spots.drop(spots, s.id); store(); sketch.invalidate() } })
        })
        tools("눈짓 스위치", head, items)
    }

    /** 같은 Wi-Fi 의 휴대폰에서 스위치를 넣고, 지우고, 시험합니다. */
    private fun phone() {
        val key = serveKey
        val s = serve ?: Serve(8735, key) { req ->
            val f = req.form
            when {
                req.method == "POST" && req.path == "/add" -> {
                    val (sw, why) = Switches.fromForm(f, Spots.id())
                    if (sw != null) { list = list + sw; ui.post { store(); sketch.invalidate() } }
                    pageMsg = if (sw != null) "${sw.name} 을(를) 넣었습니다. 안경에서 붙여 주세요." else why
                }
                req.method == "POST" && req.path == "/drop" -> {
                    val id = f["id"].orEmpty()
                    list = list.filter { it.id != id }; spots = Spots.drop(spots, id)
                    ui.post { store(); sketch.invalidate() }
                    pageMsg = "지웠습니다."
                }
                req.method == "POST" && req.path == "/fire" -> { val id = f["id"].orEmpty(); ui.post { fire(id) }; pageMsg = "불렀습니다. 결과는 안경에 뜹니다." }
            }
            Serve.Reply(200, Serve.page("눈짓 스위치", Switches.page(list, key, pageMsg))).also { pageMsg = "" }
        }.also { serve = it; it.start() }
        val url = s.url()
        open(object : Modal {
            override fun draw() = paint("◆ 눈짓 스위치 · 휴대폰에서 넣기", if (url == null) "Wi-Fi 에 붙어 있지 않습니다" else "휴대폰에서 이 주소를 여세요",
                url ?: "안경과 휴대폰이 같은 Wi-Fi 여야 합니다", "탭: 닫기")
            override fun tap() { close() }
        })
    }

    // ---- 그리기 ----

    override fun draw() { sketch.invalidate() }

    private fun render(c: Canvas, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        val rows = ArrayList<Pair<String, Int>>()
        if (list.isEmpty()) {
            pen.head(c, w, "눈짓 스위치")
            pen.label(c, "보고 끄덕이면 켜집니다", w / 2, h / 2 - 10f, 17f, LENS, bold = true)
            pen.foot(c, w, h, listOf("먼저 스위치의 주소를 넣어야 합니다" to LENS, "길게: 휴대폰에서 스위치 넣기" to DIM))
            return
        }
        if (mode != Mode.LOOK || skew.isNaN()) {
            pen.reticle(c, w, h, true)
            val what = name(target)
            when {
                mode == Mode.PLACE -> { pen.head(c, w, "눈짓 스위치 · 붙이기", HOT); rows.add("$what — 그 물건을 가운데에 두고 탭" to LENS); rows.add("뒤로 가기: 그만" to DIM) }
                mode == Mode.ALIGN -> { pen.head(c, w, "눈짓 스위치 · 기준 맞추기", HOT); rows.add("$what — 붙여 둔 그것을 보고 탭" to LENS); rows.add("켤 때마다 한 번 맞춥니다 · 길게: 다른 것으로" to DIM) }
                else -> { pen.head(c, w, "눈짓 스위치"); rows.add("길게: 스위치 붙이기" to LENS) }
            }
            pen.foot(c, w, h, rows)
            return
        }
        val eye = World.Eye(Spots.room(yaw, skew), pitch, roll, w, h, fit)
        val armed = glance.armed(android.os.SystemClock.elapsedRealtime())
        pen.spots(c, eye, spots, focus ?: armed) { name(it.id) }
        pen.reticle(c, w, h, focus != null)
        pen.head(c, w, "눈짓 스위치 · ${spots.size}개")
        val f = (focus ?: armed)?.let { id -> list.firstOrNull { it.id == id } }
        when {
            now < flashUntil -> rows.add(flash to HOT)
            f != null -> rows.add("${f.name} · 끄덕: ${Switches.next(f).verb}" to HOT)
            spots.isEmpty() -> rows.add("길게: 스위치 붙이기" to LENS)
            else -> rows.add("스위치를 보세요" to LENS)
        }
        rows.add((if (f != null) "가로젓기: 물리기 · 탭으로도 됩니다" else "길게: 붙이기 · 기준 맞추기 · 넣기") to DIM)
        pen.foot(c, w, h, rows)
    }
}
