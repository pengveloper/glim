package com.glim.stick

import android.Manifest
import android.content.Context
import android.graphics.Canvas
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import android.widget.FrameLayout
import com.glim.kit.Ears
import com.glim.kit.Fits
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Nod
import com.glim.kit.Sketch
import com.glim.kit.SpotDraw
import com.glim.kit.Spots
import com.glim.kit.World

/**
 * 붙임쪽지 — 보는 곳에 말을 붙여 둡니다.
 *
 * 현관을 보고 "우산 챙기기". 다음에 그쪽을 보면 그 자리에 쪽지가 떠 있습니다. 냉장고에는 "우유 사기",
 * 책상에는 "세금 신고 금요일까지". 종이도 화면도 없이, 볼 때만 보입니다.
 *
 *   탭            지금 보는 곳에 쪽지 붙이기 (말로. 받아 적기가 없으면 고르기)
 *   보고 끄덕임    그 쪽지 떼기 (다 한 일)
 *   길게          기준 맞추기 · 곳 바꾸기 · 모두 떼기
 *
 * 쪽지는 안경에만 있습니다. 나침반이 없는 안경에서는 켤 때마다 방위가 달라져서, 켜면 먼저 가장 오래된
 * 쪽지를 붙였던 곳을 보고 탭해 기준을 맞춥니다. 붙인 자리는 그때 서 있던 곳에서 본 방향입니다.
 */
class MainActivity : LensActivity() {

    private enum class Mode { LOOK, HEAR, ALIGN }

    private lateinit var head: Head
    private lateinit var ears: Ears
    private lateinit var sketch: Sketch
    private lateinit var pen: SpotDraw
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("stick", Context.MODE_PRIVATE) }

    private var places: List<String> = emptyList()
    private var place = "거실"
    private var notes: List<Spots.One> = emptyList()
    private var fit = World.Fit()
    private var skew = Double.NaN
    private var mode = Mode.LOOK
    private var yaw = 0.0
    private var pitch = 0.0
    private var roll = 0.0
    private var focus: String? = null
    private var nod = Nod.Watch()
    private var glance = Spots.Glance(coolMs = 1500)
    private var pendAz = 0.0
    private var pendAlt = 0.0
    private var hearing = ""
    private var flash = ""
    private var flashUntil = 0L
    private var lastDraw = 0L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); ears = Ears(this); pen = SpotDraw(resources.displayMetrics.density)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (e: Exception) { null }
        fit = Fits.load(this)
        places = Notes.places(keep.getString("places", null))
        enter(keep.getString("place", null)?.takeIf { it in places } ?: places.first())
        sketch = Sketch(this) { c, w, h, _ -> if (!busy) render(c, w, h) }
        canvas.addView(sketch, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        bare(true)
    }

    /** 곳을 바꿉니다. 곳마다 쪽지와 기준이 따로입니다. */
    private fun enter(name: String) {
        place = name
        if (name !in places) places = places + name
        notes = Spots.read(keep.getString(Notes.placeKey(name), null))
        keep.edit().putString("places", places.joinToString("\n")).putString("place", name).apply()
        skew = Double.NaN; focus = null; glance = Spots.Glance(coolMs = 1500)
        mode = if (notes.isEmpty()) Mode.LOOK else Mode.ALIGN
    }

    private fun store() { keep.edit().putString(Notes.placeKey(place), Spots.write(notes)).apply() }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            yaw = look.yaw; pitch = look.pitch; roll = look.roll
            if (mode == Mode.LOOK && !busy && !skew.isNaN()) {
                focus = Spots.pick(notes, Spots.room(yaw, skew), pitch + fit.pitch0, within = 7.0, held = focus)?.one?.id
                val done = glance.feed(t, focus, nod.feed(t, look.yaw, look.pitch))
                if (done != null) peel(done)
            }
            if (t - lastDraw >= 40 && !busy) { lastDraw = t; sketch.invalidate() }
        }
    }

    override fun onPause() { head.stop(); ears.stop(); if (mode == Mode.HEAR) mode = Mode.LOOK; super.onPause() }
    override fun onDestroy() { tone?.release(); super.onDestroy() }

    private fun say(s: String) { flash = s; flashUntil = System.currentTimeMillis() + 3000; sketch.invalidate() }
    private fun beep(t: Int) { try { tone?.startTone(t, 120) } catch (e: Exception) {} }

    private fun peel(id: String) {
        val n = notes.firstOrNull { it.id == id } ?: return
        notes = Spots.drop(notes, id); store(); focus = null
        beep(ToneGenerator.TONE_PROP_ACK)
        say("뗐습니다 · ${Lens.clip(n.text, 20)}")
    }

    private fun stickHere(text: String) {
        val t = Notes.tidy(text)
        mode = Mode.LOOK
        if (t.isEmpty()) { say("들린 말이 없어 붙이지 않았습니다"); return }
        if (skew.isNaN()) skew = 0.0
        val (az, alt) = Notes.place(notes, pendAz, pendAlt)
        notes = Notes.add(notes, Notes.make(az, alt, t, System.currentTimeMillis()))
        store(); beep(ToneGenerator.TONE_PROP_BEEP)
        say("붙였습니다 · ${Lens.clip(t, 20)}")
    }

    override fun tap() {
        when (mode) {
            Mode.ALIGN -> {
                val a = Notes.anchor(notes)
                if (a != null) { skew = Spots.skew(a, yaw); fit = fit.copy(pitch0 = (a.alt - pitch).coerceIn(-20.0, 20.0)); Fits.save(this, fit) }
                mode = Mode.LOOK; nod = Nod.Watch(); say("기준을 맞췄습니다")
            }
            Mode.HEAR -> { ears.stop(); stickHere(hearing) }
            Mode.LOOK -> {
                // 붙일 자리는 탭한 순간에 보던 곳입니다. 말하는 동안 고개가 움직여도 됩니다.
                pendAz = Spots.room(yaw, if (skew.isNaN()) 0.0 else skew); pendAlt = pitch + fit.pitch0
                need(Manifest.permission.RECORD_AUDIO) { ok ->
                    if (!ok || !ears.available) { choose("무엇을 붙일까요?", Notes.QUICK.map { q -> q to { stickHere(q) } }); return@need }
                    mode = Mode.HEAR; hearing = ""; sketch.invalidate()
                    ears.once("ko-KR", object : Ears.To {
                        override fun hearing(said: String) { hearing = said; sketch.invalidate() }
                        override fun heard(said: String) { if (mode == Mode.HEAR) stickHere(said) }
                        override fun failed(reason: String) { if (mode == Mode.HEAR) { mode = Mode.LOOK; say("잘 듣지 못했습니다. 탭해서 다시") } }
                    })
                }
            }
        }
    }

    override fun back(): Boolean = when (mode) {
        Mode.HEAR -> { ears.stop(); mode = Mode.LOOK; sketch.invalidate(); true }
        Mode.ALIGN -> if (!skew.isNaN()) { mode = Mode.LOOK; sketch.invalidate(); true } else false
        Mode.LOOK -> false
    }

    override fun hold() {
        if (mode == Mode.HEAR) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (notes.isNotEmpty()) items.add("기준 맞추기" to { mode = Mode.ALIGN; sketch.invalidate() })
        items.add("곳 바꾸기 (지금: $place)" to {
            val all = (places + Notes.PLACES).distinct()
            choose("어디의 쪽지를 볼까요?", all.map { p -> (p + if (p == place) " ✓" else if (p in places) "" else " · 새로") to { enter(p); sketch.invalidate() } })
        })
        items.add("말 없이 고르기" to { pendAz = Spots.room(yaw, if (skew.isNaN()) 0.0 else skew); pendAlt = pitch + fit.pitch0
            choose("무엇을 붙일까요?", Notes.QUICK.map { q -> q to { stickHere(q) } }) })
        if (notes.isNotEmpty()) items.add("이곳의 쪽지 모두 떼기 (${notes.size}장)" to {
            choose("정말 모두 뗄까요?", listOf("아니요" to { }, "네, ${notes.size}장 모두" to { notes = emptyList(); store(); mode = Mode.LOOK; sketch.invalidate() }))
        })
        tools("붙임쪽지", head, items)
    }

    // ---- 그리기 ----

    override fun draw() { sketch.invalidate() }

    private fun render(c: Canvas, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        val rows = ArrayList<Pair<String, Int>>()
        when (mode) {
            Mode.HEAR -> {
                pen.head(c, w, "붙임쪽지 · $place · 듣는 중", HOT)
                pen.reticle(c, w, h, true)
                rows.add((if (hearing.isEmpty()) "무엇을 붙일까요?" else Lens.clip(hearing, 34)) to LENS)
                rows.add("말이 끝나면 붙습니다 · 탭: 지금 붙이기 · 뒤로: 그만" to DIM)
                pen.foot(c, w, h, rows); return
            }
            Mode.ALIGN -> {
                val a = Notes.anchor(notes)
                pen.head(c, w, "붙임쪽지 · $place · 기준 맞추기", HOT)
                pen.reticle(c, w, h, true)
                rows.add("‘${Lens.clip(a?.text.orEmpty(), 22)}’ 을(를) 붙였던 곳을 보고 탭" to LENS)
                rows.add("켤 때마다 한 번 맞춥니다 · 길게: 곳 바꾸기" to DIM)
                pen.foot(c, w, h, rows); return
            }
            Mode.LOOK -> {}
        }
        val az = Spots.room(yaw, if (skew.isNaN()) 0.0 else skew)
        val eye = World.Eye(az, pitch, roll, w, h, fit)
        val armed = glance.armed(SystemClock.elapsedRealtime())
        val on = focus ?: armed
        pen.spots(c, eye, notes, on) { it.text }
        pen.reticle(c, w, h, focus != null)
        pen.head(c, w, "붙임쪽지 · $place · ${notes.size}장")
        val f = on?.let { id -> notes.firstOrNull { it.id == id } }
        when {
            now < flashUntil -> rows.add(flash to HOT)
            f != null -> { rows.add(Lens.clip(f.text, 36) to HOT); rows.add((Notes.ago(now, Notes.at(f)) + " · 끄덕: 떼기 · 탭: 여기에 하나 더").trimStart(' ', '·') to DIM) }
            notes.isEmpty() -> rows.add("붙일 곳을 보고 탭, 그리고 말하세요" to LENS)
            else -> {
                // 시야 밖의 가장 가까운 쪽지가 어느 쪽인지
                val near = notes.minByOrNull { Spots.apart(az, pitch + fit.pitch0, it.az, it.alt) }
                rows.add((if (near != null) "가까운 쪽지: " + Spots.toward(az, pitch + fit.pitch0, near) else "") to LENS)
            }
        }
        if (f == null) rows.add("탭: 여기에 붙이기 · 길게: 곳 바꾸기·기준 맞추기" to DIM)
        pen.foot(c, w, h, rows)
    }
}
