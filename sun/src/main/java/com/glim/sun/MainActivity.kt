package com.glim.sun

import android.Manifest
import android.os.Bundle
import com.glim.kit.Aim
import com.glim.kit.Fix
import com.glim.kit.Geo
import com.glim.kit.Head
import com.glim.kit.LensActivity
import com.glim.kit.Spot
import java.util.Calendar
import java.util.TimeZone

/**
 * 해 길 — 창 앞에 서서 밖을 보고 탭.
 *
 * 오늘, 동지, 하지에 그 창으로 볕이 드는 시간이 나옵니다. 집을 보러 갔을 때,
 * 화분 자리를 정할 때, 빨래를 어디에 널지 정할 때 씁니다.
 *
 *   탭      지금 보는 쪽을 창의 방향으로 잡기 · 다시 탭하면 처음으로
 *   쓸기    방향을 손으로 돌리기 (15도씩)
 *   길게    해를 향해 서서 방위 맞추기, 도구
 *
 * 방위는 걸으면 저절로 맞춰지고, 해가 떠 있으면 해 쪽을 보고 맞출 수도 있습니다.
 */
class MainActivity : LensActivity() {

    private val seoul = Geo.At(37.5665, 126.9780)
    private lateinit var head: Head
    private lateinit var spot: Spot
    private val zone: TimeZone get() = TimeZone.getDefault()
    private var aim = Aim.State()
    private var yaw = 0.0
    private var fix: Fix? = null
    private var facing: Double? = null
    private var lastDraw = 0L

    private val at: Geo.At get() = fix?.at ?: seoul
    private fun heading(): Double? = Aim.heading(aim, yaw)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); spot = Spot(this)
        draw()
    }

    override fun onResume() {
        super.onResume()
        head.start(fast = false) { look, t ->
            yaw = look.yaw
            head.north?.let { aim = Aim.compass(aim, yaw, it, System.currentTimeMillis()) }
            if (facing == null && t - lastDraw > 400) { lastDraw = t; redraw() }
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION) {
            spot.start { f ->
                fix = f
                if (f.from != Fix.From.SAVED) aim = Aim.walked(aim, f.at, f.acc, yaw, f.ms)
                redraw()
            }
        }
        draw()
    }

    override fun onPause() { head.stop(); spot.stop(); super.onPause() }

    override fun tap() {
        facing = if (facing != null) null else heading() ?: 180.0
        draw()
    }

    private fun turn(d: Double) { facing = Geo.norm((facing ?: heading() ?: 180.0) + d); draw() }
    override fun next() = turn(15.0)
    override fun prev() = turn(-15.0)
    override fun back(): Boolean { if (facing == null) return false; facing = null; draw(); return true }

    override fun hold() {
        val now = System.currentTimeMillis()
        val sun = Path.now(at.lat, at.lon, now)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (sun.alt > 3) items.add("해를 향해 서서 방위 맞추기" to { aim = Aim.point(aim, yaw, sun.az, System.currentTimeMillis()); draw() })
        tools("해 길", head, items)
    }

    override fun draw() {
        val now = System.currentTimeMillis()
        val mid = Path.midnight(now, zone)
        val place = fix?.say(now) ?: "자리 모름 · 서울로 셈합니다"
        val f = facing
        if (f != null) {
            val y = Calendar.getInstance(zone).get(Calendar.YEAR)
            val today = Path.light(f, at.lat, at.lon, mid)
            val winter = Path.light(f, at.lat, at.lon, Path.dayOf(y, 12, 21, zone))
            val summer = Path.light(f, at.lat, at.lon, Path.dayOf(y, 6, 21, zone))
            paint("◆ ${Path.facing(f)} · ${Math.round(f)}°", Path.verdict(winter, summer),
                listOf(
                    Path.line("오늘", today, zone), Path.line("동지", winter, zone), Path.line("하지", summer, zone),
                    today?.mid?.let { "오늘 정면에 오는 때 ${Path.clock(it.first, zone)}, 높이 ${Math.round(it.second)}°" } ?: "",
                    if (today?.mid != null) "그 높이까지 고개를 들어 앞이 트였는지 보세요." else "",
                ).filter { it.isNotEmpty() },
                "쓸기: 15도씩 돌리기 · 탭: 처음으로")
            return
        }
        val d = Path.day(at.lat, at.lon, mid)
        val h = heading()
        val trust = Aim.trust(aim, now)
        paint("◆ 해 길 · " + Aim.say(trust),
            if (h == null) "창을 보고 탭 (방위를 몰라 남향부터)" else "지금 보는 쪽 ${Path.facing(h)} ${Math.round(h)}° · 창을 보고 탭",
            listOf(
                "해     " + Path.where(Path.now(at.lat, at.lon, now)),
                "돋이   " + (d.rise?.let { Path.clock(it, zone) } ?: "–") + "   넘이 " + (d.set?.let { Path.clock(it, zone) } ?: "–"),
                "남중   ${Path.clock(d.noon, zone)}, 높이 ${Math.round(d.top)}°",
                if (h == null) "조금 걷거나, 두 번 톡 해서 해 쪽을 보고 맞추세요." else "",
            ).filter { it.isNotEmpty() },
            place)
    }
}
