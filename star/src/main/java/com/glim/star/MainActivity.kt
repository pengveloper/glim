package com.glim.star

import android.Manifest
import android.os.Bundle
import com.glim.kit.Aim
import com.glim.kit.Fix
import com.glim.kit.Geo
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Sky
import com.glim.kit.Spot

/**
 * 별 — 고개를 들면 이름이 뜹니다.
 *
 * 처음 한 번은 방위를 맞춥니다: 달이나 밝은 별 하나를 똑바로 보고 탭하면, 그 높이에
 * 떠 있는 후보가 뜨고, 그중 맞는 것을 고릅니다. 그 뒤로는 어디를 보든 이름이 나옵니다.
 *
 *   탭      (맞추기 전) 지금 보는 것 고르기
 *   쓸기    찾을 별 고르기 — 고개를 어디로 돌릴지 알려 줍니다
 *   길게    방위 다시 맞추기, 도구
 */
class MainActivity : LensActivity() {

    private val seoul = Geo.At(37.5665, 126.9780)
    private lateinit var head: Head
    private lateinit var spot: Spot
    private var aim = Aim.State()
    private var yaw = 0.0
    private var pitch = 0.0
    private var fix: Fix? = null
    private var sky: List<Stars.Body> = emptyList()
    private var skyAt = 0L
    private var target: String? = null
    private var lastDraw = 0L
    private var sensor = true

    private val at: Geo.At get() = fix?.at ?: seoul

    private fun bodies(): List<Stars.Body> {
        val now = System.currentTimeMillis()
        if (sky.isEmpty() || now - skyAt > 20_000) { sky = Stars.sky(at.lat, at.lon, now); skyAt = now }
        return sky
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); spot = Spot(this)
        draw()
    }

    override fun onResume() {
        super.onResume()
        sensor = head.start { look, t ->
            yaw = look.yaw; pitch = look.pitch
            head.north?.let { aim = Aim.compass(aim, yaw, it, System.currentTimeMillis()) }
            if (t - lastDraw > 200) { lastDraw = t; redraw() }
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION) {
            spot.start { f ->
                fix = f; sky = emptyList()
                if (f.from != Fix.From.SAVED) aim = Aim.walked(aim, f.at, f.acc, yaw, f.ms)
            }
        }
        draw()
    }

    override fun onPause() { head.stop(); spot.stop(); super.onPause() }

    /** 지금 보는 높이에 떠 있는 것들 가운데 고르게 해서 방위를 맞춥니다. */
    private fun fit() {
        val cands = Stars.atHeight(bodies(), pitch)
        if (cands.isEmpty()) { paint("▲ 별", "이 높이에는 밝은 것이 없습니다", "달이나 가장 밝은 별을 똑바로 보고\n다시 탭해 주세요.", "탭: 다시", hot = true); return }
        val seenYaw = yaw
        choose("지금 보는 것은?", cands.map { b ->
            "${b.name} · 높이 ${Math.round(b.at.alt)}°" to { aim = Aim.point(aim, seenYaw, b.at.az, System.currentTimeMillis()); draw() }
        })
    }

    override fun tap() { if (Aim.heading(aim, yaw) == null) fit() else { target = null; draw() } }

    private fun pick(step: Int) {
        val up = Stars.up(bodies()).take(14).map { it.name }
        if (up.isEmpty()) return
        val i = up.indexOf(target)
        target = up[(if (i < 0) (if (step > 0) 0 else up.size - 1) else (i + step + up.size) % up.size)]
        draw()
    }
    override fun next() = pick(1)
    override fun prev() = pick(-1)
    override fun hold() = tools("별", head, listOf("방위 다시 맞추기" to { fit() }))

    override fun draw() {
        if (!sensor) { paint("▲ 별", "머리 움직임을 읽는 센서가 없습니다", hot = true); return }
        val all = bodies()
        val now = System.currentTimeMillis()
        val dark = Stars.dark(all.first { it.kind == Stars.Kind.SUN }.at.alt)
        val place = fix?.say(now) ?: "자리 모름 · 서울 하늘로 셈합니다"
        val h = Aim.heading(aim, yaw)
        if (h == null) {
            val up = Stars.up(all).take(4)
            paint("◆ 별 · 방위 맞추기", "밝은 것 하나를 똑바로 보고 탭",
                (listOf(dark).filter { it.isNotEmpty() } + up.map { Lens.row(it.name, "높이 ${Math.round(it.at.alt)}°", 30) }),
                "지금 보는 높이 ${Math.round(pitch)}° · $place")
            return
        }
        val look = Sky.Look(h, pitch)
        val t = target?.let { n -> all.firstOrNull { it.name == n } }
        if (t != null) {
            val g = Stars.guide(look, t.at)
            paint("◆ 찾기 · ${t.name}", if (t.at.alt < 0) "지금은 져 있습니다" else g,
                listOf(t.note, Stars.where(t.at) + " · " + Stars.bright(t.mag)).filter { it.isNotEmpty() },
                "쓸기: 다른 별 · 탭: 그만 찾기", hot = g == "거기입니다")
            return
        }
        val near = Stars.nearest(all, look)
        paint("◆ 별 · " + Aim.say(Aim.trust(aim, now)),
            near?.name ?: (if (pitch < 3) "고개를 들어 하늘을 보세요" else "여기에는 밝은 별이 없습니다"),
            if (near == null) listOf(dark).filter { it.isNotEmpty() }
            else listOf(near.note, Stars.where(near.at) + " · " + Stars.bright(near.mag), dark).filter { it.isNotEmpty() },
            "${Geo.compass(h)}쪽 ${Math.round(h)}° · 높이 ${Math.round(pitch)}° · 쓸기: 별 찾기")
    }
}
