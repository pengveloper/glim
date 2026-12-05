package com.glim.hue

import com.glim.kit.Tint

/**
 * 색 이름 — 보는 것의 색을 말로.
 *
 * 색을 가려 보기 어려운 사람은 열두 명에 한 명쯤 있습니다(남성 기준). 옷을 맞춰 입을 때,
 * 전선 색을 볼 때, 익은 과일을 고를 때 누군가에게 물어봐야 합니다. 안경은 보는 곳을
 * 같이 보고 있으니, 가운데의 색을 이름으로 알려 줄 수 있습니다.
 *
 * 색 이름은 색상·채도·밝기로 정합니다. 주황이 어두우면 갈색, 빨강이 옅으면 분홍처럼
 * 사람이 실제로 부르는 이름을 따릅니다. 그리고 그 색이 무엇과 헷갈리기 쉬운지 덧붙입니다.
 */
object Hue {

    /** @param h 색상 0..360. @param s 채도 0..1. @param v 밝기 0..1. */
    data class Hsv(val h: Double, val s: Double, val v: Double)

    fun hsv(c: Tint.Rgb): Hsv {
        val r = c.r / 255.0; val g = c.g / 255.0; val b = c.b / 255.0
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        val h = when {
            d == 0.0 -> 0.0
            max == r -> 60 * (((g - b) / d) % 6)
            max == g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        return Hsv(if (h < 0) h + 360 else h, if (max == 0.0) 0.0 else d / max, max)
    }

    /** 사람이 부르는 색 이름. */
    fun name(c: Tint.Rgb): String {
        val (h, s, v) = hsv(c)
        if (v < 0.13) return "검정"
        if (s < 0.12) return when { v > 0.88 -> "흰색"; v > 0.62 -> "밝은 회색"; v > 0.32 -> "회색"; else -> "어두운 회색" }
        // 사람이 따로 이름 붙인 색들이 먼저입니다.
        if (h in 15.0..50.0 && v < 0.62 && s > 0.25) return if (v < 0.35) "고동색" else "갈색"
        if (h in 22.0..62.0 && s < 0.38 && v > 0.68) return "베이지"
        if (h in 50.0..80.0 && v < 0.55) return "카키"
        if ((h >= 325.0 || h < 18.0) && s < 0.55 && v > 0.72) return "분홍"
        if (h in 175.0..222.0 && s < 0.5 && v > 0.72) return "하늘색"
        if (h in 205.0..262.0 && v < 0.42) return "남색"
        val base = when {
            h < 14.0 || h >= 346.0 -> "빨강"
            h < 40.0 -> "주황"
            h < 66.0 -> "노랑"
            h < 92.0 -> "연두"
            h < 160.0 -> "초록"
            h < 196.0 -> "청록"
            h < 255.0 -> "파랑"
            h < 292.0 -> "보라"
            h < 325.0 -> "자주"
            else -> "분홍"
        }
        return when {
            v < 0.42 -> "어두운 $base"
            s < 0.38 && v > 0.7 -> "연한 $base"
            else -> base
        }
    }

    /** 색을 가려 보기 어려운 사람이 이 색과 자주 헷갈리는 색. 없으면 빈 글. */
    fun twins(name: String): String {
        val base = name.removePrefix("어두운 ").removePrefix("연한 ")
        return when (base) {
            "빨강" -> "초록·갈색"
            "초록" -> "빨강·갈색·주황"
            "갈색", "고동색" -> "초록·빨강"
            "주황" -> "연두·노랑"
            "연두" -> "노랑·주황"
            "노랑" -> "연두"
            "파랑" -> "보라"
            "보라" -> "파랑"
            "남색" -> "보라·검정"
            "분홍" -> "회색·하늘색"
            "하늘색" -> "분홍·회색"
            "청록" -> "회색·분홍"
            "카키" -> "갈색·회색"
            "자주" -> "파랑·어두운 회색"
            else -> ""
        }
    }

    fun hex(c: Tint.Rgb): String = "#%02X%02X%02X".format(c.r, c.g, c.b)

    /** 빛이 모자라거나 넘치면 색을 믿기 어렵습니다. @param luma 0..255. */
    fun light(luma: Double): String = when {
        luma < 35 -> "어두워서 색이 정확하지 않을 수 있습니다"
        luma > 235 -> "빛이 너무 세서 색이 날아갔습니다"
        else -> ""
    }

    /** 흔들리는 값을 가라앉힙니다: 최근 여덟 장의 평균. 크게 바뀌면 새로 시작합니다. */
    class Steady {
        private val last = ArrayList<Tint.Rgb>()
        fun feed(c: Tint.Rgb): Tint.Rgb {
            val cur = value()
            if (cur != null && kotlin.math.abs(cur.r - c.r) + kotlin.math.abs(cur.g - c.g) + kotlin.math.abs(cur.b - c.b) > 90) last.clear()
            last.add(c); if (last.size > 8) last.removeAt(0)
            return value()!!
        }
        fun value(): Tint.Rgb? = if (last.isEmpty()) null else Tint.Rgb(last.sumOf { it.r } / last.size, last.sumOf { it.g } / last.size, last.sumOf { it.b } / last.size)
    }
}
