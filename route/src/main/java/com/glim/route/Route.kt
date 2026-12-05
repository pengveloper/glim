package com.glim.route

import com.glim.kit.Geo

/**
 * 경로 한 벌 — 꺾이는 자리들의 줄.
 *
 * 지도를 그리지 않으므로 경로에서 쓰는 것은 **다음에 할 한 가지**뿐입니다. 어디서,
 * 어느 쪽으로, 길 이름이 뭔지. 그래서 여기 들어 있는 것도 그게 전부입니다.
 *
 * 경로를 어디서 받아 오든(OSRM·Valhalla·다른 무엇) 이 모양으로 바꿔 넣으면 안내는
 * 그대로 돕니다. 받아 오는 쪽은 안경 쪽에 있고, 여기는 순수 코틀린이라 기기 없이 시험합니다.
 */
object Route {

    /** 할 일. 안경에서는 이 중 하나를 큰 화살표 하나로 그립니다. */
    enum class Turn {
        DEPART, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT,
        SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN, ROUNDABOUT,
        CROSSING, STAIRS, ARRIVE,
    }

    /**
     * 한 단계. [meters] 는 이 단계를 걷는 거리이고, [at] 은 이 단계가 **끝나는**
     * 자리 — 곧 꺾는 자리입니다. [path] 는 이 단계를 걷는 길입니다.
     */
    data class Step(
        val turn: Turn,
        /** 꺾고 나서 들어서는 길 이름. 모르면 빈 글. */
        val name: String,
        val meters: Double,
        val at: Geo.At,
        val path: List<Geo.At> = emptyList(),
        /** 회전 교차로에서 몇 번째 출구인지. 아니면 0. */
        val exit: Int = 0,
    )

    data class Trip(
        val steps: List<Step>,
        val dest: String,
        val meters: Double,
        val seconds: Int = 0,
    ) {
        /** 모든 단계의 길을 하나로 이은 줄. 이탈 판정은 이걸로 합니다. */
        val line: List<Geo.At> by lazy {
            val out = ArrayList<Geo.At>()
            for (s in steps) for (p in s.path) if (out.isEmpty() || out.last() != p) out.add(p)
            out
        }

        fun isEmpty(): Boolean = steps.isEmpty() || line.size < 2
    }

    // ---- 폴리라인 ----

    /**
     * 구글·OSRM 이 쓰는 눌린 폴리라인을 풉니다. [factor] 는 자릿수 — OSRM 기본은 1e6,
     * 구글과 OSRM 의 `polyline` 꼴은 1e5 입니다.
     *
     * 좌표를 그대로 주고받으면 한 경로가 수십 킬로바이트입니다. 안경의 Wi-Fi 를 아끼려고
     * 눌러서 받습니다.
     */
    fun decode(s: String, factor: Double = 1e5): List<Geo.At> {
        val out = ArrayList<Geo.At>()
        var i = 0
        var lat = 0
        var lon = 0
        while (i < s.length) {
            var shift = 0
            var result = 0
            var b: Int
            do {
                if (i >= s.length) return out
                b = s[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1

            shift = 0
            result = 0
            do {
                if (i >= s.length) return out
                b = s[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lon += if (result and 1 != 0) (result shr 1).inv() else result shr 1

            out.add(Geo.At(lat / factor, lon / factor))
        }
        return out
    }

    // ---- 이름 붙이기 ----

    /**
     * 경로 서비스가 주는 말(`turn`/`left`, `roundabout` …)을 할 일로 옮깁니다.
     * 모르는 말이 오면 직진으로 둡니다 — 틀린 화살표를 그리느니 아무것도 안 그리는 편이 낫습니다.
     */
    fun turnOf(type: String?, modifier: String?): Turn {
        val t = type.orEmpty().lowercase().trim()
        val m = modifier.orEmpty().lowercase().trim()
        if (t == "depart") return Turn.DEPART
        if (t == "arrive") return Turn.ARRIVE
        if (t.contains("roundabout") || t.contains("rotary")) return Turn.ROUNDABOUT
        return when (m) {
            "left" -> Turn.LEFT
            "right" -> Turn.RIGHT
            "slight left" -> Turn.SLIGHT_LEFT
            "slight right" -> Turn.SLIGHT_RIGHT
            "sharp left" -> Turn.SHARP_LEFT
            "sharp right" -> Turn.SHARP_RIGHT
            "uturn" -> Turn.UTURN
            "straight" -> Turn.STRAIGHT
            else -> Turn.STRAIGHT
        }
    }

    /**
     * Valhalla 가 주는 숫자 코드를 할 일로 옮깁니다. 걷는 경로를 제대로 내주는 쪽이라
     * 기본으로 씁니다. 숫자는 Valhalla 의 `maneuver.type` 입니다.
     */
    fun turnOfCode(code: Int): Turn = when (code) {
        1, 2, 3 -> Turn.DEPART
        4, 5, 6 -> Turn.ARRIVE
        7, 8, 17, 22 -> Turn.STRAIGHT
        9, 18, 24 -> Turn.SLIGHT_RIGHT
        10, 19, 25 -> Turn.RIGHT
        11 -> Turn.SHARP_RIGHT
        12, 13 -> Turn.UTURN
        14 -> Turn.SHARP_LEFT
        15, 20, 21 -> Turn.LEFT
        16, 23 -> Turn.SLIGHT_LEFT
        26, 27 -> Turn.ROUNDABOUT
        36, 37 -> Turn.STAIRS
        else -> Turn.STRAIGHT
    }

    /** 왼쪽으로 도는 일인지. 화살표를 뒤집는 데 씁니다. */
    fun isLeft(t: Turn): Boolean =
        t == Turn.LEFT || t == Turn.SLIGHT_LEFT || t == Turn.SHARP_LEFT

    fun isRight(t: Turn): Boolean =
        t == Turn.RIGHT || t == Turn.SLIGHT_RIGHT || t == Turn.SHARP_RIGHT

    /** 꺾는 일인지. 직진·출발·도착은 아닙니다. 안내를 언제 말할지 고르는 데 씁니다. */
    fun isTurn(t: Turn): Boolean = isLeft(t) || isRight(t) || t == Turn.UTURN || t == Turn.ROUNDABOUT

    /**
     * 단계들의 길이 비어 있으면 끝점만으로 채웁니다. 어떤 서비스는 단계마다 길을
     * 주지 않습니다. 그래도 이탈 판정은 돌아가야 합니다.
     */
    fun fill(steps: List<Step>, from: Geo.At): List<Step> {
        var prev = from
        return steps.map { s ->
            val filled = if (s.path.size >= 2) s.path else listOf(prev, s.at)
            prev = s.at
            s.copy(path = filled)
        }
    }
}
