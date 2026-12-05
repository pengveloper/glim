package com.glim.pin

import com.glim.kit.Geo
import com.glim.kit.Lens

/**
 * 못 — 메모를 세상의 한 자리에 박아 둡니다.
 *
 * 메모는 대개 "언제" 가 아니라 "어디서" 필요합니다. "이 골목 안쪽 국숫집", "차를 3층
 * 기둥 B7 옆에 세움", "이 집 초인종은 고장". 휴대폰 메모장에 적어 두면 그 자리에 다시
 * 왔을 때 떠올리지 못합니다. 여기서는 메모가 그 자리에 박혀 있다가, 다시 가까이 가면
 * 스스로 나타납니다. 그 자리에서 보던 쪽까지 같이 박히므로, 고개를 그쪽으로 돌리면
 * 화살표가 앞을 가리킵니다.
 */
object Pins {

    /** 이 안에 들어오면 알려 줍니다(m). 자리의 오차가 십여 미터라 너무 좁히면 놓칩니다. */
    const val NEAR = 40.0
    /** 이 안이면 "여기" 입니다(m). */
    const val HERE = 15.0
    /** 한 번 알린 못은 이만큼 지나야 다시 알립니다(ms). */
    const val QUIET_MS = 20 * 60_000L
    const val MAX = 200

    /** @param look 박을 때 보던 방위. 몰랐으면 null. */
    data class Pin(val id: Long, val text: String, val at: Geo.At, val look: Double?, val made: Long)

    fun add(all: List<Pin>, text: String, at: Geo.At, look: Double?, now: Long): List<Pin> {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return all
        return (listOf(Pin(now, t.take(120), at, look, now)) + all).take(MAX)
    }

    fun drop(all: List<Pin>, id: Long): List<Pin> = all.filter { it.id != id }

    fun write(all: List<Pin>): String = all.joinToString("\n") {
        listOf(it.id, "%.6f".format(it.at.lat), "%.6f".format(it.at.lon), it.look?.let { l -> "%.0f".format(l) } ?: "-", it.made,
            it.text.replace('\t', ' ').replace('\n', ' ')).joinToString("\t")
    }

    fun read(s: String?): List<Pin> = s.orEmpty().split('\n').mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 6) return@mapNotNull null
        val lat = p[1].toDoubleOrNull() ?: return@mapNotNull null
        val lon = p[2].toDoubleOrNull() ?: return@mapNotNull null
        if (p[5].isBlank()) return@mapNotNull null
        Pin(p[0].toLongOrNull() ?: return@mapNotNull null, p[5], Geo.At(lat, lon), p[3].toDoubleOrNull(), p[4].toLongOrNull() ?: 0)
    }

    /** 가까운 것부터. @param within 이 거리 안의 것만(m). 0 이면 전부. */
    fun sorted(all: List<Pin>, here: Geo.At, within: Double = 0.0): List<Pin> =
        all.map { it to Geo.meters(here, it.at) }.filter { within <= 0 || it.second <= within }.sortedBy { it.second }.map { it.first }

    /**
     * 그 못이 어느 쪽에 있는지 화살표로.
     * 가까이 와 있으면 자리의 방위는 믿을 수 없으므로(오차가 거리보다 큽니다) 박을 때 보던 쪽을 가리킵니다.
     * @param heading 지금 머리가 향한 방위. 모르면 null — 그러면 동서남북으로 말합니다.
     */
    fun arrow(pin: Pin, here: Geo.At, heading: Double?): String {
        val d = Geo.meters(here, pin.at)
        val toward = if (d <= HERE) pin.look else Geo.bearing(here, pin.at)
        if (toward == null) return "●"
        if (heading == null) return Geo.compass(toward)
        val rel = Geo.delta(heading, toward)
        return when {
            rel > -22.5 && rel <= 22.5 -> "↑"
            rel > 22.5 && rel <= 67.5 -> "↗"
            rel > 67.5 && rel <= 112.5 -> "→"
            rel > 112.5 && rel <= 157.5 -> "↘"
            rel > 157.5 || rel <= -157.5 -> "↓"
            rel > -157.5 && rel <= -112.5 -> "↙"
            rel > -112.5 && rel <= -67.5 -> "←"
            else -> "↖"
        }
    }

    fun far(m: Double): String = when {
        m <= HERE -> "여기"
        m < 1000 -> "${Math.round(m / 5) * 5}m"
        else -> "%.1fkm".format(m / 1000)
    }

    /** 목록의 한 줄: "↗ 35m  골목 안쪽 국숫집". */
    fun row(pin: Pin, here: Geo.At, heading: Double?, picked: Boolean): String =
        Lens.clip((if (picked) "▸" else " ") + arrow(pin, here, heading) + " " + far(Geo.meters(here, pin.at)).padEnd(6) + pin.text)

    /** 지금 정면에 있는 못인지. 박을 때 보던 쪽을 다시 보고 있으면 참입니다. */
    fun facing(pin: Pin, here: Geo.At, heading: Double?): Boolean {
        if (heading == null) return false
        val d = Geo.meters(here, pin.at)
        val toward = (if (d <= HERE) pin.look else Geo.bearing(here, pin.at)) ?: return false
        return kotlin.math.abs(Geo.delta(heading, toward)) <= 22.5
    }

    /**
     * 방금 가까이 온 못들. 한 번 알린 것은 한동안 다시 알리지 않습니다.
     * @param told 못마다 마지막으로 알린 때. @return 알릴 것들과 새 기록.
     */
    fun arrived(all: List<Pin>, here: Geo.At, acc: Double, told: Map<Long, Long>, now: Long): Pair<List<Pin>, Map<Long, Long>> {
        // 자리가 흐릿하면(오차 60m 넘게) 엉뚱한 못을 알리게 됩니다. 그때는 가만히 있습니다.
        if (acc > 60.0) return emptyList<Pin>() to told
        val hit = sorted(all, here, NEAR).filter { now - (told[it.id] ?: -QUIET_MS) >= QUIET_MS && now - it.made > 60_000 }
        if (hit.isEmpty()) return hit to told
        return hit to (told + hit.associate { it.id to now })
    }

    /** 며칠 전에 박았는지. */
    fun age(made: Long, now: Long): String {
        val d = (now - made) / 86_400_000L
        return when { d <= 0 -> "오늘"; d == 1L -> "어제"; d < 30 -> "${d}일 전"; d < 365 -> "${d / 30}달 전"; else -> "${d / 365}년 전" }
    }
}
