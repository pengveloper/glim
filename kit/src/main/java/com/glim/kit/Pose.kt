package com.glim.kit

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 머리가 어디를 보는지 — 돌림(yaw), 끄덕임(pitch), 기울임(roll).
 *
 * 안경은 머리에 고정돼 있습니다. 휴대폰 앱이 절대 못 하는 것이 여기서 나옵니다:
 * 손을 쓰지 않는 조작, 보는 쪽에 붙는 화면, 자세를 재는 일.
 *
 * 센서 축이 머리의 어느 쪽인지는 기기마다 다를 수 있어서 [Axes] 로 따로 둡니다.
 * 기본값은 안드로이드 약속(화면 기준 오른쪽·위·보는 사람 쪽)이고, 맞지 않는 기기에서는
 * 두 자세(똑바로, 숙임)를 잡아 [learn] 으로 배웁니다.
 */
object Pose {

    private const val R2D = 180.0 / Math.PI

    data class V(val x: Double, val y: Double, val z: Double) {
        operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
        operator fun times(k: Double) = V(x * k, y * k, z * k)
        fun dot(o: V) = x * o.x + y * o.y + z * o.z
        fun cross(o: V) = V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        fun len() = sqrt(dot(this))
        fun unit(): V { val l = len(); return if (l < 1e-9) V(0.0, 0.0, 0.0) else this * (1.0 / l) }
    }

    /** 머리 기준 오른쪽·위·뒤가 센서 축으로 어느 쪽인지. */
    data class Axes(val r: V, val u: V, val b: V) {
        companion object {
            val DEFAULT = Axes(V(1.0, 0.0, 0.0), V(0.0, 1.0, 0.0), V(0.0, 0.0, 1.0))
            /** "rx ry rz ux uy uz bx by bz". 틀리면 null. */
            fun read(s: String?): Axes? {
                val n = s?.trim()?.split(' ')?.mapNotNull { it.toDoubleOrNull() } ?: return null
                if (n.size != 9) return null
                return Axes(V(n[0], n[1], n[2]), V(n[3], n[4], n[5]), V(n[6], n[7], n[8]))
            }
        }
        fun write(): String = listOf(r, u, b).joinToString(" ") { "%.4f %.4f %.4f".format(it.x, it.y, it.z) }
    }

    /**
     * 두 자세에서 잰 중력으로 축을 배웁니다.
     * @param upright 똑바로 앞을 볼 때 가속도계 값(위쪽을 가리킵니다).
     * @param down 고개를 숙여 바닥을 볼 때 값.
     * @return 두 자세가 15도도 차이 나지 않으면 null.
     */
    fun learn(upright: V, down: V): Axes? {
        val u = upright.unit(); val d = down.unit()
        if (u.len() < 0.5 || d.len() < 0.5) return null
        // 숙이면 '위'가 머리 뒤쪽으로 넘어갑니다. 그 넘어간 몫이 뒤 축입니다.
        val over = d - u * d.dot(u)
        if (over.len() < 0.26) return null
        val b = over.unit()
        return Axes(u.cross(b).unit(), u, b)
    }

    /**
     * @param yaw 보는 방위. 0..360, 시계 방향. 기준은 센서가 정한 것이라 북쪽이 아닐 수 있습니다.
     * @param pitch 위를 보면 +, 아래를 보면 −.
     * @param roll 오른쪽 귀가 어깨로 가면 +.
     */
    data class Look(val yaw: Double, val pitch: Double, val roll: Double)

    /**
     * 회전 행렬(기기→세계, 행 우선 9칸. SensorManager.getRotationMatrixFromVector 가 주는 것)에서.
     */
    fun look(m: FloatArray, ax: Axes = Axes.DEFAULT): Look {
        fun world(v: V) = V(
            m[0] * v.x + m[1] * v.y + m[2] * v.z,
            m[3] * v.x + m[4] * v.y + m[5] * v.z,
            m[6] * v.x + m[7] * v.y + m[8] * v.z,
        )
        val f = world(ax.b * -1.0)
        val up = world(ax.u)
        val right = world(ax.r)
        val pitch = asin(f.z.coerceIn(-1.0, 1.0)) * R2D
        val roll = -asin(right.z.coerceIn(-1.0, 1.0)) * R2D
        // 거의 수직으로 보면 앞 방향의 수평 몫이 사라집니다. 그때는 정수리 쪽으로 방위를 잡습니다.
        val h = when {
            abs(f.z) < 0.9 -> f
            f.z < 0 -> up
            else -> up * -1.0
        }
        val yaw = Geo.norm(atan2(h.x, h.y) * R2D)
        return Look(yaw, pitch, roll)
    }

    /** 중력만으로 끄덕임과 기울임. 회전 센서가 없는 기기의 물러설 자리. */
    fun tilt(gravity: V, ax: Axes = Axes.DEFAULT): Pair<Double, Double> {
        val g = gravity.unit()
        val gr = g.dot(ax.r); val gu = g.dot(ax.u); val gb = g.dot(ax.b)
        val pitch = -atan2(gb, sqrt(gu * gu + gr * gr)) * R2D
        val roll = atan2(-gr, gu) * R2D
        return pitch to roll
    }

    /**
     * 위아래로 밀리는 힘만(m/s²). 가속도계 값에서 중력을 빼고 수직 몫만 남깁니다.
     * 위로 밀리면(바닥을 딛고 올라올 때) +, 떨어질 때 −.
     */
    fun lift(accel: V, gravity: V): Double = accel.dot(gravity.unit()) - gravity.len()

    /** 자이로에서 수직축 둘레 회전만. 도/초, 시계 방향(오른쪽으로 돌면) +. */
    fun turnRate(gyro: V, gravity: V): Double = -gyro.dot(gravity.unit()) * R2D
}
