package com.glim.kit

import android.Manifest
import android.content.ContentProviderClient
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 지금 어디인지.
 *
 * 이 안경에는 GPS 가 없는 것으로 보입니다. 그래서 세 군데에 묻습니다:
 *  1. 안경 자체 — 위치 장치가 있다면.
 *  2. 휴대폰 — HUD 커넥터가 휴대폰의 위치를 받아 같은 서명의 Glim 앱에만 내어 줍니다.
 *     묻는 동안에만 휴대폰이 GPS 를 켭니다.
 *  3. 박아 둔 자리 — 둘 다 없을 때 마지막으로 알던 곳.
 */
class Spot(private val ctx: Context) {

    companion object {
        val PHONE: Uri = Uri.parse("content://com.glim.hud.spot/now")
        private const val POLL_MS = 2000L
    }

    private val ui = Handler(Looper.getMainLooper())
    private val keep by lazy { ctx.getSharedPreferences("glim-kit", Context.MODE_PRIVATE) }

    /**
     * 한 번만 물어봅니다. 계속 듣지 않으므로 휴대폰의 GPS 를 오래 켜 두지 않습니다.
     * 지나가며 "여기가 어디였는지" 를 적어 둘 때 씁니다. 휴대폰에 방금 잡힌 자리가 없으면 null.
     */
    fun peek(): Fix? = try {
        ctx.contentResolver.query(PHONE, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) Fix.read(c.getString(0), Fix.From.PHONE) else null
        }?.takeIf { System.currentTimeMillis() - it.ms < 5 * 60_000L }
    } catch (e: Exception) { null }
    private var onFix: ((Fix) -> Unit)? = null
    private var own: Fix? = null
    private var phone: Fix? = null
    private var client: ContentProviderClient? = null
    private var lm: LocationManager? = null
    private var told: Fix? = null
    private var tries = 0

    /** HUD 커넥터가 안경에 깔려 있어 휴대폰 자리를 물어볼 수 있는지. */
    var linked = false
        private set

    /** 안경 자체에 위치 장치가 있는지. */
    var onboard = false
        private set

    private val listener = LocationListener { l -> own = fix(l); tell() }

    private fun fix(l: Location): Fix {
        val age = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        return Fix(Geo.At(l.latitude, l.longitude), if (l.hasAccuracy()) l.accuracy.toDouble() else 50.0,
            System.currentTimeMillis() - age.coerceAtLeast(0), Fix.From.GLASSES)
    }

    private val poll = object : Runnable {
        override fun run() { pull(); ui.postDelayed(this, POLL_MS) }
    }

    fun start(onFix: (Fix) -> Unit) {
        stop()
        this.onFix = onFix
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine) try {
            val m = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm = m
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (!m.allProviders.contains(p)) continue
                onboard = true
                m.getLastKnownLocation(p)?.let { l -> val f = fix(l); if (own == null || f.ms > own!!.ms) own = f }
                m.requestLocationUpdates(p, 1000L, 1f, listener, Looper.getMainLooper())
            }
        } catch (e: Exception) {}
        tries = 0
        poll.run()
    }

    private fun pull() {
        var c = client
        if (c == null) {
            // 커넥터가 없으면 열 번에 한 번만 다시 찾아봅니다.
            if (tries++ % 10 != 0) return
            c = try { ctx.contentResolver.acquireUnstableContentProviderClient(PHONE) } catch (e: Exception) { null }
            client = c
            linked = c != null
            if (c == null) { tell(); return }
        }
        try {
            c.query(PHONE, null, null, null, null)?.use { cur ->
                if (cur.moveToFirst()) Fix.read(cur.getString(0), Fix.From.PHONE)?.let { phone = it }
            }
        } catch (e: Exception) {
            try { c.close() } catch (x: Exception) {}
            client = null; linked = false
        }
        tell()
    }

    private fun tell() {
        val f = now() ?: return
        if (f == told) return
        told = f
        if (f.from != Fix.From.SAVED) keep.edit().putString("spot", f.write()).apply()
        onFix?.invoke(f)
    }

    /** 지금 쓸 수 있는 가장 좋은 자리. */
    fun now(): Fix? = Fix.pick(listOfNotNull(own, phone, saved()), System.currentTimeMillis())

    /** 마지막으로 알던 곳. 다른 것이 없을 때 물러설 자리. */
    fun saved(): Fix? = Fix.read(keep.getString("spot", null), Fix.From.SAVED)

    /** 왜 자리를 못 잡는지 한 줄. */
    fun why(): String = when {
        linked -> "휴대폰에서 자리를 기다리는 중입니다. 휴대폰의 HUD 커넥터에서 '위치 같이 쓰기'를 켜 주세요"
        onboard -> "아직 내 자리를 못 찾았습니다. 하늘이 보이는 데서 잠시 기다려 주세요"
        else -> "이 안경에는 위치 장치가 없습니다. 안경과 휴대폰에 HUD 커넥터를 깔면 휴대폰의 자리를 빌려 씁니다"
    }

    fun stop() {
        ui.removeCallbacks(poll)
        try { lm?.removeUpdates(listener) } catch (e: Exception) {}
        try { client?.close() } catch (e: Exception) {}
        lm = null; client = null; onFix = null; told = null
    }
}
