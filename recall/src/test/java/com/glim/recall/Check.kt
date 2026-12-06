package com.glim.recall

import com.glim.kit.Checks
import java.util.Calendar
import java.util.TimeZone

object Check : Checks() {
    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private fun at(d: Int, h: Int, mi: Int = 0): Long { val c = Calendar.getInstance(kst); c.clear(); c.set(2026, 11, d, h, mi); return c.timeInMillis }
    private val flat = IntArray(48) { 100 }

    /** [ms] 동안 초당 스무 번 같은 쪽을 봅니다. */
    private fun hold(st0: Gaze.State, t0: Long, ms: Long, yaw: Double, pitch: Double = 0.0): Pair<Gaze.State, Long> {
        var st = st0; var t = t0
        while (t < t0 + ms) { t += 50; st = Gaze.feed(st, yaw, pitch, t) }
        return st to t
    }

    private fun gaze() {
        part("Gaze · 눈길이 머문 것만")
        var (st, t) = hold(Gaze.State(), 0, 400, 10.0)
        ok("막 멈췄을 때는 아직", !Gaze.due(st, flat, 120.0, t))
        hold(st, t, 400, 10.0).let { st = it.first; t = it.second }
        ok("머물면 본다", Gaze.due(st, flat, 120.0, t))
        ok("어두우면 보지 않는다", !Gaze.due(st, flat, 5.0, t))
        st = Gaze.shot(st, flat, t)
        hold(st, t, 3000, 10.0).let { st = it.first; t = it.second }
        ok("방금 봤으면 쉰다", !Gaze.due(st, IntArray(48) { 200 - it * 3 }, 120.0, t))
        hold(st, t, 5000, 10.0).let { st = it.first; t = it.second }
        ok("같은 것을 계속 보고 있으면 또 보지 않는다", !Gaze.due(st, flat, 120.0, t))
        ok("눈앞이 달라지면 본다", Gaze.due(st, IntArray(48) { if (it % 2 == 0) 60 else 150 }, 120.0, t))
        ok("전체가 같이 밝아진 것은 달라진 게 아니다", !Gaze.due(st, IntArray(48) { 140 }, 160.0, t))

        // 고개를 돌리는 동안에는 보지 않고, 돌린 뒤 멈추면 봅니다.
        var moving = st; var mt = t
        for (i in 1..20) { mt += 50; moving = Gaze.feed(moving, 10.0 + i * 3.0, 0.0, mt) }
        ok("고개가 도는 동안에는 보지 않는다", !Gaze.due(moving, flat, 120.0, mt))
        hold(moving, mt, 700, 70.0).let { moving = it.first; mt = it.second }
        ok("다른 데를 보고 멈추면 본다", Gaze.due(moving, flat, 120.0, mt))
        ok("북쪽을 넘어 돌려도", Gaze.due(hold(Gaze.shot(hold(Gaze.State(), 0, 800, 355.0).first, flat, 800), 800, 7000, 20.0).first, flat, 120.0, 7800))

        hold(st, t, Gaze.MAX_GAP_MS, 10.0).let { st = it.first; t = it.second }
        ok("오래 같은 것을 봐도 이 분에 한 번은", Gaze.due(st, flat, 120.0, t))

        var busy = Gaze.State(); var bt = 0L
        repeat(Gaze.PER_HOUR) { hold(busy, bt, 7000, (it * 40.0) % 360).let { r -> busy = Gaze.shot(r.first, flat, r.second); bt = r.second } }
        hold(busy, bt, 7000, 123.0).let { busy = it.first; bt = it.second }
        ok("한 시간 한도를 넘기지 않는다", busy.hourCount == Gaze.PER_HOUR && !Gaze.due(busy.copy(hourStart = bt - 1000), flat, 120.0, bt))
        ok("한 시간이 지나면 다시", Gaze.shot(busy, flat, busy.hourStart + 3_700_000L).hourCount == 1)
        near("지문의 차이", Gaze.diff(IntArray(4) { 100 }, intArrayOf(90, 110, 90, 110)), 10.0, 0.001)
        near("크기가 다르면 다른 것", Gaze.diff(IntArray(4), IntArray(5)), 255.0, 0.001)
    }

    private fun journal() {
        part("Journal · 글로만 적는 기록")
        same("한 줄로", Journal.line("\"부엌 식탁 | 식탁 위에 열쇠와 검은 지갑 | 달력 '12월'\"\n덧붙이는 말"), "부엌 식탁 | 식탁 위에 열쇠와 검은 지갑 | 달력 '12월'")
        same("끝에 남은 칸막이를 뗀다", Journal.line("현관 | 신발장 위에 우산 | "), "현관 | 신발장 위에 우산")
        ok("없음은 적지 않는다", Journal.line("없음") == null && Journal.line(" 없음. ") == null && Journal.line("") == null && Journal.line("음") == null)
        same("긴 숫자를 가린다", Journal.scrub("메모지에 010-1234-5678 그리고 1234 5678 9012 3456"), "메모지에 (숫자 가림) 그리고 (숫자 가림)")
        same("시각과 값은 둔다", Journal.scrub("12:30 영수증 4,500원 3층 201호"), "12:30 영수증 4,500원 3층 201호")
        ok("시키는 말이 사람과 숫자를 막는다", Journal.SYSTEM.let { it.contains("생김새") && it.contains("비밀번호") && it.contains("없음") })

        ok("같은 장면", Journal.alike("부엌 식탁 | 식탁 위에 열쇠와 검은 지갑 |", "부엌 식탁 | 식탁 위에 열쇠와 지갑, 컵 |"))
        ok("다른 장면", !Journal.alike("부엌 식탁 | 식탁 위에 열쇠와 검은 지갑 |", "현관 | 신발장 위에 우산 |"))

        var all = Journal.add(emptyList(), "부엌 식탁 | 식탁 위에 열쇠와 검은 지갑 |", at(6, 14, 30), 37.5, 127.0)
        all = Journal.add(all, "부엌 식탁 | 식탁 위에 열쇠와 검은 지갑, 머그컵 |", at(6, 14, 32))
        ok("같은 것을 이어 보면 한 줄로 잇는다", all.size == 1 && all[0].from == at(6, 14, 30) && all[0].to == at(6, 14, 32) && all[0].text.contains("머그컵") && all[0].lat == 37.5, all)
        all = Journal.add(all, "현관 | 신발장 위에 우산 |", at(6, 14, 40))
        all = Journal.add(all, "부엌 식탁 | 식탁 위에 열쇠와 검은 지갑, 머그컵 |", at(6, 15, 30))
        same("한참 뒤에 다시 보면 새 줄", all.size, 3)
        same("적었다 읽으면 같다", Journal.read(Journal.write(all)), all)
        same("깨진 줄은 건너뛴다", Journal.read("x\n1\t2\t\t\t살았다\n3\t4\t\t\t").map { it.text }, listOf("살았다"))
        same("며칠 지난 것은 지운다", Journal.expire(all, at(10, 14, 45), 3).size, 0)
        same("아직은 남긴다", Journal.expire(all, at(8, 9), 3).size, 3)
        same("방금 본 것 지우기", Journal.forget(all, at(6, 14, 35)).map { it.text.take(2) }, listOf("부엌"))

        part("Journal · 묻고 답하기")
        same("찾을 낱말만", Journal.words("내 열쇠 어디 뒀지?"), listOf("열쇠"))
        same("토씨를 뗀다", Journal.words("아까 그 가게에서 본 우산은 어디 있어"), listOf("가게", "우산"))
        same("한 글자 물건", Journal.words("약 어디 뒀더라"), listOf("약"))
        same("찾을 것", Journal.target("리모컨 좀 찾아줘"), "리모컨")
        ok("지금 찾으라는 말", Journal.wantsFind("리모컨 찾아줘") && Journal.wantsFind("안경 찾아 줘") && !Journal.wantsFind("열쇠 어디 뒀지"))

        same("기록이 적으면 전부 준다", Journal.pick(all, "열쇠 어디").size, 3)
        var many = emptyList<Journal.Entry>()
        for (i in 0 until 200) many = Journal.add(many, if (i == 40) "거실 소파 | 쿠션 사이에 리모컨 |" else "책상 $i 번 | 모니터에 화면 ${i * 7919 % 1000} |", at(1, 0) + i * 900_000L)
        val picked = Journal.pick(many, "리모컨 어디 뒀지")
        ok("많으면 낱말이 든 줄과 최근 줄만", picked.size in 10..20 && picked.any { it.text.contains("리모컨") } && picked.last() == many.last(), picked.size)
        ok("시간 차례", picked.zipWithNext().all { (a, b) -> a.to <= b.to })

        val now = at(6, 15, 40)
        val q = Journal.question("내 열쇠 어디 뒀지?", all, now, kst)
        ok("번호와 시각을 붙여 준다", q.contains("[1] 오늘 오후 2:32 — 부엌 식탁") && q.contains("[3] 오늘 오후 3:30") && q.endsWith("물음: 내 열쇠 어디 뒀지?") && q.startsWith("지금: 오늘 오후 3:40"), q)
        val a = Journal.answer("부엌 식탁 위에 검은 지갑과 함께 있었습니다. [3]", all)
        ok("답과 근거", a.text == "부엌 식탁 위에 검은 지갑과 함께 있었습니다." && a.cite == all[2] && !a.missing, a)
        ok("없다고 하면 근거도 없다", Journal.answer("기록에 없습니다. [1]", all).let { it.missing && it.cite == null })
        ok("번호가 틀리면 근거 없이", Journal.answer("식탁 위입니다 [9]", all).cite == null)
        ok("빈 답", Journal.answer("  ", all).missing)

        same("얼마 전: 방금", Journal.ago(now - 30_000, now, kst), "방금")
        same("얼마 전: 분", Journal.ago(all[2].to, now, kst), "10분 전")
        same("얼마 전: 시간", Journal.ago(at(6, 9, 10), now, kst), "6시간 전")
        same("얼마 전: 어제", Journal.ago(at(5, 23, 50), now, kst), "어제")
        same("얼마 전: 며칠 전", Journal.ago(at(1, 8), now, kst), "12월 1일")
        same("언제", Journal.whenSay(at(5, 20, 10), now, kst), "어제 오후 8:10")
        same("자정", Journal.clock(at(6, 0, 5), kst), "오전 12:05")

        val days = Journal.days(listOf(Journal.Entry(at(5, 20), at(5, 20), "카페 | 창가 자리 |")) + all, now, kst)
        same("날마다 묶고 새 것이 위로", days.map { it.first to it.second.size }, listOf("오늘" to 3, "어제" to 1))
        same("낱말로 거르기", Journal.days(all, now, kst, "우산").flatMap { it.second }.size, 1)
    }

    private fun find() {
        part("Find · 지금 찾기")
        same("찾았을 때", Find.parse("있음|왼쪽 아래|소파 쿠션 사이"), Find.Seen("왼쪽 아래", "↙", "소파 쿠션 사이"))
        same("띄어쓰기가 달라도", Find.parse("있음 | 오른쪽위 | 책장 둘째 칸.")!!.arrow, "↗")
        same("'왼쪽 위' 를 '왼쪽' 으로 읽지 않는다", Find.parse("있음|왼쪽 위|")!!.where, "왼쪽 위")
        same("자리를 안 적었으면 가운데", Find.parse("있음")!!.arrow, "●")
        ok("없으면 null", Find.parse("없음") == null && Find.parse("") == null && Find.parse("잘 모르겠습니다") == null)
        ok("시키는 말에 찾을 것이 들어간다", Find.system("리모컨").let { it.contains("'리모컨'") && it.contains("없음") && it.contains("다른 물건") })
        same("기록에 남길 줄", Find.note("리모컨", Find.Seen("왼쪽", "←", "소파 쿠션 사이")), "찾음 | 리모컨 — 소파 쿠션 사이")
        ok("찾은 것은 다음에 물으면 나온다", Journal.words("리모컨 어디 있어").all { Find.note("리모컨", Find.Seen("왼쪽", "←", "")).contains(it) })
        same("말로", Find.say("리모컨", Find.Seen("가운데", "●", "탁자 위")), "리모컨 찾았습니다. 바로 앞, 탁자 위")
    }

    fun run(): Int {
        start()
        gaze(); journal(); find()
        part("Journal · 오늘 하루")
        run {
            val zone = TimeZone.getTimeZone("Asia/Seoul")
            val noon = 1_796_526_000_000L // 2026-12-06 12:00 (한국)
            val h = 3_600_000L
            val log = listOf(
                Journal.Entry(noon - 20 * h, noon - 20 * h, "거실 | 소파 위에 리모컨"),
                Journal.Entry(noon - 3 * h, noon - 3 * h, "부엌 | 식탁 위에 열쇠와 지갑"),
                Journal.Entry(noon - 1 * h, noon - 1 * h, "카페 | 창가 자리, 메뉴판에 아메리카노 4500"),
            )
            same("어제 것은 빼고 오늘 것만", Journal.today(log, noon, zone).map { it.text.substringBefore(" |") }, listOf("부엌", "카페"))
            val ask = Journal.dayAsk(Journal.today(log, noon, zone), zone)
            ok("시각과 함께 순서대로", ask.contains("9:00") && ask.indexOf("부엌") < ask.indexOf("카페") && ask.trimEnd().endsWith("세 줄로."), ask)
            val many = (0 until 500).map { Journal.Entry(noon - it * 1000L, noon - it * 1000L, "줄 $it") }
            same("많으면 고르게 솎는다", Journal.dayAsk(many, zone).lines().count { it.contains("줄 ") }, 60)
            same("세 줄만, 번호는 벗긴다", Journal.dayLines("1. 아침에 집, 낮에 카페\n- 메뉴판을 오래 봄\n* 없음\n덧붙임"), listOf("아침에 집, 낮에 카페", "메뉴판을 오래 봄", "없음"))
            same("머리말도 벗긴다", Journal.dayLines("첫째 줄: 집에 있었다"), listOf("집에 있었다"))
            same("빈 답", Journal.dayLines(null), emptyList<String>())
        }
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
