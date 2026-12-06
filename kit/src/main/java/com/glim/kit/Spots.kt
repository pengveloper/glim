package com.glim.kit

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * 자리에 붙는 점. 방 안의 무언가가 있는 방향(방위·높이)을 적어 두고, 고개가 그쪽을 향했는지 봅니다.
 *
 * 나침반이 없는 안경에서는 방위의 0 이 켤 때마다 달라집니다. 그래서 '기준 맞추기' — 아는 점 하나를 보고
 * 알려 주면 그 차이(틀어짐)를 셈해 모든 점이 다시 제자리에 놓입니다. 서 있는 자리가 달라지면 가까운 것은
 * 어긋나 보입니다. 한 자리에서 둘러보는 쓰임(책상, 소파, 현관)에 맞춘 것입니다.
 */
object Spots {

    /** @param extra 앱이 붙이는 것(만든 때 따위). 탭과 줄바꿈은 저장할 때 빈칸이 됩니다. */
    data class One(val id: String, val az: Double, val alt: Double, val text: String, val extra: String = "")

    private const val D2R = Math.PI / 180.0

    /** 고개의 방위에 틀어짐을 더해 방 기준 방위로. */
    fun room(yaw: Double, skew: Double): Double = Geo.norm(yaw + skew)

    /** 아는 점을 지금 똑바로 보고 있다고 할 때의 틀어짐. */
    fun skew(known: One, yawNow: Double): Double = Geo.norm(known.az - yawNow)

    /** 두 방향 사이의 각(도). */
    fun apart(az1: Double, alt1: Double, az2: Double, alt2: Double): Double {
        val a1 = alt1 * D2R; val a2 = alt2 * D2R; val d = (az1 - az2) * D2R
        return acos((sin(a1) * sin(a2) + cos(a1) * cos(a2) * cos(d)).coerceIn(-1.0, 1.0)) / D2R
    }

    data class Pick(val one: One, val off: Double)

    /**
     * 지금 보는 쪽에 가장 가까운 점. [within] 도 안쪽일 때만 잡습니다.
     * 이미 잡고 있던 점([held])은 [slack] 만큼 더 벌어져도 놓지 않습니다. 고개가 떨려도 깜빡이지 않게.
     */
    fun pick(list: List<One>, az: Double, alt: Double, within: Double = 6.0, held: String? = null, slack: Double = 3.0): Pick? {
        var best: Pick? = null
        for (o in list) {
            val off = apart(az, alt, o.az, o.alt)
            val limit = if (o.id == held) within + slack else within
            if (off > limit) continue
            // 잡고 있던 점은 조금 더 멀어도 이깁니다.
            val score = if (o.id == held) off - slack else off
            val b = best
            if (b == null || score < (if (b.one.id == held) b.off - slack else b.off)) best = Pick(o, off)
        }
        return best
    }

    /** 머묾. 같은 점을 [ms] 넘게 보고 있어야 '보고 있다'고 칩니다. 스쳐 지나간 것에 끄덕임이 먹지 않게. */
    class Dwell(private val ms: Long = 450) {
        private var id: String? = null
        private var since = 0L
        /** @return 충분히 머문 점의 id. 아직이면 null. */
        fun feed(t: Long, seen: String?): String? {
            if (seen != id) { id = seen; since = t }
            return if (seen != null && t - since >= ms) seen else null
        }
        fun clear() { id = null }
    }

    /**
     * 보고, 끄덕이면, 쏜다. 끄덕이는 동안 고개가 그 점을 벗어나므로, 방금까지 머물던 점을 잠깐 기억해 둡니다.
     * 한 번 쏘면 잠깐 쉽니다. 끄덕임 한 번이 두 번으로 세지지 않게.
     */
    class Glance(private val latchMs: Long = 1500, private val coolMs: Long = 2500, dwellMs: Long = 450) {
        private val dwell = Dwell(dwellMs)
        private var ready: String? = null
        private var readyAt = 0L
        private var firedAt = Long.MIN_VALUE / 2

        /** 지금 쏠 준비가 된 점(머묾이 찬 것). 화면에 "끄덕: 켜기"를 띄울 때 씁니다. */
        fun armed(t: Long): String? = if (ready != null && t - readyAt <= latchMs && t - firedAt >= coolMs) ready else null

        /** @return 쏠 점의 id. */
        fun feed(t: Long, seen: String?, sign: Nod.Sign?): String? {
            val d = dwell.feed(t, seen)
            if (d != null) { ready = d; readyAt = t }
            if (sign == Nod.Sign.NO) { ready = null; return null }
            if (sign != Nod.Sign.YES) return null
            val id = armed(t) ?: return null
            firedAt = t; ready = null; dwell.clear()
            return id
        }
    }

    private fun flat(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    fun write(list: List<One>): String = list.joinToString("\n") {
        listOf(flat(it.id), "%.2f".format(java.util.Locale.US, it.az), "%.2f".format(java.util.Locale.US, it.alt), flat(it.text), flat(it.extra)).joinToString("\t")
    }

    fun read(s: String?): List<One> = s.orEmpty().split('\n').mapNotNull { line ->
        val f = line.split('\t')
        if (f.size < 4) return@mapNotNull null
        val az = f[1].toDoubleOrNull() ?: return@mapNotNull null
        val alt = f[2].toDoubleOrNull() ?: return@mapNotNull null
        if (f[0].isBlank() || alt < -90 || alt > 90) return@mapNotNull null
        One(f[0], Geo.norm(az), alt, f[3], f.getOrElse(4) { "" })
    }

    /** 같은 id 는 갈아 끼우고, 없으면 덧붙입니다. */
    fun put(list: List<One>, one: One): List<One> = list.filter { it.id != one.id } + one
    fun drop(list: List<One>, id: String): List<One> = list.filter { it.id != id }

    fun id(pick: (Int) -> Int = { (Math.random() * it).toInt() }): String =
        (1..6).map { "abcdefghjkmnpqrstuvwxyz23456789"[pick(31)] }.joinToString("")

    /** 얼마나 벗어나 있는지 말로. 찾아갈 때 씁니다. */
    fun toward(az: Double, alt: Double, o: One): String {
        val turn = Geo.norm(o.az - az).let { if (it > 180) it - 360 else it }
        val lift = o.alt - alt
        val parts = ArrayList<String>()
        if (kotlin.math.abs(turn) >= 4) parts.add((if (turn > 0) "오른쪽 " else "왼쪽 ") + "%.0f°".format(kotlin.math.abs(turn)))
        if (kotlin.math.abs(lift) >= 4) parts.add((if (lift > 0) "위 " else "아래 ") + "%.0f°".format(kotlin.math.abs(lift)))
        return if (parts.isEmpty()) "바로 여기" else parts.joinToString(" · ")
    }
}
