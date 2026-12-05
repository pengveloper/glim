package com.glim.route

import com.glim.kit.Geo
import kotlin.math.abs

/**
 * 순수 로직만 돌려 보는 확인용 실행기. 안드로이드 SDK 없이 `kotlinc` 만으로 돌아갑니다.
 */
object Check {

    private var pass = 0
    private var fail = 0

    private fun ok(what: String, cond: Boolean, got: Any? = null) {
        if (cond) pass++ else { fail++; println("  FAIL  $what" + if (got != null) "  (받은 값: $got)" else "") }
    }

    private fun near(what: String, a: Double, b: Double, slack: Double) {
        if (abs(a - b) <= slack) pass++
        else { fail++; println("  FAIL  $what  (받은 값: $a, 바란 값: $b ±$slack)") }
    }

    fun run(): Int {
        pass = 0; fail = 0
        geo(); poly(); guide(); say(); arrow()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    // 서울 서대문구 독립문역 둘레의 실제 좌표로 잽니다.
    private val 독립문 = Geo.At(37.5745, 126.9590)
    private val 영천시장 = Geo.At(37.5756, 126.9615)
    private val 서대문역 = Geo.At(37.5660, 126.9668)

    private fun geo() {
        println("Geo · 거리와 방위")

        near("같은 자리는 0 m", Geo.meters(독립문, 독립문), 0.0, 0.001)
        // 독립문 ↔ 영천시장은 걸어서 3분 거리입니다.
        near("가까운 두 점", Geo.meters(독립문, 영천시장), 245.0, 25.0)
        near("1 km 쯤 떨어진 두 점", Geo.meters(독립문, 서대문역), 1180.0, 120.0)

        // 위도 1도 = 약 111 km
        near("위도 1도", Geo.meters(Geo.At(0.0, 0.0), Geo.At(1.0, 0.0)), 111195.0, 200.0)
        // 적도에서 경도 1도도 비슷
        near("적도 경도 1도", Geo.meters(Geo.At(0.0, 0.0), Geo.At(0.0, 1.0)), 111195.0, 200.0)
        // 위도 60도에서 경도 1도는 절반
        near("위도 60도 경도 1도", Geo.meters(Geo.At(60.0, 0.0), Geo.At(60.0, 1.0)), 55597.0, 200.0)

        near("정북", Geo.bearing(Geo.At(0.0, 0.0), Geo.At(1.0, 0.0)), 0.0, 0.1)
        near("정동", Geo.bearing(Geo.At(0.0, 0.0), Geo.At(0.0, 1.0)), 90.0, 0.1)
        near("정남", Geo.bearing(Geo.At(1.0, 0.0), Geo.At(0.0, 0.0)), 180.0, 0.1)
        near("정서", Geo.bearing(Geo.At(0.0, 1.0), Geo.At(0.0, 0.0)), 270.0, 0.1)

        near("음수 방위를 접는다", Geo.norm(-90.0), 270.0, 0.001)
        near("한 바퀴 넘는 방위", Geo.norm(450.0), 90.0, 0.001)
        near("북을 지나는 차이는 짧은 쪽으로", Geo.delta(350.0, 10.0), 20.0, 0.001)
        near("반대로도", Geo.delta(10.0, 350.0), -20.0, 0.001)
        near("정반대", abs(Geo.delta(0.0, 180.0)), 180.0, 0.001)

        // 길에서 벗어난 거리
        val 길 = listOf(Geo.At(37.5700, 126.9600), Geo.At(37.5700, 126.9700))
        near("길 위에 있으면 0", Geo.offLine(Geo.At(37.5700, 126.9650), 길), 0.0, 1.0)
        // 위도 0.0009도 ≈ 100 m 북쪽
        near("100 m 벗어남", Geo.offLine(Geo.At(37.5709, 126.9650), 길), 100.0, 5.0)
        ok("빈 길은 아주 먼 값", Geo.offLine(독립문, emptyList()) > 1e9)

        // 길 위 자리 찾기
        val len = Geo.length(길)
        near("길 길이", len, 883.0, 40.0)
        val mid = Geo.snap(Geo.At(37.5700, 126.9650), 길)
        near("가운데쯤", mid.along, len / 2, 20.0)
        near("가운데는 안 벗어남", mid.off, 0.0, 1.0)
        val before = Geo.snap(Geo.At(37.5700, 126.9500), 길)
        near("길 앞쪽은 0에 붙는다", before.along, 0.0, 1.0)

        near("길 위 지점", Geo.meters(Geo.pointAt(길, 0.0)!!, 길[0]), 0.0, 0.5)
        near("길 끝을 넘으면 끝점", Geo.meters(Geo.pointAt(길, len + 500)!!, 길[1]), 0.0, 0.5)
        near("길의 진행 방위는 동쪽", Geo.heading(길, 10.0)!!, 90.0, 1.0)

        ok("짧은 거리는 5 m 단위", Geo.say(7.0) == "5 m", Geo.say(7.0))
        ok("보통 거리는 10 m 단위", Geo.say(83.0) == "80 m" || Geo.say(83.0) == "90 m", Geo.say(83.0))
        ok("1 km 넘으면 소수 한 자리", Geo.say(1240.0) == "1.2 km", Geo.say(1240.0))
        ok("10 km 넘으면 정수", Geo.say(12400.0) == "12 km", Geo.say(12400.0))

        ok("북", Geo.compass(0.0) == "북")
        ok("북동", Geo.compass(45.0) == "북동")
        ok("북으로 되감기", Geo.compass(359.0) == "북", Geo.compass(359.0))
        ok("남서", Geo.compass(225.0) == "남서")
    }

    private fun poly() {
        println("Route · 폴리라인과 이름")

        // 구글 문서의 본보기: (38.5,-120.2) (40.7,-120.95) (43.252,-126.453)
        val pts = Route.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        ok("점 세 개", pts.size == 3, pts.size)
        near("첫 점 위도", pts[0].lat, 38.5, 0.0001)
        near("첫 점 경도", pts[0].lon, -120.2, 0.0001)
        near("끝 점 위도", pts[2].lat, 43.252, 0.0001)
        near("끝 점 경도", pts[2].lon, -126.453, 0.0001)
        ok("빈 글은 빈 줄", Route.decode("").isEmpty())
        ok("깨진 글에도 안 터진다", Route.decode("_p~iF~ps").size <= 1)

        ok("출발", Route.turnOf("depart", null) == Route.Turn.DEPART)
        ok("도착", Route.turnOf("arrive", "left") == Route.Turn.ARRIVE)
        ok("좌회전", Route.turnOf("turn", "left") == Route.Turn.LEFT)
        ok("비스듬히 오른쪽", Route.turnOf("turn", "slight right") == Route.Turn.SLIGHT_RIGHT)
        ok("회전 교차로", Route.turnOf("roundabout", "right") == Route.Turn.ROUNDABOUT)
        ok("모르는 말은 직진", Route.turnOf("mystery", "sideways") == Route.Turn.STRAIGHT)
        ok("빈 값도 직진", Route.turnOf(null, null) == Route.Turn.STRAIGHT)

        ok("코드 출발", Route.turnOfCode(1) == Route.Turn.DEPART && Route.turnOfCode(3) == Route.Turn.DEPART)
        ok("코드 도착", Route.turnOfCode(4) == Route.Turn.ARRIVE && Route.turnOfCode(6) == Route.Turn.ARRIVE)
        ok("코드 좌회전", Route.turnOfCode(15) == Route.Turn.LEFT)
        ok("코드 우회전", Route.turnOfCode(10) == Route.Turn.RIGHT)
        ok("코드 되돌아가기", Route.turnOfCode(12) == Route.Turn.UTURN && Route.turnOfCode(13) == Route.Turn.UTURN)
        ok("코드 회전 교차로", Route.turnOfCode(26) == Route.Turn.ROUNDABOUT)
        ok("코드 계단", Route.turnOfCode(36) == Route.Turn.STAIRS)
        ok("모르는 코드는 직진", Route.turnOfCode(999) == Route.Turn.STRAIGHT)

        ok("왼쪽 가리기", Route.isLeft(Route.Turn.SHARP_LEFT) && !Route.isLeft(Route.Turn.RIGHT))
        ok("오른쪽 가리기", Route.isRight(Route.Turn.SLIGHT_RIGHT))
        ok("직진은 꺾는 게 아니다", !Route.isTurn(Route.Turn.STRAIGHT))
        ok("회전 교차로는 꺾는 것", Route.isTurn(Route.Turn.ROUNDABOUT))

        val bare = listOf(
            Route.Step(Route.Turn.LEFT, "통일로", 100.0, 영천시장),
            Route.Step(Route.Turn.ARRIVE, "", 50.0, 서대문역),
        )
        val filled = Route.fill(bare, 독립문)
        ok("길이 없으면 끝점으로 채운다", filled.all { it.path.size == 2 }, filled.map { it.path.size })
        ok("앞 단계 끝이 다음 단계 시작", filled[1].path[0] == 영천시장)
    }

    // ---- 시험용 경로: 동쪽으로 200 m 걷고 좌회전해 북쪽으로 200 m ----

    private fun trip(): Route.Trip {
        val a = Geo.At(37.5700, 126.9600)
        val b = Geo.At(37.5700, 126.96227)   // 약 200 m 동쪽
        val c = Geo.At(37.57180, 126.96227)  // 약 200 m 북쪽
        val leg1 = listOf(a, b)
        val leg2 = listOf(b, c)
        return Route.Trip(
            steps = listOf(
                Route.Step(Route.Turn.LEFT, "통일로", Geo.length(leg1), b, leg1),
                Route.Step(Route.Turn.ARRIVE, "도착지", Geo.length(leg2), c, leg2),
            ),
            dest = "도착지",
            meters = Geo.length(leg1) + Geo.length(leg2),
        )
    }

    private fun guide() {
        println("Guide · 어디쯤 왔나")

        val t = trip()
        near("경로 전체 길이", Geo.length(t.line), 400.0, 25.0)
        ok("비지 않았다", !t.isEmpty())
        ok("빈 경로는 비었다고 한다", Route.Trip(emptyList(), "", 0.0).isEmpty())

        // 출발점
        var st = Guide.onFix(t, Guide.State(), Guide.Fix(Geo.At(37.5700, 126.9600), acc = 5.0))
        ok("출발하면 안내 시작", st.stage == Guide.Stage.GO, st.stage)
        ok("첫 단계", st.step == 0, st.step)
        near("첫 회전까지 200 m", st.toTurn, 200.0, 20.0)
        near("목적지까지 400 m", st.toEnd, 400.0, 30.0)

        // 절반쯤 걸어감
        st = Guide.onFix(t, st, Guide.Fix(Geo.At(37.5700, 126.96113), acc = 5.0))
        near("회전까지 100 m", st.toTurn, 100.0, 20.0)
        ok("아직 첫 단계", st.step == 0)

        // 모퉁이를 돌아 북쪽으로
        st = Guide.onFix(t, st, Guide.Fix(Geo.At(37.57090, 126.96227), acc = 5.0))
        ok("둘째 단계로 넘어감", st.step == 1, st.step)
        near("도착까지 100 m", st.toEnd, 100.0, 25.0)

        // GPS 가 튀어 앞 구간에 붙어도 뒤로 가지 않는다
        val jumped = Guide.onFix(t, st, Guide.Fix(Geo.At(37.5700, 126.9605), acc = 5.0))
        ok("단계가 뒤로 가지 않는다", jumped.step == 1, jumped.step)

        // 도착
        st = Guide.onFix(t, st, Guide.Fix(Geo.At(37.57179, 126.96227), acc = 5.0))
        ok("도착으로 바뀐다", st.stage == Guide.Stage.ARRIVED, st.stage)

        // 이탈: 한 번 튄 것은 넘기고, 이어서 벗어나야 인정
        var off = Guide.onFix(t, Guide.State(), Guide.Fix(Geo.At(37.5700, 126.9600), acc = 5.0))
        val 멀리 = Geo.At(37.5730, 126.9605)   // 길에서 300 m 넘게 북쪽
        off = Guide.onFix(t, off, Guide.Fix(멀리, acc = 5.0))
        ok("한 번은 안 벗어난 것으로", off.stage != Guide.Stage.OFF, off.stage)
        ok("벗어난 횟수를 센다", off.streak == 1, off.streak)
        off = Guide.onFix(t, off, Guide.Fix(멀리, acc = 5.0))
        off = Guide.onFix(t, off, Guide.Fix(멀리, acc = 5.0))
        ok("세 번 이어지면 벗어남", off.stage == Guide.Stage.OFF, off.stage)
        off = Guide.onFix(t, off, Guide.Fix(Geo.At(37.5700, 126.9610), acc = 5.0))
        ok("돌아오면 풀린다", off.stage == Guide.Stage.GO, off.stage)
        ok("횟수도 되돌아간다", off.streak == 0)

        // GPS 오차가 크면 너그럽게
        var loose = Guide.onFix(t, Guide.State(), Guide.Fix(Geo.At(37.5700, 126.9600), acc = 5.0))
        val 조금벗어남 = Geo.At(37.57035, 126.9610)   // 약 39 m
        repeat(4) { loose = Guide.onFix(t, loose, Guide.Fix(조금벗어남, acc = 40.0)) }
        ok("오차가 크면 벗어난 것으로 안 본다", loose.stage == Guide.Stage.GO, "${loose.stage} off=${loose.off}")
        var tight = Guide.onFix(t, Guide.State(), Guide.Fix(Geo.At(37.5700, 126.9600), acc = 3.0))
        repeat(4) { tight = Guide.onFix(t, tight, Guide.Fix(조금벗어남, acc = 3.0)) }
        ok("오차가 작으면 벗어난 것으로 본다", tight.stage == Guide.Stage.OFF, "${tight.stage} off=${tight.off}")

        // 아주 나쁜 위치는 아예 쓰지 않는다
        val held = Guide.onFix(t, tight, Guide.Fix(Geo.At(37.9, 127.5), acc = 500.0))
        ok("나쁜 위치는 버린다", held == tight)

        ok("빈 경로면 기다린다",
            Guide.onFix(Route.Trip(emptyList(), "", 0.0), Guide.State(), Guide.Fix(독립문)).stage == Guide.Stage.WAITING)

        val cur = Guide.stepOf(t, Guide.State(step = 0))
        ok("지금 단계를 집는다", cur?.name == "통일로", cur?.name)
        ok("다음 단계도", Guide.nextOf(t, Guide.State(step = 0))?.turn == Route.Turn.ARRIVE)
        ok("마지막 다음은 없다", Guide.nextOf(t, Guide.State(step = 1)) == null)
    }

    private fun say() {
        println("Say · 뭐라고 말하나")

        val left = Route.Step(Route.Turn.LEFT, "통일로", 200.0, 독립문)
        ok("멀면 거리부터", Say.line(left, 200.0) == "200 m 앞 좌회전", Say.line(left, 200.0))
        ok("코앞이면 할 일만", Say.line(left, 8.0) == "좌회전", Say.line(left, 8.0))
        ok("말로는 길 이름까지",
            Say.speech(left, 200.0) == "200 m 앞 통일로 좌회전", Say.speech(left, 200.0))

        val arrive = Route.Step(Route.Turn.ARRIVE, "", 0.0, 독립문)
        ok("도착 화면", Say.line(arrive, 10.0) == "도착", Say.line(arrive, 10.0))
        ok("도착 예고", Say.line(arrive, 150.0).endsWith("도착"), Say.line(arrive, 150.0))

        val circle = Route.Step(Route.Turn.ROUNDABOUT, "", 100.0, 독립문, exit = 3)
        ok("회전 교차로 출구 번호", Say.line(circle, 100.0).contains("3번째 출구"), Say.line(circle, 100.0))

        // 연달아 꺾는 자리는 미리 알려 준다
        val soon = Route.Step(Route.Turn.RIGHT, "", 25.0, 영천시장)
        ok("바로 다음 회전을 붙여 말한다",
            Say.speech(left, 40.0, soon).contains("그다음 바로 우회전"), Say.speech(left, 40.0, soon))
        ok("멀면 안 붙인다", !Say.speech(left, 300.0, soon).contains("그다음"))

        ok("화살표 글자", Say.glyph(Route.Turn.LEFT) == "←" && Say.glyph(Route.Turn.RIGHT) == "→")
        ok("할 일 이름", Say.verb(Route.Turn.UTURN) == "되돌아가기")

        // 문턱마다 한 번씩만
        val t = trip()
        var st = Guide.State(stage = Guide.Stage.GO, step = 0, toTurn = 250.0)
        val a = Say.due(t, st)
        ok("300 m 문턱에서 말한다", a != null, a?.text)
        st = a!!.state
        ok("같은 문턱은 두 번 말하지 않는다", Say.due(t, st) == null)

        st = st.copy(toTurn = 90.0)
        val b = Say.due(t, st)
        ok("100 m 문턱에서 또 말한다", b != null, b?.text)
        st = b!!.state
        ok("바로 또 말하지 않는다", Say.due(t, st) == null)

        st = st.copy(toTurn = 10.0)
        val c = Say.due(t, st)
        ok("코앞에서 말한다", c != null && c.text.contains("좌회전"), c?.text)
        st = c!!.state

        // 다음 단계에서는 문턱이 다시 열린다
        st = st.copy(step = 1, toTurn = 250.0)
        ok("단계가 바뀌면 다시 말한다", Say.due(t, st) != null)

        // 300 m 를 건너뛰고 100 m 에서 처음 잡혀도 한 번만
        var skip = Guide.State(stage = Guide.Stage.GO, step = 0, toTurn = 90.0)
        val s1 = Say.due(t, skip)
        ok("건너뛴 문턱도 한 번", s1 != null)
        skip = s1!!.state.copy(toTurn = 85.0)
        ok("지나간 문턱은 닫힌다", Say.due(t, skip) == null)

        val offSt = Guide.State(stage = Guide.Stage.OFF, step = 0)
        val o = Say.due(t, offSt)
        ok("벗어나면 알려 준다", o?.text == "경로를 벗어났습니다", o?.text)
        ok("벗어남도 한 번만", Say.due(t, o!!.state) == null)

        val end = Say.due(t, Guide.State(stage = Guide.Stage.ARRIVED))
        ok("도착을 알려 준다", end?.text == "도착했습니다")
        ok("도착도 한 번만", Say.due(t, end!!.state) == null)
    }

    private fun arrow() {
        println("Arrow · 화살표를 땅에 박기")

        near("정면을 보면 0도", Arrow.lock(90.0, 90.0)!!, 0.0, 0.001)
        near("오른쪽 90도", Arrow.lock(180.0, 90.0)!!, 90.0, 0.001)
        near("왼쪽 90도", Arrow.lock(0.0, 90.0)!!, -90.0, 0.001)
        near("북을 지나도 짧은 쪽", Arrow.lock(10.0, 350.0)!!, 20.0, 0.001)
        ok("나침반이 없으면 null", Arrow.lock(90.0, null) == null)
        ok("목표가 없어도 null", Arrow.lock(null, 90.0) == null)

        // 고개를 돌리면 화살표가 반대로 돈다 — 같은 골목을 가리킨다
        val aim = 45.0
        val a0 = Arrow.lock(aim, 0.0)!!
        val a90 = Arrow.lock(aim, 90.0)!!
        near("고개를 90도 돌리면 화살표도 90도", a0 - a90, 90.0, 0.001)

        ok("정면 판정", Arrow.ahead(5.0) && !Arrow.ahead(45.0))
        ok("정면이라고 말한다", Arrow.where(3.0) == "정면", Arrow.where(3.0))
        ok("왼쪽 앞", Arrow.where(-40.0) == "왼쪽 앞", Arrow.where(-40.0))
        ok("오른쪽", Arrow.where(90.0) == "오른쪽", Arrow.where(90.0))
        ok("뒤", Arrow.where(175.0) == "뒤", Arrow.where(175.0))

        ok("위 화살표", Arrow.dial(0.0) == "↑")
        ok("오른쪽 화살표", Arrow.dial(90.0) == "→", Arrow.dial(90.0))
        ok("아래 화살표", Arrow.dial(180.0) == "↓", Arrow.dial(180.0))
        ok("왼쪽 화살표", Arrow.dial(-90.0) == "←", Arrow.dial(-90.0))
        ok("나침반이 없으면 점", Arrow.dial(null) == "·")

        // 359 도와 1 도 사이에서 한 바퀴 돌지 않는다
        val b = Arrow.blend(359.0, 1.0, 0.5)
        ok("북을 지나도 안 튄다", abs(Geo.delta(0.0, b)) < 2.0, b)
        near("처음에는 그대로", Arrow.blend(null, 123.0), 123.0, 0.001)
        val slow = Arrow.blend(0.0, 90.0, 0.25)
        ok("한 번에 다 가지 않는다", slow > 5 && slow < 40, slow)

        ok("고개만 돌린 것", Arrow.peeking(head = 170.0, body = 90.0))
        ok("같이 돈 것", !Arrow.peeking(head = 100.0, body = 90.0))
        ok("몸 방위를 모르면 아니다", !Arrow.peeking(head = 170.0, body = null))
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
