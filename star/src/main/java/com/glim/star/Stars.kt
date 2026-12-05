package com.glim.star

import com.glim.kit.Geo
import com.glim.kit.Sky
import kotlin.math.abs

/**
 * 별 — 고개를 들면 이름이 뜹니다.
 *
 * 별자리 앱은 휴대폰을 하늘로 들어야 합니다. 밝은 화면이 눈을 부시게 해서 별이 덜 보이고,
 * 팔이 아픕니다. 안경은 이미 눈앞에 있고, 초록 글씨 몇 자는 밤눈을 덜 해칩니다.
 *
 * 맨눈으로 찾기 좋은 밝은 별 쉰 개 남짓과 해, 달, 다섯 행성을 압니다.
 */
object Stars {

    /** @param ra 적경(시). @param dec 적위(도). 2000년 기준. @param mag 겉보기 밝기 — 작을수록 밝습니다. */
    data class Star(val name: String, val group: String, val ra: Double, val dec: Double, val mag: Double)

    val ALL = listOf(
        Star("시리우스", "큰개자리 · 밤하늘에서 가장 밝은 별", 6.7525, -16.716, -1.46),
        Star("카노푸스·노인성", "용골자리 · 남쪽 지평선에 겨우", 6.3992, -52.696, -0.74),
        Star("아르크투루스", "목동자리 · 봄의 주황 별", 14.2610, 19.182, -0.05),
        Star("베가·직녀성", "거문고자리 · 여름의 대삼각형", 18.6156, 38.784, 0.03),
        Star("카펠라", "마차부자리", 5.2782, 45.998, 0.08),
        Star("리겔", "오리온자리 · 오른발", 5.2423, -8.202, 0.13),
        Star("프로키온", "작은개자리 · 겨울의 대삼각형", 7.6550, 5.225, 0.34),
        Star("베텔게우스", "오리온자리 · 왼쪽 어깨의 붉은 별", 5.9195, 7.407, 0.42),
        Star("알타이르·견우성", "독수리자리 · 여름의 대삼각형", 19.8464, 8.868, 0.77),
        Star("알데바란", "황소자리 · 황소의 눈", 4.5987, 16.509, 0.85),
        Star("안타레스", "전갈자리 · 전갈의 심장", 16.4901, -26.432, 0.96),
        Star("스피카", "처녀자리", 13.4199, -11.161, 0.97),
        Star("폴룩스", "쌍둥이자리", 7.7553, 28.026, 1.14),
        Star("포말하우트", "남쪽물고기자리 · 가을의 외로운 별", 22.9608, -29.622, 1.16),
        Star("데네브", "백조자리 · 여름의 대삼각형", 20.6905, 45.280, 1.25),
        Star("레굴루스", "사자자리 · 사자의 심장", 10.1395, 11.967, 1.35),
        Star("카스토르", "쌍둥이자리", 7.5767, 31.888, 1.58),
        Star("벨라트릭스", "오리온자리 · 오른쪽 어깨", 5.4189, 6.350, 1.64),
        Star("엘나트", "황소자리 · 뿔 끝", 5.4382, 28.608, 1.65),
        Star("알닐람", "오리온자리 · 허리띠 가운데", 5.6036, -1.202, 1.69),
        Star("알니타크", "오리온자리 · 허리띠 왼쪽", 5.6793, -1.943, 1.77),
        Star("민타카", "오리온자리 · 허리띠 오른쪽", 5.5334, -0.299, 2.23),
        Star("사이프", "오리온자리 · 왼발", 5.7959, -9.670, 2.09),
        Star("알리오스", "큰곰자리 · 북두칠성", 12.9005, 55.960, 1.77),
        Star("두베", "큰곰자리 · 북두칠성 국자 끝", 11.0621, 61.751, 1.79),
        Star("메라크", "큰곰자리 · 북두칠성 국자 끝", 11.0307, 56.382, 2.37),
        Star("페크다", "큰곰자리 · 북두칠성", 11.8972, 53.695, 2.44),
        Star("메그레즈", "큰곰자리 · 북두칠성", 12.2571, 57.033, 3.31),
        Star("미자르", "큰곰자리 · 북두칠성 손잡이", 13.3988, 54.925, 2.04),
        Star("알카이드", "큰곰자리 · 북두칠성 손잡이 끝", 13.7923, 49.313, 1.86),
        Star("북극성", "작은곰자리 · 언제나 북쪽", 2.5303, 89.264, 1.98),
        Star("코카브", "작은곰자리", 14.8451, 74.156, 2.08),
        Star("미르파크", "페르세우스자리", 3.4054, 49.861, 1.79),
        Star("알골", "페르세우스자리 · 밝기가 변하는 별", 3.1361, 40.956, 2.10),
        Star("알헤나", "쌍둥이자리", 6.6285, 16.399, 1.93),
        Star("멘칼리난", "마차부자리", 5.9921, 44.947, 1.90),
        Star("하말", "양자리", 2.1196, 23.462, 2.00),
        Star("알페라츠", "안드로메다자리 · 가을의 대사각형", 0.1398, 29.090, 2.06),
        Star("미라크", "안드로메다자리", 1.1622, 35.621, 2.05),
        Star("마르카브", "페가수스자리 · 가을의 대사각형", 23.0793, 15.205, 2.49),
        Star("셰아트", "페가수스자리 · 가을의 대사각형", 23.0629, 28.083, 2.42),
        Star("알게니브", "페가수스자리 · 가을의 대사각형", 0.2206, 15.184, 2.83),
        Star("셰다르", "카시오페이아자리", 0.6751, 56.537, 2.23),
        Star("카프", "카시오페이아자리", 0.1530, 59.150, 2.27),
        Star("데네볼라", "사자자리 · 꼬리", 11.8177, 14.572, 2.14),
        Star("알파르드", "바다뱀자리", 9.4598, -8.659, 1.98),
        Star("라스알하게", "뱀주인자리", 17.5822, 12.560, 2.07),
        Star("샤울라", "전갈자리 · 꼬리의 독침", 17.5601, -37.104, 1.63),
        Star("눈키", "궁수자리", 18.9211, -26.297, 2.02),
        Star("사드르", "백조자리 · 십자의 가운데", 20.3705, 40.257, 2.20),
        Star("알비레오", "백조자리 · 부리의 쌍둥이 별", 19.5120, 27.960, 3.10),
    )

    enum class Kind { SUN, MOON, PLANET, STAR }

    data class Body(val name: String, val note: String, val kind: Kind, val mag: Double, val at: Sky.Look)

    private val PLANET_MAG = mapOf(Sky.Planet.MERCURY to 0.0, Sky.Planet.VENUS to -4.2, Sky.Planet.MARS to 0.6, Sky.Planet.JUPITER to -2.3, Sky.Planet.SATURN to 0.8)
    private val PLANET_NOTE = mapOf(Sky.Planet.MERCURY to "해 곁에서만 잠깐 보입니다", Sky.Planet.VENUS to "샛별 · 개밥바라기",
        Sky.Planet.MARS to "붉은 행성", Sky.Planet.JUPITER to "가장 큰 행성 · 깜빡이지 않습니다", Sky.Planet.SATURN to "고리의 행성")

    /** 지금 하늘 전부. 지평선 아래 있는 것도 들어 있습니다. */
    fun sky(lat: Double, lon: Double, ms: Long): List<Body> {
        val d = Sky.days(ms)
        val out = ArrayList<Body>()
        out.add(Body("해", "", Kind.SUN, -26.7, Sky.look(Sky.sun(d), lat, lon, d)))
        val (lit, _) = Sky.moonLit(d)
        out.add(Body("달", Sky.moonName(d) + " · ${Math.round(lit * 100)}%", Kind.MOON, -12.0 + (1 - lit) * 6, Sky.moonLook(lat, lon, d)))
        for (p in Sky.Planet.values()) out.add(Body(p.say, PLANET_NOTE[p]!!, Kind.PLANET, PLANET_MAG[p]!!, Sky.look(Sky.planet(p, d), lat, lon, d)))
        for (s in ALL) out.add(Body(s.name, s.group, Kind.STAR, s.mag, Sky.look(Sky.precess(Sky.Eq(s.ra * 15, s.dec), d), lat, lon, d)))
        return out
    }

    /** 지금 떠 있는 것을 밝은 차례로. 지평선 근처는 뿌옇고 건물에 가려서 뺍니다. */
    fun up(all: List<Body>, min: Double = 8.0): List<Body> = all.filter { it.at.alt >= min && it.kind != Kind.SUN }.sortedBy { it.mag }

    /** 보는 쪽에서 가장 그럴듯한 것. 가깝고 밝을수록 앞섭니다. */
    fun nearest(all: List<Body>, look: Sky.Look, within: Double = 9.0): Body? =
        all.filter { it.at.alt > 0 && Sky.apart(it.at, look) <= within }
            .minByOrNull { Sky.apart(it.at, look) + 0.9 * it.mag.coerceIn(-3.0, 3.5) }

    /** 그 높이에 떠 있는 밝은 것들. 방위를 모를 때 "지금 보는 게 이 중 무엇인가요" 로 씁니다. */
    fun atHeight(all: List<Body>, pitch: Double, tol: Double = 5.0): List<Body> =
        all.filter { abs(it.at.alt - pitch) <= tol && it.mag <= 1.7 && it.at.alt > 5 }.sortedBy { it.mag }.take(6)

    /** 거기까지 고개를 어떻게 움직일지. */
    fun guide(from: Sky.Look, to: Sky.Look): String {
        if (Sky.apart(from, to) <= 4.0) return "거기입니다"
        val turn = Geo.delta(from.az, to.az); val lift = to.alt - from.alt
        val parts = ArrayList<String>()
        if (abs(turn) >= 3) parts.add((if (turn > 0) "오른쪽 " else "왼쪽 ") + "${Math.round(abs(turn))}°")
        if (abs(lift) >= 3) parts.add((if (lift > 0) "위로 " else "아래로 ") + "${Math.round(abs(lift))}°")
        return parts.joinToString(" · ").ifEmpty { "거기입니다" }
    }

    /** 하늘이 얼마나 어두운지. 해의 높이로. */
    fun dark(sunAlt: Double): String = when {
        sunAlt > -0.833 -> "낮입니다. 별은 저기 있지만 보이지 않습니다"
        sunAlt > -6 -> "해가 막 졌습니다. 밝은 행성부터 보입니다"
        sunAlt > -12 -> "어스름입니다. 밝은 별이 보입니다"
        else -> ""
    }

    fun where(l: Sky.Look): String =
        if (l.alt < 0) "지평선 아래" else "${Geo.compass(l.az)}쪽 · 높이 ${Math.round(l.alt)}°"

    fun bright(mag: Double): String = when {
        mag < -3 -> "아주 밝음"; mag < 0.5 -> "밝음"; mag < 1.6 -> "잘 보임"; mag < 2.6 -> "보통"; else -> "어두운 편"
    }
}
