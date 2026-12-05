package com.glim.kit

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/**
 * 머리의 움직임을 읽습니다.
 *
 * 회전 센서(자이로+가속도를 섞은 것)가 있으면 그것을, 없으면 자이로와 가속도를 직접 섞어 씁니다.
 * 지자기 센서가 있는 기기에서는 북쪽 기준 방위도 따로 내어 줍니다([north]).
 */
class Head(private val ctx: Context) : SensorEventListener {

    private val sm by lazy { ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    private val keep by lazy { ctx.getSharedPreferences("glim-kit", Context.MODE_PRIVATE) }

    /** 센서 축과 머리의 맞춤. 한 번 배우면 적어 둡니다. */
    var axes: Pose.Axes = Pose.Axes.DEFAULT
        private set

    /** 지금 '위'가 센서 축으로 어느 쪽인지. 가속도계가 주는 그대로. */
    @Volatile var up: Pose.V = Pose.V(0.0, 1.0, 0.0)
        private set

    /** 떨림을 걸러 낸 중력 방향. 위아래 움직임만 가려낼 때 씁니다. */
    val gravity: Pose.V get() = grav ?: up

    /** 나침반이 준 북쪽 기준 방위. 없거나 믿을 수 없으면 null. */
    @Volatile var north: Double? = null
        private set

    /** 무엇으로 읽고 있는지. 렌즈에 한마디로. */
    var kind: String = ""
        private set

    private var onLook: ((Pose.Look, Long) -> Unit)? = null
    private var onRaw: ((Pose.V, Long) -> Unit)? = null
    private val m = FloatArray(9)
    private var fused = false
    private var yaw = 0.0
    private var lastGyro = 0L
    private var grav: Pose.V? = null

    /**
     * @param onRaw 가속도 값이 올 때마다(m/s², 센서 축). 걸음·반복·흔들림을 세는 앱이 씁니다.
     * @return 머리를 읽을 센서가 하나라도 있으면 true.
     */
    fun start(fast: Boolean = true, onRaw: ((Pose.V, Long) -> Unit)? = null, onLook: (Pose.Look, Long) -> Unit): Boolean {
        stop()
        Pose.Axes.read(keep.getString("axes", null))?.let { axes = it }
        this.onLook = onLook; this.onRaw = onRaw
        val rate = if (fast) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_UI
        val game = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val rot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        if (acc != null) sm.registerListener(this, acc, rate)
        fused = game != null || rot != null
        when {
            game != null -> { sm.registerListener(this, game, rate); kind = "회전 센서" }
            rot != null -> { sm.registerListener(this, rot, rate); kind = "회전 센서" }
            gyro != null && acc != null -> { sm.registerListener(this, gyro, rate); kind = "자이로" }
            acc != null -> kind = "가속도만"
            else -> { kind = "센서 없음"; return false }
        }
        // 진짜 지자기 센서가 있을 때만 북쪽을 믿습니다.
        if (mag != null && rot != null && game != null) sm.registerListener(this, rot, SensorManager.SENSOR_DELAY_UI)
        hasCompass = mag != null && rot != null
        return true
    }

    var hasCompass = false
        private set

    fun stop() {
        try { sm.unregisterListener(this) } catch (e: Exception) {}
        onLook = null; onRaw = null; lastGyro = 0L; grav = null; north = null
    }

    /** 똑바로 볼 때와 숙였을 때의 [up] 으로 축을 배워 적어 둡니다. */
    fun learn(upright: Pose.V, down: Pose.V): Boolean {
        val ax = Pose.learn(upright, down) ?: return false
        axes = ax
        keep.edit().putString("axes", ax.write()).apply()
        return true
    }

    fun forget() { axes = Pose.Axes.DEFAULT; keep.edit().remove("axes").apply() }

    override fun onSensorChanged(e: SensorEvent) {
        val t = SystemClock.elapsedRealtime()
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val a = Pose.V(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
                up = a
                val g = grav
                grav = if (g == null) a else g * 0.9 + a * 0.1
                onRaw?.invoke(a, t)
                if (!fused && kind == "가속도만") {
                    val (p, r) = Pose.tilt(grav ?: a, axes)
                    onLook?.invoke(Pose.Look(0.0, p, r), t)
                }
            }
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(m, e.values)
                onLook?.invoke(Pose.look(m, axes), t)
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(m, e.values)
                val look = Pose.look(m, axes)
                if (hasCompass && e.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) north = look.yaw
                // 게임 회전 센서가 같이 돌고 있으면 그쪽이 화면을 맡습니다.
                if (sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) == null) onLook?.invoke(look, t)
            }
            Sensor.TYPE_GYROSCOPE -> {
                val g = grav ?: return
                val w = Pose.V(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
                if (lastGyro != 0L) yaw = Geo.norm(yaw + Pose.turnRate(w, g) * (e.timestamp - lastGyro) / 1e9)
                lastGyro = e.timestamp
                val (p, r) = Pose.tilt(g, axes)
                onLook?.invoke(Pose.Look(yaw, p, r), t)
            }
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
