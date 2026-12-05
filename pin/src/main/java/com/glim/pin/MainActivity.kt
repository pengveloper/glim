package com.glim.pin

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Aim
import com.glim.kit.Ears
import com.glim.kit.Fix
import com.glim.kit.Geo
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Spot
import com.glim.kit.Voice

/**
 * 못 — 메모를 이 자리에 박아 둡니다.
 *
 *   탭      여기에 박기 (말하면 그 말이 박힙니다)
 *   쓸기    둘레의 못 넘겨 보기
 *   길게    고른 못 읽어 주기·뽑기, 도구
 *
 * 다시 가까이 가면 소리와 함께 스스로 나타나고, 화살표가 그쪽을 가리킵니다.
 * 자리는 안경에 위치 장치가 없으면 휴대폰에서 빌립니다. 못은 안경 안에만 있습니다.
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var spot: Spot
    private lateinit var ears: Ears
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("pin", Context.MODE_PRIVATE) }
    private var all: List<Pins.Pin> = emptyList()
    private var told: Map<Long, Long> = emptyMap()
    private var aim = Aim.State()
    private var yaw = 0.0
    private var fix: Fix? = null
    private var pick = 0
    private var listening = false
    private var heard = ""
    private var note = ""
    private var lastDraw = 0L

    private fun heading(): Double? = Aim.heading(aim, yaw)
    private fun here(): Fix? = fix?.takeIf { it.from != Fix.From.SAVED }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); spot = Spot(this); ears = Ears(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
        all = Pins.read(keep.getString("all", null))
        draw()
    }

    private fun save() { keep.edit().putString("all", Pins.write(all)).apply() }

    override fun onResume() {
        super.onResume()
        head.start(fast = false) { look, t ->
            yaw = look.yaw
            head.north?.let { aim = Aim.compass(aim, yaw, it, System.currentTimeMillis()) }
            if (t - lastDraw > 500) { lastDraw = t; redraw() }
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION) {
            spot.start { f ->
                fix = f
                if (f.from == Fix.From.SAVED) { redraw(); return@start }
                aim = Aim.walked(aim, f.at, f.acc, yaw, f.ms)
                val (hit, t2) = Pins.arrived(all, f.at, f.acc, told, System.currentTimeMillis())
                told = t2
                if (hit.isNotEmpty()) {
                    pick = 0
                    try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200) } catch (e: Exception) {}
                    voice.say("여기 못이 있습니다. " + hit.first().text)
                }
                redraw()
            }
        }
        draw()
    }

    override fun onPause() { head.stop(); spot.stop(); ears.stop(); listening = false; super.onPause() }
    override fun onDestroy() { voice.shut(); tone?.release(); super.onDestroy() }

    private fun shown(): List<Pins.Pin> = here()?.let { Pins.sorted(all, it.at) } ?: all

    override fun tap() {
        if (listening) { ears.stop(); listening = false; draw(); return }
        val f = here()
        if (f == null) { note = spot.why(); draw(); return }
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { note = "마이크 권한이 없으면 박을 말을 들을 수 없습니다"; draw(); return@need }
            listening = true; heard = ""; note = ""
            val at = f.at; val look = heading()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; draw() }
                override fun heard(said: String) {
                    listening = false
                    if (said.isBlank()) note = "아무 말도 못 들었습니다"
                    else { all = Pins.add(all, said, at, look, System.currentTimeMillis()); save(); pick = 0; note = "여기에 박았습니다" }
                    draw()
                }
                override fun failed(reason: String) { listening = false; note = reason; draw() }
            })
            draw()
        }
    }

    override fun next() { val n = shown().size; if (n > 0) { pick = (pick + 1) % n; note = ""; draw() } }
    override fun prev() { val n = shown().size; if (n > 0) { pick = (pick - 1 + n) % n; note = ""; draw() } }

    override fun hold() {
        val p = shown().getOrNull(pick)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (p != null) {
            items.add("읽어 주기" to { voice.say(p.text) })
            items.add("이 못 뽑기" to { all = Pins.drop(all, p.id); save(); pick = 0; note = "뽑았습니다"; draw() })
        }
        tools("못", head, items)
    }

    override fun draw() {
        val now = System.currentTimeMillis()
        if (listening) { paint("◆ 못 · 듣는 중", "여기에 박을 말을 하세요", heard, "말이 끝나면 저절로 박힙니다 · 탭: 그만"); return }
        val f = here()
        val h = heading()
        val list = shown()
        if (pick >= list.size) pick = 0
        val p = list.getOrNull(pick)
        val where = f?.say(now) ?: spot.why()
        if (f == null) {
            paint("▲ 못 · ${all.size}개", note.ifEmpty { "아직 내 자리를 모릅니다" }, Lens.wrap(where).take(4), "자리를 알아야 박고 찾을 수 있습니다", hot = true)
            return
        }
        if (p == null) { paint("◆ 못", note.ifEmpty { "탭하고 말하면 여기에 박힙니다" }, "\"차 3층 기둥 B7 옆\"\n\"이 골목 안쪽 국숫집\"\n다시 가까이 오면 스스로 나타납니다.", where); return }
        val d = Geo.meters(f.at, p.at)
        val front = Pins.facing(p, f.at, h)
        paint("◆ 못 ${pick + 1}/${list.size} · ${Aim.say(Aim.trust(aim, now))}",
            note.ifEmpty { p.text },
            listOf(Pins.age(p.made, now) + "에 박음" + (if (front) " · 바로 앞입니다" else "")) +
                list.drop(pick + 1).take(3).map { Pins.row(it, f.at, h, false) },
            "$where · 탭: 여기에 박기",
            big = Pins.arrow(p, f.at, h) + " " + Pins.far(d),
            hot = front && d <= Pins.NEAR)
    }
}
