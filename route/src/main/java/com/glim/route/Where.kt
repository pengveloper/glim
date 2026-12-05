package com.glim.route

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper

/**
 * 안경이 어디에 있고 어디를 보는지.
 *
 * 두 가지를 같이 읽습니다. **위치**는 GPS 에서, **보는 쪽**은 안경의 나침반에서.
 * 휴대폰 길 안내와 다른 점이 여기입니다. 휴대폰은 손에 들고 흔드니 나침반을 믿기
 * 어렵지만, 안경은 머리에 고정돼 있어 "지금 보고 있는 쪽" 이 정확히 읽힙니다.
 * 그래서 화살표를 땅에 박아 둘 수 있습니다([Arrow]).
 *
 * 진행 방위(GPS 가 주는 것)도 따로 들고 있습니다. 고개만 돌린 것인지 몸이 돈 것인지
 * 가리는 데 씁니다.
 */
class Where(private val ctx: Context) : SensorEventListener {

    interface Watcher {
        fun moved(fix: Guide.Fix)
        /** 머리가 보는 방위(0 북, 시계 방향). */
        fun looked(heading: Double)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun lost(reason: String)
    }

    private var watcher: Watcher? = null
    private val lm by lazy { ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    private val sm by lazy { ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager }

    private val rot = FloatArray(9)
    private val adj = FloatArray(9)
    private val ori = FloatArray(3)
    private var lastHeading = -1.0

    /** GPS 가 주는 진행 방위. 멈춰 있으면 믿을 수 없어 빠르게 움직일 때만 갱신합니다. */
    var bodyHeading: Double? = null
        private set

    private val onFix = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.speed > 1.0f && l.hasBearing()) bodyHeading = l.bearing.toDouble()
            watcher?.moved(
                Guide.Fix(
                    at = Geo.At(l.latitude, l.longitude),
                    acc = if (l.hasAccuracy()) l.accuracy.toDouble() else 0.0,
                    heading = if (l.hasBearing() && l.speed > 1.0f) l.bearing.toDouble() else null,
                    at_ms = l.time,
                )
            )
        }

        // 옛 기기에서 이 셋이 없으면 LocationListener 를 못 만듭니다.
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {
            watcher?.lost("위치가 꺼져 있습니다. 설정에서 켜 주세요")
        }
        @Deprecated("오래된 자리")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    }

    /** @return 시작했으면 true. 권한이 없으면 false. */
    fun start(w: Watcher): Boolean {
        watcher = w
        val ok = try {
            // 1초마다, 자리를 1 m 옮길 때마다. 걷는 속도에 맞춘 값입니다.
            var any = false
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (!lm.allProviders.contains(p)) continue
                lm.requestLocationUpdates(p, 1000L, 1f, onFix, Looper.getMainLooper())
                any = true
            }
            any
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
        if (!ok) return false

        val s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (s != null) sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        return true
    }

    fun stop() {
        try { lm.removeUpdates(onFix) } catch (e: Exception) {}
        try { sm.unregisterListener(this) } catch (e: Exception) {}
        watcher = null
    }

    /** 마지막으로 알려진 자리. 처음 화면을 그릴 때 씁니다. */
    fun last(): Geo.At? {
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            val l = try { lm.getLastKnownLocation(p) } catch (e: Exception) { null } ?: continue
            return Geo.At(l.latitude, l.longitude)
        }
        return null
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_ROTATION_VECTOR &&
            e.sensor.type != Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        // 안경은 눈앞에 세워져 있습니다. 화면이 보는 쪽(-Z)이 곧 사람이 보는 쪽이라
        // 축을 한 번 바꿔야 "보는 방위" 가 나옵니다.
        SensorManager.remapCoordinateSystem(rot, SensorManager.AXIS_X, SensorManager.AXIS_Z, adj)
        SensorManager.getOrientation(adj, ori)
        val deg = Geo.norm(Math.toDegrees(ori[0].toDouble()))
        // 1도 미만의 떨림은 버립니다. 화면을 다시 그리는 값이라 아낄수록 좋습니다.
        if (lastHeading < 0 || kotlin.math.abs(Geo.delta(lastHeading, deg)) >= 1.0) {
            lastHeading = deg
            watcher?.looked(deg)
        }
    }

    override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
}
