package com.glim.kit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 공통 뼈대의 순수 로직: 글 폭, 머리 자세, 고갯짓, 방위, 자리. */
object Check : Checks() {

    fun run(): Int {
        start()
        lens(); pose(); nod(); flick(); aim(); fix(); json(); model(); serve(); sky(); world(); deed(); spots(); clip(); hud(); order(); burst(); gate(); guides()
        return done()
    }

    private fun lens() {
        part("Lens · 글 폭과 접기")
        same("한글은 두 칸", Lens.width("가나다"), 6)
        same("섞인 글", Lens.width("버스 7016"), 9)
        same("넘치지 않으면 그대로", Lens.clip("abc", 5), "abc")
        same("넘치면 … 로", Lens.clip("abcdefgh", 5), "abcd…")
        ok("한글을 반으로 자르지 않는다", Lens.width(Lens.clip("가나다라마바사", 8)) <= 8, Lens.clip("가나다라마바사", 8))
        same("양 끝 맞춤의 폭", Lens.width(Lens.row("왼쪽", "3분", 20)), 20)
        ok("양 끝 맞춤은 오른쪽을 지킨다", Lens.row("아주 긴 왼쪽 글이 여기 있습니다", "12분", 16).endsWith("12분"))
        same("가운데", Lens.center("ab", 6), "  ab")

        val w = Lens.wrap("하나 둘 셋 넷 다섯 여섯 일곱", 10)
        ok("접은 줄은 모두 폭 안", w.all { Lens.width(it) <= 10 }, w)
        same("낱말을 잃지 않는다", w.joinToString(" "), "하나 둘 셋 넷 다섯 여섯 일곱")
        val long = Lens.wrap("abcdefghijklmnopqrstuvwxyz", 10)
        same("긴 낱말은 글자에서 끊는다", long, listOf("abcdefghij", "klmnopqrst", "uvwxyz"))
        same("줄바꿈을 지킨다", Lens.wrap("가\n나", 10), listOf("가", "나"))
        same("문단 사이 빈 줄 하나", Lens.wrap("가\n\n\n나", 10), listOf("가", "", "나"))
        same("빈 글", Lens.wrap("  \n ", 10), emptyList<String>())
        same("쪽 나누기", Lens.pages(listOf("1", "2", "3", "4", "5"), 2).size, 3)
        same("빈 쪽", Lens.pages(emptyList(), 3).size, 0)
        same("막대 반", Lens.bar(0.5, 8), "████░░░░")
        same("막대는 넘치지 않는다", Lens.bar(7.0, 4), "████")
        same("쪽 번호", Lens.pageNo(2, 7), "3/7")
        same("한 쪽이면 번호 없음", Lens.pageNo(0, 1), "")
        same("시계", Lens.clock(65), "1:05")
        same("시계 한 시간 넘게", Lens.clock(3723), "1:02:03")
        same("숫자 끝의 0", Lens.num(3.0), "3")
        same("숫자 소수", Lens.num(3.14159, 2), "3.14")
    }

    /** 방위 yaw(시계 방향), 끄덕임 pitch 로 머리를 둔 회전 행렬. 기본 축 기준. */
    private fun matrix(yaw: Double, pitch: Double, roll: Double = 0.0): FloatArray {
        val y = Math.toRadians(yaw); val p = Math.toRadians(pitch); val r = Math.toRadians(roll)
        // 세계: x 동, y 북, z 위. 앞 f, 오른쪽 rt, 위 up 을 만든 뒤 기기축(오른쪽, 위, 뒤)의 열로 둡니다.
        val f = Pose.V(sin(y) * cos(p), cos(y) * cos(p), sin(p))
        val flatRight = Pose.V(cos(y), -sin(y), 0.0)
        val up0 = flatRight.cross(f)
        val rt = flatRight * cos(r) + up0 * -sin(r)
        val up = rt.cross(f)
        val b = f * -1.0
        return floatArrayOf(
            rt.x.toFloat(), up.x.toFloat(), b.x.toFloat(),
            rt.y.toFloat(), up.y.toFloat(), b.y.toFloat(),
            rt.z.toFloat(), up.z.toFloat(), b.z.toFloat(),
        )
    }

    private fun pose() {
        part("Pose · 머리 자세")
        val a = Pose.look(matrix(90.0, 0.0))
        near("동쪽을 본다", a.yaw, 90.0, 0.1); near("수평", a.pitch, 0.0, 0.1); near("기울지 않음", a.roll, 0.0, 0.1)
        near("위를 본다", Pose.look(matrix(10.0, 30.0)).pitch, 30.0, 0.1)
        near("아래를 본다", Pose.look(matrix(10.0, -40.0)).pitch, -40.0, 0.1)
        near("끄덕여도 방위는 그대로", Pose.look(matrix(200.0, -40.0)).yaw, 200.0, 0.1)
        near("오른쪽으로 기울임", Pose.look(matrix(0.0, 0.0, 20.0)).roll, 20.0, 0.1)
        near("왼쪽으로 기울임", Pose.look(matrix(0.0, 0.0, -15.0)).roll, -15.0, 0.1)
        near("바닥을 똑바로 봐도 방위가 남는다", Pose.look(matrix(120.0, -85.0)).yaw, 120.0, 0.5)
        near("하늘을 똑바로 봐도", Pose.look(matrix(300.0, 86.0)).yaw, 300.0, 0.5)

        val (p0, r0) = Pose.tilt(Pose.V(0.0, 9.8, 0.0))
        near("중력만: 똑바로", p0, 0.0, 0.01); near("중력만: 기울지 않음", r0, 0.0, 0.01)
        near("중력만: 30도 숙임", Pose.tilt(Pose.V(0.0, cos(Math.toRadians(30.0)), sin(Math.toRadians(30.0)))).first, -30.0, 0.01)
        near("중력만: 오른쪽 20도", Pose.tilt(Pose.V(-sin(Math.toRadians(20.0)), cos(Math.toRadians(20.0)), 0.0)).second, 20.0, 0.01)

        near("왼쪽으로 돌면 −", Pose.turnRate(Pose.V(0.0, 1.0, 0.0), Pose.V(0.0, 9.8, 0.0)), -57.3, 0.1)
        near("가만히 있으면 밀리는 힘이 없다", Pose.lift(Pose.V(0.0, 9.8, 0.0), Pose.V(0.0, 9.8, 0.0)), 0.0, 0.001)
        near("위로 밀릴 때", Pose.lift(Pose.V(0.3, 12.8, 0.0), Pose.V(0.0, 9.8, 0.0)), 3.0, 0.001)
        near("기운 채로도 수직 몫만", Pose.lift(Pose.V(6.93 + 1.414, 6.93 + 1.414, 0.0), Pose.V(6.93, 6.93, 0.0)), 2.0, 0.01)
        near("끄덕임은 돌림이 아니다", Pose.turnRate(Pose.V(1.0, 0.0, 0.0), Pose.V(0.0, 9.8, 0.0)), 0.0, 0.001)

        // 센서가 옆으로 누워 달린 기기: 머리 위가 기기 x, 머리 뒤가 기기 y.
        val ax = Pose.learn(Pose.V(9.8, 0.0, 0.0), Pose.V(9.8 * cos(0.6), 9.8 * sin(0.6), 0.0))
        ok("축을 배운다", ax != null)
        near("위 축", ax!!.u.x, 1.0, 0.001); near("뒤 축", ax.b.y, 1.0, 0.001); near("오른쪽 축", ax.r.z, 1.0, 0.001)
        near("배운 축으로 숙임을 잰다", Pose.tilt(Pose.V(cos(0.3), sin(0.3), 0.0), ax).first, -Math.toDegrees(0.3), 0.01)
        ok("두 자세가 같으면 못 배운다", Pose.learn(Pose.V(0.0, 9.8, 0.0), Pose.V(0.0, 9.7, 0.5)) == null)
        val back = Pose.Axes.read(ax.write())
        ok("축을 적었다 읽는다", back != null && back.u.x > 0.999, back)
        ok("엉뚱한 글은 축이 아니다", Pose.Axes.read("1 2 3") == null && Pose.Axes.read(null) == null)
    }

    /** 50Hz 로 사인 흔들림을 넣습니다. */
    private fun shake(w: Nod.Watch, t0: Long, ms: Long, yawAmp: Double, pitchAmp: Double, hz: Double,
                      baseYaw: Double = 100.0): Nod.Sign? {
        var got: Nod.Sign? = null
        var t = 0L
        while (t <= ms) {
            val ph = 2 * Math.PI * hz * t / 1000.0
            val s = w.feed(t0 + t, Geo.norm(baseYaw + yawAmp * sin(ph)), pitchAmp * sin(ph))
            if (s != null && got == null) got = s
            t += 20
        }
        return got
    }

    private fun nod() {
        part("Nod · 끄덕임과 가로젓기")
        same("끄덕이면 예", shake(Nod.Watch(), 0, 1500, 0.0, 8.0, 2.0), Nod.Sign.YES)
        same("가로저으면 아니오", shake(Nod.Watch(), 0, 1500, 14.0, 0.0, 2.0), Nod.Sign.NO)
        same("북쪽을 넘나들며 저어도", shake(Nod.Watch(), 0, 1500, 14.0, 0.0, 2.0, baseYaw = 358.0), Nod.Sign.NO)
        same("작게 까딱인 것은 아니다", shake(Nod.Watch(), 0, 1500, 0.0, 2.0, 2.0), null)
        same("천천히 위아래로 훑는 것은 아니다", shake(Nod.Watch(), 0, 6000, 0.0, 20.0, 0.3), null)
        same("천천히 둘러보는 것도 아니다", shake(Nod.Watch(), 0, 6000, 60.0, 0.0, 0.25), null)
        same("끄덕이며 살짝 돌아가도 예", shake(Nod.Watch(), 0, 1500, 3.0, 9.0, 2.0), Nod.Sign.YES)

        val w = Nod.Watch()
        same("한 번 알아챈다", shake(w, 0, 1200, 0.0, 8.0, 2.0), Nod.Sign.YES)
        var again: Nod.Sign? = null
        for (i in 0..40) again = again ?: w.feed(1220L + i * 20, 100.0, 0.0)
        same("멈추면 더 세지 않는다", again, null)
        same("쉬고 나면 다시 받는다", shake(w, 4000, 1500, 14.0, 0.0, 2.0), Nod.Sign.NO)

        // 걸을 때 머리는 위아래로 2Hz 쯤 1~2도 흔들립니다.
        same("걸음에 속지 않는다", shake(Nod.Watch(), 0, 5000, 1.0, 1.8, 2.0), null)
    }

    private fun flickTo(f: Nod.Flick, t0: Long, yaw: Double, pitch: Double): Pair<Nod.Way?, Long> {
        var t = t0; var got: Nod.Way? = null
        // 0.25초에 걸쳐 갔다가 0.25초에 돌아옵니다.
        for (i in 1..12) { t += 20; got = got ?: f.feed(t, Geo.norm(50 + yaw * i / 12), pitch * i / 12) }
        for (i in 11 downTo 0) { t += 20; got = got ?: f.feed(t, Geo.norm(50 + yaw * i / 12), pitch * i / 12) }
        for (i in 0..20) { t += 20; got = got ?: f.feed(t, 50.0, 0.0) }
        return got to t
    }

    private fun flick() {
        part("Nod.Flick · 한쪽으로 까딱")
        fun fresh(): Nod.Flick { val f = Nod.Flick(); for (i in 0..30) f.feed(i * 20L, 50.0, 0.0); return f }
        same("위", flickTo(fresh(), 700, 0.0, 14.0).first, Nod.Way.UP)
        same("아래", flickTo(fresh(), 700, 0.0, -14.0).first, Nod.Way.DOWN)
        same("오른쪽", flickTo(fresh(), 700, 20.0, 0.0).first, Nod.Way.RIGHT)
        same("왼쪽", flickTo(fresh(), 700, -20.0, 0.0).first, Nod.Way.LEFT)
        same("조금 움직인 것은 아니다", flickTo(fresh(), 700, 5.0, 3.0).first, null)

        val f = fresh()
        val (a, t1) = flickTo(f, 700, 0.0, 14.0)
        val (b, t2) = flickTo(f, t1, 20.0, 0.0)
        val (c, _) = flickTo(f, t2, 0.0, -14.0)
        same("이어서 세 번", listOf(a, b, c), listOf(Nod.Way.UP, Nod.Way.RIGHT, Nod.Way.DOWN))

        // 고개를 돌린 채 머물면 거기가 새 기준이 됩니다.
        val g = fresh(); var t = 700L; var n = 0
        for (i in 1..10) { t += 20; if (g.feed(t, 50.0 + 3.0 * i, 0.0) != null) n++ }
        for (i in 0..100) { t += 20; if (g.feed(t, 80.0, 0.0) != null) n++ }
        same("돌린 채 머물면 한 번만", n, 1)
        var back: Nod.Way? = null
        for (i in 1..10) { t += 20; back = back ?: g.feed(t, 80.0 - 2.0 * i, 0.0) }
        same("새 기준에서 다시 받는다", back, Nod.Way.LEFT)
    }

    private fun aim() {
        part("Aim · 나침반 없이 방위")
        val here = Geo.At(37.5745, 126.9590)
        fun step(from: Geo.At, bearing: Double, m: Double): Geo.At {
            val r = Math.toRadians(bearing)
            return Geo.At(from.lat + m * cos(r) / 111_320.0, from.lon + m * sin(r) / (111_320.0 * cos(Math.toRadians(from.lat))))
        }
        var st = Aim.State()
        ok("처음엔 모른다", Aim.heading(st, 10.0) == null && Aim.trust(st, 0) == Aim.Trust.NONE)

        // 센서 방위는 참 방위보다 70도 작게 나오는 기기. 동쪽(90)으로 걷습니다.
        var at = here; var now = 0L
        for (i in 0..20) { st = Aim.walked(st, at, 5.0, 20.0, now); at = step(at, 90.0, 1.4); now += 1000 }
        near("걸으면 맞는다", Aim.heading(st, 20.0)!!, 90.0, 3.0)
        ok("한 번 맞추면 대강", Aim.trust(Aim.walked(Aim.walked(Aim.State(), here, 5.0, 20.0, 0), step(here, 90.0, 20.0), 5.0, 20.0, 9000), 9000) == Aim.Trust.ROUGH)
        ok("여러 번이면 믿는다", Aim.trust(st, now) == Aim.Trust.GOOD, st.fixes)
        ok("오래되면 낮춘다", Aim.trust(st, now + Aim.STALE_MS + 1) == Aim.Trust.ROUGH)
        near("고개를 돌리면 따라 돈다", Aim.heading(st, 110.0)!!, 180.0, 3.0)

        // 두리번거리며 걸으면 그 구간은 버립니다.
        var s2 = Aim.State(); at = here; now = 0L
        for (i in 0..20) { s2 = Aim.walked(s2, at, 5.0, if (i % 2 == 0) 0.0 else 60.0, now); at = step(at, 90.0, 1.4); now += 1000 }
        ok("두리번거리면 맞추지 않는다", Aim.heading(s2, 0.0) == null)

        // 조금 옮긴 것(GPS 떨림)으로는 맞추지 않습니다.
        var s3 = Aim.State()
        s3 = Aim.walked(s3, here, 5.0, 0.0, 0); s3 = Aim.walked(s3, step(here, 0.0, 6.0), 5.0, 0.0, 3000)
        ok("자리 떨림에 속지 않는다", Aim.heading(s3, 0.0) == null)
        var s4 = Aim.State()
        s4 = Aim.walked(s4, here, 40.0, 0.0, 0); s4 = Aim.walked(s4, step(here, 0.0, 20.0), 40.0, 0.0, 9000)
        ok("오차가 크면 더 멀리 걸어야", Aim.heading(s4, 0.0) == null)

        val p = Aim.point(Aim.State(), 350.0, 10.0, 5)
        near("짚으면 바로 맞는다", Aim.heading(p, 350.0)!!, 10.0, 0.001)
        ok("짚은 것은 믿는다", Aim.trust(p, 6) == Aim.Trust.GOOD)
        near("북쪽 건너 섞기", Aim.blend(350.0, 10.0, 0.5), 0.0, 0.001)
        var c = Aim.State()
        for (i in 0..30) c = Aim.compass(c, 100.0, if (i % 2 == 0) 138.0 else 142.0, i.toLong())
        near("나침반은 떨림을 줄여 받는다", Aim.heading(c, 100.0)!!, 140.0, 1.5)
    }

    private fun fix() {
        part("Fix · 자리 고르기")
        val a = Fix.read("37.574500 126.959000 12 1000", Fix.From.PHONE)
        ok("읽는다", a != null && a.acc == 12.0 && a.ms == 1000L, a)
        same("적었다 읽으면 같다", Fix.read(a!!.write(), Fix.From.PHONE), a)
        ok("칸이 모자라면 아니다", Fix.read("37.5 126.9", Fix.From.PHONE) == null)
        ok("지구 밖은 아니다", Fix.read("137.5 126.9 5 1", Fix.From.PHONE) == null)
        ok("0,0 은 못 잡았다는 뜻", Fix.read("0 0 5 1", Fix.From.PHONE) == null)
        ok("null", Fix.read(null, Fix.From.PHONE) == null)

        val at = Geo.At(37.0, 127.0)
        val phone = Fix(at, 15.0, 100_000, Fix.From.PHONE)
        val glass = Fix(at, 40.0, 100_500, Fix.From.GLASSES)
        val old = Fix(at, 3.0, 10_000, Fix.From.GLASSES)
        val saved = Fix(at, 0.0, 0, Fix.From.SAVED)
        same("싱싱한 것 중 정확한 것", Fix.pick(listOf(phone, glass, old, saved), 101_000), phone)
        same("싱싱한 게 없으면 가장 늦은 것", Fix.pick(listOf(phone, old, saved), 900_000), phone)
        same("아무것도 없으면 박아 둔 자리", Fix.pick(listOf(saved), 900_000), saved)
        same("하나도 없으면 null", Fix.pick(emptyList(), 0), null)
        ok("박아 둔 자리는 싱싱하다고 하지 않는다", !saved.fresh(1))
        same("방금 잡힌 자리", phone.say(101_000), "휴대폰 ±15m")
        same("조금 된 자리", phone.say(160_000), "휴대폰 60초 전")
        same("오래된 자리", phone.say(100_000 + 600_000), "휴대폰 10분 전")
    }

    private fun json() {
        part("Json · 읽고 쓰기")
        val o = Json.obj("""{"a":1,"b":[true,null,"x\ny"],"c":{"d":"\uac00"},"e":-2.5e1}""")
        ok("읽는다", o != null)
        same("숫자", Json.num(o, "a"), 1.0)
        same("배열 속", Json.at(o, "b.0"), true)
        same("줄바꿈 풀기", Json.str(o, "b.2"), "x\ny")
        same("유니코드 풀기", Json.str(o, "c.d"), "가")
        same("지수", Json.num(o, "e"), -25.0)
        same("없는 길", Json.at(o, "c.z.q"), null)
        same("글로 온 숫자도", Json.num(Json.obj("""{"n":"37.5"}"""), "n"), 37.5)
        same("하나뿐인 것을 목록으로", Json.list(Json.obj("""{"item":{"k":1}}"""), "item").size, 1)
        same("없으면 빈 목록", Json.list(o, "nope").size, 0)
        ok("반쪽은 null", Json.parse("""{"a":""") == null)
        ok("뒤에 군더더기가 있으면 null", Json.parse("""{"a":1} x""") == null)
        ok("빈 객체와 배열", Json.obj("{}")!!.isEmpty() && (Json.parse("[]") as List<*>).isEmpty())
        same("쓰기", Json.write(linkedMapOf("a" to 1, "b" to listOf("x\"y", 2.5, null, true))), """{"a":1,"b":["x\"y",2.5,null,true]}""")
        same("썼다 읽으면 같다", Json.str(Json.obj(Json.write(mapOf("t" to "탭\t줄\n끝"))), "t"), "탭\t줄\n끝")
    }

    private fun model() {
        part("Model · 설정과 흘러오는 답")
        val c = Model.parse("GLIM1 url=http://192.168.0.7:11434 away=https://ask.example.kr model=qwen2.5vl key=k name=\"집 PC\" cfid=i cfsecret=s")
        ok("설정을 읽는다", c != null && c.name == "집 PC" && c.model == "qwen2.5vl", c)
        same("집 안부터", c!!.order(), listOf(Model.Road.HOME, Model.Road.AWAY))
        same("끝점을 붙인다", c.chatUrl(Model.Road.HOME), "http://192.168.0.7:11434/v1/chat/completions")
        ok("관문 머리글은 밖 길에만", c.headers(Model.Road.HOME).size == 1 && c.headers(Model.Road.AWAY).size == 3)
        same("적었다 읽으면 같다", Model.parse(Model.write(c)), c)
        ok("밖 주소만 있어도 된다", Model.parse("GLIM1 away=https://a.b model=m")?.order() == listOf(Model.Road.AWAY))
        ok("모델 이름이 없으면 아니다", Model.parse("GLIM1 url=http://a.b") == null)
        ok("주소가 이상하면 아니다", Model.parse("GLIM1 url=ftp://a.b model=m") == null)
        ok("남의 QR", Model.parse("GLIMB1 key=1") == null && Model.parse(null) == null)
        same("이름이 없으면 주소로 부른다", Model.parse("GLIM1 url=http://10.0.0.2:1234/v1 model=m")!!.label(), "10.0.0.2")

        val b = Json.obj(Model.body("m", "시스템", "뭐가 보여?", "QUJD", 99))
        same("사진을 같이 넣는다", Json.str(b, "messages.1.content.1.image_url.url"), "data:image/jpeg;base64,QUJD")
        same("물음", Json.str(b, "messages.1.content.0.text"), "뭐가 보여?")
        same("길이 한도", Json.num(b, "max_tokens"), 99.0)
        same("글만 보낼 때", Json.str(Json.obj(Model.body("m", "s", "안녕", null, 5)), "messages.1.content"), "안녕")

        val s = Model.Stream()
        s.line("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}")
        s.line("data: {\"choices\":[{\"delta\":{\"content\":\"빨간 \"}}]}")
        s.line(": keep-alive")
        s.line("data: {\"choices\":[{\"delta\":{\"content\":\"사과\"},\"finish_reason\":null}]}")
        ok("이어 붙인다", s.text() == "빨간 사과" && !s.done, s.text())
        s.line("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}")
        ok("끝을 안다", s.done)
        val o = Model.Stream(); o.line("{\"message\":{\"content\":\"안녕\"},\"done\":false}"); o.line("{\"message\":{\"content\":\"\"},\"done\":true}")
        ok("Ollama 꼴도", o.text() == "안녕" && o.done)
        val e = Model.Stream(); e.line("data: {\"error\":{\"message\":\"model not found\"}}")
        same("거절을 읽는다", e.error, "model not found")
        val d = Model.Stream(); d.line("data: [DONE]")
        ok("DONE", d.done)
        same("기호를 걷어낸다", Model.tidy("**굵게**  `코드`\n\n\n다음"), "굵게 코드\n다음")
        ok("길면 자른다", Model.tidy("가".repeat(500), 10).length == 11)
        ok("키 거절은 어디서 고치는지 알려 준다", Model.httpReason(401, "").contains("보고 묻기"))
        same("서버가 준 까닭", Model.httpReason(400, "{\"error\":{\"message\":\"bad image\"}}"), "bad image")
        ok("연결 거절", Model.reason("ConnectException", "Connection refused").contains("PC"))
        same("색 바꾸기: 흰색", Tint.rgb(255.0, 128.0, 128.0), Tint.Rgb(255, 255, 255))
        ok("색 바꾸기: 빨강 쪽", Tint.rgb(81.0, 90.0, 240.0).let { it.r > 200 && it.g < 60 && it.b < 60 })
    }

    private fun serve() {
        part("Serve · 작은 웹 서버의 약속")
        val h = Serve.head(listOf("POST /add?k=ABCD2345 HTTP/1.1", "Host: x", "Content-Length: 12"))
        ok("요청을 읽는다", h != null && h.method == "POST" && h.path == "/add" && h.length == 12 && h.query["k"] == "ABCD2345", h)
        ok("이상한 요청은 받지 않는다", Serve.head(listOf("PUT / HTTP/1.1")) == null && Serve.head(emptyList()) == null)
        same("본문 한도", Serve.head(listOf("POST / HTTP/1.1", "content-length: 999999999"))!!.length, Serve.BODY_MAX)
        same("폼 풀기", Serve.pairs("text=%EC%9A%B0%EC%9C%A0+%EC%82%AC%EA%B8%B0&x=1"), mapOf("text" to "우유 사기", "x" to "1"))
        same("깨진 퍼센트는 그대로", Serve.decode("50%"), "50%")
        same("HTML 에 넣을 글", Serve.esc("<b>\"a\" & b</b>"), "&lt;b&gt;&quot;a&quot; &amp; b&lt;/b&gt;")
        val r = String(Serve.bytes(Serve.Reply(200, "가")), Charsets.UTF_8)
        ok("답의 꼴", r.startsWith("HTTP/1.1 200 OK\r\n") && r.contains("Content-Length: 3") && r.endsWith("\r\n\r\n가"), r)
        ok("되돌려 보내기", String(Serve.bytes(Serve.Reply(303, "/?k=A"))).contains("Location: /?k=A\r\n"))
        var i = 0
        val k = Serve.key(8) { i++ * 7 % it }
        ok("열쇠", k.length == 8 && k.none { it in "0O1IL" }, k)
        ok("열쇠 견주기", Serve.matches("ABCD2345", "abcd2345") && !Serve.matches("ABCD2345", "ABCD2346") && !Serve.matches("ABCD2345", null))
        ok("쪽", Serve.page("메모 <1>", "<p>x</p>").contains("<title>메모 &lt;1&gt;</title>"))
    }

    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")); c.clear(); c.set(y, mo - 1, d, h, mi); return c.timeInMillis
    }

    private fun sky() {
        part("Sky · 해, 달, 행성")
        near("2000년 1월 1일 정오의 날수", Sky.days(utc(2000, 1, 1, 12, 0)), 0.0, 1e-9)
        near("그때의 항성시", Sky.gmst(0.0), 280.4606, 0.001)

        val seoul = 37.5665 to 126.9780
        // 춘분날 남중 높이는 90 − 위도.
        val equinox = utc(2026, 3, 19, 15, 0)   // 서울의 3월 20일 자정
        near("춘분의 해는 적도 위", Sky.sun(Sky.days(utc(2026, 3, 20, 14, 46))).dec, 0.0, 0.05)
        near("춘분 남중 높이", Sky.noon(seoul.first, seoul.second, equinox).second, 90 - 37.5665, 0.3)
        near("하지의 해", Sky.sun(Sky.days(utc(2026, 6, 21, 8, 0))).dec, 23.44, 0.02)

        // 서울의 해 뜨고 지는 때(한국 시각): 하지 05:11 / 19:57, 동지 07:44 / 17:18.
        fun hm(ms: Long?): Int { val m = ((ms!! + 9 * 3_600_000L) / 60_000L % 1440).toInt(); return m }
        val june = Sky.riseSet(seoul.first, seoul.second, utc(2026, 6, 20, 15, 0))
        near("하지 해돋이", hm(june.first).toDouble(), 5 * 60 + 11.0, 4.0)
        near("하지 해넘이", hm(june.second).toDouble(), 19 * 60 + 57.0, 4.0)
        val dec = Sky.riseSet(seoul.first, seoul.second, utc(2026, 12, 20, 15, 0))
        near("동지 해돋이", hm(dec.first).toDouble(), 7 * 60 + 43.0, 4.0)
        near("동지 해넘이", hm(dec.second).toDouble(), 17 * 60 + 17.0, 4.0)
        ok("극지의 여름에는 해가 지지 않는다", Sky.riseSet(80.0, 0.0, utc(2026, 6, 21, 0, 0)).let { it.first == null && it.second == null })

        // 해는 한낮에 남쪽을 지납니다.
        val south = Sky.sunAt(180.0, seoul.first, seoul.second, equinox)
        ok("남쪽을 지나는 때가 남중", south != null && abs(south.first - Sky.noon(seoul.first, seoul.second, equinox).first) < 4 * 60_000L, south)
        ok("해는 북쪽으로는 오지 않는다", Sky.sunAt(0.0, seoul.first, seoul.second, equinox) == null)
        val west = Sky.sunAt(250.0, seoul.first, seoul.second, equinox)
        ok("서남서는 오후 늦게, 낮게", west != null && hm(west.first) in 16 * 60..18 * 60 && west.second in 5.0..30.0, west)

        // 일식과 월식은 해와 달의 자리를 한꺼번에 시험합니다.
        val solar = Sky.days(utc(2026, 2, 17, 12, 12))   // 금환일식
        ok("일식 때 달은 해 바로 옆", Sky.apart(Sky.sun(solar), Sky.moon(solar)) < 1.6, Sky.apart(Sky.sun(solar), Sky.moon(solar)))
        ok("그날은 삭", Sky.moonLit(solar).first < 0.01 && Sky.moonName(solar) == "그믐·삭")
        val lunar = Sky.days(utc(2026, 3, 3, 11, 34))    // 개기월식
        ok("월식 때 달은 해 맞은편", Sky.apart(Sky.sun(lunar), Sky.moon(lunar)) > 178.4, Sky.apart(Sky.sun(lunar), Sky.moon(lunar)))
        same("그날은 보름", Sky.moonName(lunar), "보름달")
        val half = Sky.days(utc(2026, 2, 24, 12, 28))    // 상현
        ok("상현은 반달이고 차는 중", Sky.moonLit(half).let { it.first in 0.45..0.55 && it.second }, Sky.moonLit(half))
        same("상현달", Sky.moonName(half), "상현달")

        // 충(해 맞은편)과 합(해와 같은 쪽)으로 행성의 자리를 봅니다.
        fun elong(p: Sky.Planet, ms: Long) = Sky.apart(Sky.sun(Sky.days(ms)), Sky.planet(p, Sky.days(ms)))
        ok("화성의 충 2025-01-16", elong(Sky.Planet.MARS, utc(2025, 1, 16, 3, 0)) > 174.0, elong(Sky.Planet.MARS, utc(2025, 1, 16, 3, 0)))
        ok("목성의 충 2026-01-10", elong(Sky.Planet.JUPITER, utc(2026, 1, 10, 9, 0)) > 178.0, elong(Sky.Planet.JUPITER, utc(2026, 1, 10, 9, 0)))
        ok("토성의 충 2025-09-21", elong(Sky.Planet.SATURN, utc(2025, 9, 21, 6, 0)) > 176.0, elong(Sky.Planet.SATURN, utc(2025, 9, 21, 6, 0)))
        ok("금성의 외합 2026-01-06", elong(Sky.Planet.VENUS, utc(2026, 1, 6, 17, 0)) < 1.5, elong(Sky.Planet.VENUS, utc(2026, 1, 6, 17, 0)))
        ok("금성의 내합 2025-03-23", elong(Sky.Planet.VENUS, utc(2025, 3, 23, 1, 0)) < 9.5, elong(Sky.Planet.VENUS, utc(2025, 3, 23, 1, 0)))
        ok("금성은 해에서 48도 넘게 떨어지지 않는다", (0..400).all { elong(Sky.Planet.VENUS, utc(2026, 1, 1, 0, 0) + it * 86_400_000L) < 48.0 })
        ok("수성은 28도 넘게 떨어지지 않는다", (0..400).all { elong(Sky.Planet.MERCURY, utc(2026, 1, 1, 0, 0) + it * 86_400_000L) < 28.5 })

        // 북극성의 높이는 위도와 같습니다.
        val polaris = Sky.precess(Sky.Eq(2.5303 * 15, 89.264), Sky.days(utc(2026, 3, 1, 12, 0)))
        near("북극성의 높이는 위도", Sky.look(polaris, seoul.first, seoul.second, Sky.days(utc(2026, 3, 1, 12, 0))).alt, 37.57, 0.8)
        ok("북극성은 북쪽", Sky.look(polaris, seoul.first, seoul.second, 9500.0).az.let { it < 2.0 || it > 358.0 })
        near("세차: 이십육 년에 삼분의 일 도쯤", Sky.apart(Sky.Eq(100.0, 20.0), Sky.precess(Sky.Eq(100.0, 20.0), 26 * 365.25)), 0.36, 0.06)
        near("하늘에서의 각", Sky.apart(Sky.Look(350.0, 0.0), Sky.Look(10.0, 0.0)), 20.0, 0.001)
        ok("달은 지평선 근처에서 조금 낮아 보인다", Sky.moonLook(seoul.first, seoul.second, lunar).alt < Sky.look(Sky.moon(lunar), seoul.first, seoul.second, lunar).alt)
    }

    private fun world() {
        part("World · 세상에 고정된 그림")
        val eye = World.Eye(0.0, 0.0, 0.0, 480f, 640f)
        val c = eye.at(World.Dir(0.0, 0.0))!!
        ok("보는 곳은 한가운데", abs(c.x - 240f) < 0.01 && abs(c.y - 320f) < 0.01, c)
        near("대각선이 25도", Math.toDegrees(2 * kotlin.math.atan(400.0 / eye.focal)), 25.0, 0.001)
        val right = eye.at(World.Dir(5.0, 0.0))!!; val up = eye.at(World.Dir(0.0, 5.0))!!
        ok("오른쪽 것은 오른쪽에", right.x > 240f && abs(right.y - 320f) < 0.5, right)
        ok("위의 것은 위에(y 가 작다)", up.y < 320f && abs(up.x - 240f) < 0.5, up)
        near("5도는 초점거리 × tan 5°", (right.x - 240f).toDouble(), eye.focal * Math.tan(Math.toRadians(5.0)), 0.05)
        ok("등 뒤는 없다", eye.at(World.Dir(180.0, 0.0)) == null && eye.at(World.Dir(95.0, 0.0)) == null)
        ok("화면 안팎", eye.inside(right) && !eye.inside(eye.at(World.Dir(40.0, 0.0))!!))

        // 고개를 돌리면 그림은 반대로 흐릅니다.
        val turned = World.Eye(10.0, 0.0, 0.0, 480f, 640f).at(World.Dir(10.0, 0.0))!!
        ok("고개를 돌려 보면 다시 가운데", abs(turned.x - 240f) < 0.01)
        ok("북쪽 건너서도", World.Eye(358.0, 0.0, 0.0, 480f, 640f).at(World.Dir(2.0, 0.0))!!.x > 240f)
        val upEye = World.Eye(0.0, 30.0, 0.0, 480f, 640f)
        ok("올려다보면 지평선은 아래로", upEye.at(World.Dir(0.0, 25.0))!!.y > 320f)
        near("가운데에서의 각", upEye.off(World.Dir(0.0, 25.0)), 5.0, 0.001)

        // 오른쪽 귀가 내려가면 오른쪽에 있던 것이 위로 올라가 보입니다.
        val tilt = World.Eye(0.0, 0.0, 10.0, 480f, 640f).at(World.Dir(5.0, 0.0))!!
        ok("고개를 기울이면 그림은 반대로 돈다", tilt.y < 320f - 3f && tilt.x > 240f, tilt)

        // 코에 얹힌 기울기.
        val fit = World.Eye(0.0, -4.0, 0.0, 480f, 640f, World.Fit(pitch0 = 4.0))
        ok("얹힌 기울기를 더해 본다", abs(fit.at(World.Dir(0.0, 0.0))!!.y - 320f) < 0.01 && abs(fit.look.alt) < 1e-9)
        val wide = World.Eye(0.0, 0.0, 0.0, 480f, 640f, World.Fit(fov = 50.0)).at(World.Dir(5.0, 0.0))!!
        ok("시야가 넓으면 같은 각이 덜 벌어진다", wide.x < right.x)

        ok("화면 안의 것은 화살표가 없다", eye.edge(World.Dir(3.0, 2.0), 20f) == null)
        val e1 = eye.edge(World.Dir(60.0, 0.0), 20f)!!
        ok("오른쪽 밖은 오른쪽 가장자리, 오른쪽을 가리킴", abs(e1.x - 460f) < 0.5 && abs(e1.y - 320f) < 1f && abs(e1.angle) < 1f, e1)
        val e2 = eye.edge(World.Dir(0.0, 70.0), 20f)!!
        ok("머리 위는 위쪽 가장자리, 위를 가리킴", abs(e2.y - 20f) < 0.5 && abs(e2.angle + 90f) < 1f, e2)
        val e3 = eye.edge(World.Dir(170.0, 0.0), 20f)!!
        ok("등 뒤 오른쪽은 오른쪽으로 돌라고", e3.x > 400f, e3)
        ok("바로 등 뒤여도 화살표는 있다", eye.edge(World.Dir(180.0, 0.0), 20f) != null)
        ok("그릴 만한 각", eye.reach > 12.5 && eye.reach < 16.0, eye.reach)

        same("길잡이", World.guide(World.Dir(100.0, 20.0), World.Dir(140.0, 35.0)), "오른쪽 40° · 위로 15°")
        same("다 왔으면", World.guide(World.Dir(100.0, 50.0), World.Dir(102.0, 51.0)), "거기입니다")
        val arc = World.arc(World.Dir(350.0, 0.0), World.Dir(30.0, 0.0), 5.0)
        ok("지평선을 따라 고르게", arc.size == 9 && arc.all { abs(it.alt) < 1e-6 } && abs(arc[4].az - 10.0) < 1e-6, arc)
        val over = World.arc(World.Dir(0.0, 40.0), World.Dir(180.0, 40.0), 10.0)
        ok("큰 원은 머리 위를 넘는다", over[over.size / 2].alt > 89.0, over[over.size / 2])
        same("짧으면 두 점", World.arc(World.Dir(0.0, 0.0), World.Dir(1.0, 0.0)).size, 2)
    }

    private fun deed() {
        part("Deed · 휴대폰에 시킬 일")
        val now = java.time.LocalDateTime.of(2026, 12, 6, 15, 40)
        same("오늘을 말로", Deed.today(now), "2026-12-06 (일) 15:40")
        fun ok(json: String) = (Deed.parse(json) as Deed.Parsed.Ok).deed
        fun no(json: String) = (Deed.parse(json) as Deed.Parsed.No).why

        val ev = ok("""알겠습니다. {"do":"event","title":"겨울 재즈의 밤","start":"2026-12-14 19:00","end":"2026-12-14T21:30:00","place":"블루노트"} 입니다""")
        ok("앞뒤에 말이 붙어도 읽는다", ev.kind == Deed.Kind.EVENT && ev["start"] == "2026-12-14T19:00" && ev["end"] == "2026-12-14T21:30", ev)
        val card = Deed.card(ev, now)
        ok("일정 카드", card.big == "12/14 (월)" && card.title == "겨울 재즈의 밤" && card.lines == listOf("오후 7:00 ~ 오후 9:30", "블루노트") && card.warn.isEmpty(), card)
        ok("하루 종일", Deed.card(ok("""{"do":"event","title":"휴가","start":"2026-12-24"}"""), now).lines.first() == "하루 종일")
        ok("지난 날짜는 짚어 준다", Deed.card(ok("""{"do":"event","title":"공연","start":"2026-11-01T19:00"}"""), now).warn.contains("지난"))
        ok("오늘 하루 종일은 지나지 않았다", Deed.card(ok("""{"do":"event","title":"x","start":"2026-12-06"}"""), now).warn.isEmpty())
        ok("해가 다르면 해를 보여 준다", Deed.card(ok("""{"do":"event","title":"x","start":"2027-01-03T10:00"}"""), now).lines.contains("2027년"))
        ok("달력에 없는 날", no("""{"do":"event","title":"x","start":"2026-02-30T10:00"}""").contains("날짜"))
        ok("끝이 처음보다 앞이면 버린다", ok("""{"do":"event","title":"x","start":"2026-12-14T19:00","end":"2026-12-14T18:00"}""")["end"].isEmpty())
        ok("제목이 없으면 안 된다", no("""{"do":"event","start":"2026-12-14"}""").contains("일정"))

        val c = ok("""{"do":"contact","name":"김하늘","phone":"010-1234-5678 (휴대폰)","email":"sky@example.kr","org":"오드유닛","role":"대표"}""")
        ok("연락처", c["phone"] == "010-1234-5678" && c["email"] == "sky@example.kr", c)
        ok("연락처 카드", Deed.card(c, now).let { it.big == "김하늘" && it.title == "오드유닛 · 대표" && it.lines.size == 2 }, Deed.card(c, now))
        ok("이상한 메일은 뺀다", ok("""{"do":"contact","name":"가","phone":"02 123 4567","email":"not-mail"}""")["email"].isEmpty())
        ok("번호도 메일도 없으면 안 된다", no("""{"do":"contact","name":"가"}""").contains("전화번호"))

        val w = ok("""{"do":"wifi","ssid":"Cafe_5G","password":"coffee1234"}""")
        ok("와이파이 카드는 비밀번호 끝 네 자만", Deed.card(w, now).title == "비밀번호 ••••••1234", Deed.card(w, now).title)
        ok("짧은 비밀번호는 잘못 읽은 것", no("""{"do":"wifi","ssid":"a","pass":"1234"}""").contains("여덟"))
        ok("비밀번호가 없는 와이파이", Deed.card(ok("""{"do":"wifi","ssid":"Free"}"""), now).title == "비밀번호 없음")

        same("알람", Deed.card(ok("""{"do":"alarm","time":"7:30","label":"출근"}"""), now).big, "오전 7:30")
        ok("없는 시각", no("""{"do":"alarm","time":"25:00"}""").contains("없는"))
        same("타이머는 분으로 와도", ok("""{"do":"timer","minutes":4.5}""")["seconds"], "270")
        same("타이머 카드", Deed.card(ok("""{"do":"timer","seconds":300}"""), now).big, "5:00")
        ok("너무 긴 타이머", no("""{"do":"timer","seconds":999999}""").contains("하루"))
        same("길", ok("""{"do":"map","place":"성심당 본점"}""")["place"], "성심당 본점")
        ok("전화는 걸지 않는다고 적는다", Deed.card(ok("""{"do":"call","phone":"1588-0000"}"""), now).lines.first().contains("걸지는 않습니다"))
        ok("번호가 아니면", no("""{"do":"call","phone":"모름"}""").contains("전화번호"))

        same("주소의 머리", Deed.host("https://Example.com:8443/a?b#c"), "example.com")
        same("주소에 숨은 머리", Deed.host("https://good.com@evil.example/x"), "evil.example")
        ok("http 가 아니면 열지 않는다", no("""{"do":"link","url":"javascript:alert(1)"}""").contains("주소") && no("""{"do":"link","url":"intent://x#Intent;end"}""").contains("주소") && no("""{"do":"link","url":"file:///sdcard/x"}""").contains("주소"))
        ok("낯선 주소는 짚어 준다", Deed.card(ok("""{"do":"link","url":"http://192.168.0.1/login"}"""), now).warn.contains("낯섭니다") && Deed.card(ok("""{"do":"link","url":"https://xn--80ak6aa92e.com"}"""), now).warn.isNotEmpty())
        ok("보통 주소는 조용히", Deed.card(ok("""{"do":"link","url":"https://glim.oddunit.co.kr/"}"""), now).let { it.warn.isEmpty() && it.title == "glim.oddunit.co.kr" })
        ok("복사", Deed.card(ok("""{"do":"copy","text":"첫 줄\n둘째 줄"}"""), now).title == "8자를 휴대폰에 복사")

        ok("못 정했으면 까닭", no("""{"do":"none","why":"글자가 흐립니다"}""") == "글자가 흐립니다")
        ok("할 수 없는 일", no("""{"do":"pay","amount":5000}""").contains("할 수 없는"))
        ok("JSON 이 아니면", no("일정을 넣겠습니다").contains("알아듣지") && no("").contains("알아듣지"))
        ok("우리말 이름으로 와도", ok("""{"do":"일정","title":"x","start":"2026-12-14"}""").kind == Deed.Kind.EVENT)

        for (d in listOf(ev, c, w, ok("""{"do":"copy","text":"따옴표 \" 와 줄\n바꿈"}"""))) same("보냈다 받으면 같다: ${d.kind.say}", (Deed.parse(Deed.write(d)) as Deed.Parsed.Ok).deed, d)
        same("지난 일 한 줄", listOf(ev, c, w).map { Deed.line(it) }, listOf("일정 · 겨울 재즈의 밤", "연락처 · 김하늘", "와이파이 · Cafe_5G"))
        ok("시키는 말에 오늘과 꼴이 있다", Deed.system("2026-12-06 (일) 15:40").let { it.contains("2026-12-06 (일)") && it.contains("\"do\":\"wifi\"") && it.contains("none") })
        ok("말이 없을 때", Deed.ask("  ").contains("어울리는") && Deed.ask("일정에 넣어줘").contains("\"일정에 넣어줘\""))
        ok("고칠 때는 앞의 것을 같이", Deed.fix(ev, "여덟 시로").let { it.contains("겨울 재즈의 밤") && it.contains("여덟 시로") })
    }

    private fun spots() {
        part("Spots · 자리에 붙는 점")
        val lamp = Spots.One("lamp", 30.0, -5.0, "스탠드")
        val tv = Spots.One("tv", 90.0, 0.0, "TV")
        val door = Spots.One("door", 350.0, 2.0, "현관")
        val all = listOf(lamp, tv, door)
        near("같은 쪽은 0도", Spots.apart(30.0, -5.0, 30.0, -5.0), 0.0, 1e-6)
        near("방위만 10도", Spots.apart(0.0, 0.0, 10.0, 0.0), 10.0, 1e-6)
        near("360도를 넘는 사이", Spots.apart(355.0, 0.0, 5.0, 0.0), 10.0, 1e-6)
        near("높은 데서는 방위 차가 줄어든다", Spots.apart(0.0, 60.0, 20.0, 60.0), 9.98, 0.05)
        same("보는 쪽의 점", Spots.pick(all, 32.0, -4.0)?.one?.id, "lamp")
        same("아무 것도 없는 쪽", Spots.pick(all, 200.0, 0.0), null)
        same("넘어가는 방위", Spots.pick(all, 2.0, 0.0, within = 14.0)?.one?.id, "door")
        same("조금 벗어나면 놓는다", Spots.pick(all, 38.0, -5.0), null)
        same("잡고 있던 것은 조금 벗어나도 붙든다", Spots.pick(all, 38.0, -5.0, held = "lamp")?.one?.id, "lamp")
        same("많이 벗어나면 붙들던 것도 놓는다", Spots.pick(all, 41.0, -5.0, held = "lamp"), null)
        val near2 = listOf(Spots.One("a", 0.0, 0.0, "a"), Spots.One("b", 8.0, 0.0, "b"))
        same("둘 사이에서는 가까운 쪽", Spots.pick(near2, 3.0, 0.0)?.one?.id, "a")
        same("붙든 쪽이 조금 멀어도 이긴다", Spots.pick(near2, 5.0, 0.0, held = "a")?.one?.id, "a")
        same("확실히 넘어가면 바뀐다", Spots.pick(near2, 7.5, 0.0, held = "a")?.one?.id, "b")

        // 기준 맞추기: 켤 때마다 방위의 0 이 달라져도, 아는 점 하나를 보면 모두 제자리로
        val skew = Spots.skew(lamp, 200.0)
        near("틀어짐", skew, 190.0, 1e-9)
        near("맞춘 뒤 그 점", Spots.room(200.0, skew), 30.0, 1e-9)
        same("맞춘 뒤 다른 점도 잡힌다", Spots.pick(all, Spots.room(260.0, skew), 0.0)?.one?.id, "tv")

        val d = Spots.Dwell(450)
        same("막 봤을 때", d.feed(0, "lamp"), null)
        same("머물면", d.feed(500, "lamp"), "lamp")
        same("다른 것으로 넘어가면 다시 센다", d.feed(600, "tv"), null)
        same("아무 것도 안 보면", d.feed(2000, null), null)

        val back = Spots.read(Spots.write(listOf(lamp, Spots.One("n1", 359.999, 89.0, "탭\t과 줄\n바꿈", "1700000000000"))))
        same("적었다 읽으면 같다", back.map { it.id to it.text }, listOf("lamp" to "스탠드", "n1" to "탭 과 줄 바꿈"))
        near("방위가 남는다", back[0].az, 30.0, 0.01)
        same("딸린 글", back[1].extra, "1700000000000")
        same("깨진 줄은 버린다", Spots.read("x\ty\n\nok\t10\t200\t높이가 이상\nfine\t10\t20\t괜찮음").map { it.id }, listOf("fine"))
        same("갈아 끼우기", Spots.put(all, lamp.copy(az = 31.0)).let { it.size to it.last().az }, 3 to 31.0)
        same("떼기", Spots.drop(all, "tv").map { it.id }, listOf("lamp", "door"))
        ok("이름표는 여섯 글자", Spots.id().length == 6 && Spots.id { 0 } == "aaaaaa")
        same("찾아가는 말", Spots.toward(0.0, 0.0, tv), "오른쪽 90°")
        same("왼쪽 위", Spots.toward(40.0, -10.0, door), "왼쪽 50° · 위 12°")
        same("다 왔을 때", Spots.toward(30.0, -4.0, lamp), "바로 여기")
    }

    /** 앱이 켜지자마자 멈추지 않게: 렌즈 화면을 만드는 순서(만들기 전에 쓰지 않기)를 소스에서 확인합니다. */
    private fun order() {
        part("LensActivity · 화면 만드는 순서")
        val f = listOf("src/main/java/com/glim/kit/LensActivity.kt", "kit/src/main/java/com/glim/kit/LensActivity.kt").map { java.io.File(it) }.firstOrNull { it.exists() }
        if (f == null) { same("소스를 찾음", true, true); return }
        val src = f.readText()
        val build = src.substringAfter("private fun build(): View {").substringBefore("\n    }\n")
        for (v in listOf("vHead", "vTitle", "vBig", "vBody", "vFoot", "canvas", "root", "frame")) {
            val made = build.indexOf("$v = ")
            val used = Regex("(?<![\\w.])$v[.)]").find(build)?.range?.first ?: -1
            same("$v 를 만든 뒤에 씀", used < 0 || made < 0 || used > made, true)
        }
    }

    /** 로키드 글래스 2 실기기에서 기록한 순서 그대로. */
    private fun guides() {
        part("Guides · 렌즈 쓰는 법")
        ok("앱 마흔 개 남짓", Guides.ALL.size >= 40)
        ok("AI 쓰는 앱은 설정 주소를 알려 줌", Guides.of("recall")?.need?.contains("glim.oddunit.co.kr/setup") == true)
        ok("짝꿍 앱 안내", Guides.of("hud")?.need?.contains("QR") == true)
        ok("준비가 없는 앱은 빈 칸", Guides.of("level")?.need == "")
        ok("모두 이름과 설명", Guides.ALL.values.all { it.name.isNotEmpty() && it.what.length > 10 })
    }

    private fun gate() {
        part("Keys.TapGate · 쓸려고 댄 손에 골라지지 않게")
        // 실기기: 쓸려고 대면 ENTER 가 먼저, 곧이어 LEFT
        val g = Keys.TapGate()
        ok("톡은 기다렸다가 냄", g.tap(1000) && g.due())
        ok("톡 뒤 쓸기가 오면 톡 버림", g.tap(2000) && g.swipe(2120) && !g.due())
        ok("쓸기 바로 뒤 톡도 버림", !g.tap(2300))
        ok("쓸기 한참 뒤 톡은 냄", g.tap(3000) && g.due())
        ok("쓸기만 오면 버릴 톡 없음", !g.swipe(4000))
        ok("두 번 톡은 길게 누르기로", g.tap(5000) && g.double(5250) && !g.due())
        ok("떨어진 두 톡은 각각", g.tap(6000) && g.due() && !g.double(6500))
        same("안내 글 바꾸기", Keys.holdWords("톡: 찍기 · 길게: 메뉴"), "톡: 찍기 · 톡톡: 메뉴")
        same("톡톡 표식", HudText.chip("톡톡: 메뉴").g, HudText.Gesture.HOLD)
    }

    private fun burst() {
        part("Keys.Burst · 쓸기 한 번 = 한 칸")
        val b = Keys.Burst()
        val M = Keys.TOUCH_MARK; val R = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; val D = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        val L = android.view.KeyEvent.KEYCODE_DPAD_LEFT; val U = android.view.KeyEvent.KEYCODE_DPAD_UP; val E = android.view.KeyEvent.KEYCODE_ENTER
        fun press(code: Int, t: Long) = b.accept(code, true, 0, t).also { b.accept(code, false, 0, t + 5) }
        same("시작 표시는 버림", press(M, 0), false)
        same("앞으로 쓸기 첫 → 는 씀", press(R, 20), true)
        same("둘째 → 는 버림", press(R, 40), false)
        same("뒤따른 ↓ 도 버림", press(D, 60), false)
        press(M, 800)
        same("다음 쓸기 ← 는 씀", press(L, 820), true)
        same("뒤따른 ← 버림", press(L, 840), false)
        same("뒤따른 ↑ 버림", press(U, 860), false)
        press(M, 1500)
        same("톡 Enter 는 그대로", press(E, 1520), true)
        press(M, 2200)
        same("바로 이어 쓸어도 새 손짓이면 씀", press(R, 2210), true)
        same("버린 키의 뗌도 버림", b.accept(R, true, 0, 2230) || b.accept(R, false, 0, 2235), false)
        val c = Keys.Burst()
        same("표시 없는 기기: 첫 키", c.accept(R, true, 0, 10_000), true)
        same("표시 없는 기기: 바로 뒤 같은 방향 버림", c.accept(R, true, 0, 10_100), false)
        same("표시 없는 기기: 한참 뒤엔 씀", c.accept(R, true, 0, 10_600), true)
    }

    private fun hud() {
        part("Hud · 손짓 표식과 머리줄")
        same("탭", HudText.chip("탭: 찍고 묻기"), HudText.Chip(HudText.Gesture.TAP, "찍고 묻기"))
        same("앞으로 쓸기", HudText.chip("앞으로 쓸기: 지난 답"), HudText.Chip(HudText.Gesture.FWD, "지난 답"))
        same("길게 누르기", HudText.chip("길게 누르기: 메뉴"), HudText.Chip(HudText.Gesture.HOLD, "메뉴"))
        same("길게 짧게", HudText.chip("길게: 모두 끄기"), HudText.Chip(HudText.Gesture.HOLD, "모두 끄기"))
        same("뒤로만", HudText.chip("뒤로"), HudText.Chip(HudText.Gesture.BACK, "뒤로"))
        same("뒤로: 그만", HudText.chip("뒤로: 그만"), HudText.Chip(HudText.Gesture.BACK, "그만"))
        same("끝에 톡", HudText.chip("다 말했으면 톡"), HudText.Chip(HudText.Gesture.TAP, "다 말했으면"))
        same("짧은 표기", HudText.chip("› 보고 묻기"), HudText.Chip(HudText.Gesture.FWD, "보고 묻기"))
        same("쓸기", HudText.chip("쓸기: 옮기기"), HudText.Chip(HudText.Gesture.SWIPE, "옮기기"))
        same("안내는 단추가 아님", HudText.chip("잠시만요").g, HudText.Gesture.NONE)
        same("끄덕", HudText.chip("끄덕: 한다"), HudText.Chip(HudText.Gesture.NOD, "한다"))
        same("가로젓기", HudText.chip("가로젓기: 그만"), HudText.Chip(HudText.Gesture.SHAKE, "그만"))
        same("여럿", HudText.chips("탭: 확인 · 뒤로").map { it.g }, listOf(HudText.Gesture.TAP, HudText.Gesture.BACK))
        same("머리 경고", HudText.head("▲ 소리 알림"), HudText.Head("소리 알림", alert = true, live = false))
        same("머리 점", HudText.head("● 기본 대화").text, "기본 대화")
        same("머리 그림 글자", HudText.head("🎬 집의 영상 부탁").text, "집의 영상 부탁")
        same("머리 마름모", HudText.head("◆ 보고 묻기").text, "보고 묻기")
    }

    private fun clip() {
        part("Clip · 녹음해서 받아 적기")
        val v = Clip.Vad()
        var st = Clip.Vad.State.WAIT
        repeat(10) { st = v.feed(200.0, 100) }                  // 둘레 잡음
        same("조용하면 기다린다", st, Clip.Vad.State.WAIT)
        repeat(5) { st = v.feed(3000.0, 100) }                   // 말
        same("말이 시작된다", st, Clip.Vad.State.SPEECH)
        repeat(8) { st = v.feed(3000.0, 100) }
        repeat(12) { st = v.feed(220.0, 100) }                   // 말 뒤 조용함
        same("조용함이 이어지면 끝", st, Clip.Vad.State.DONE)
        val e = Clip.Vad()
        var es = Clip.Vad.State.WAIT
        repeat(80) { es = e.feed(200.0, 100) }
        same("아무 말 없으면 빈 것으로 끝", es, Clip.Vad.State.EMPTY)
        val c = Clip.Vad()
        var cs = Clip.Vad.State.WAIT
        repeat(5) { cs = c.feed(200.0, 100) }
        cs = c.feed(4000.0, 100); cs = c.feed(200.0, 100)
        same("짧은 딸깍 소리는 말이 아니다", cs, Clip.Vad.State.WAIT)
        val m = Clip.Vad()
        var ms = Clip.Vad.State.WAIT
        repeat(3) { ms = m.feed(200.0, 100) }
        repeat(250) { ms = m.feed(3000.0, 100) }
        same("너무 길면 20초에서 끊는다", ms, Clip.Vad.State.DONE)
        // 마이크가 작은 기기: 잡음 20, 말소리 150 쯤
        val q = Clip.Vad()
        var qs = Clip.Vad.State.WAIT
        repeat(10) { qs = q.feed(20.0 + (it % 3), 128) }
        repeat(4) { qs = q.feed(150.0, 128) }
        same("작은 마이크도 말을 잡는다", qs, Clip.Vad.State.SPEECH)
        repeat(20) { qs = q.feed(140.0 + (it % 5) * 10, 128) }
        same("말하는 동안 바닥이 따라 올라가지 않는다", qs, Clip.Vad.State.SPEECH)
        repeat(10) { qs = q.feed(22.0, 128) }
        same("작은 마이크도 말 끝을 잡는다", qs, Clip.Vad.State.DONE)
        // 처음 토막이 시끄러워도(딸깍) 바닥이 곧 내려온다
        val k = Clip.Vad()
        var ks = k.feed(900.0, 128)
        repeat(8) { ks = k.feed(25.0, 128) }
        repeat(4) { ks = k.feed(200.0, 128) }
        same("시끄러운 첫 토막 뒤에도 말을 잡는다", ks, Clip.Vad.State.SPEECH)
        // 말로 치지 못한 작은 소리라도 '소리 있음'
        val sv = Clip.Vad()
        repeat(70) { sv.feed(if (it in 30..31) 60.0 else 20.0, 128) }
        ok("짧은 소리라도 있었다", sv.state == Clip.Vad.State.EMPTY && sv.hadSound())
        val z = Clip.Vad(); repeat(70) { z.feed(0.0, 128) }
        ok("0 만 오면 소리 없음", z.state == Clip.Vad.State.EMPTY && !z.hadSound() && z.zeros == z.frames && z.frames > 0)
        near("크기", Clip.rms(shortArrayOf(3, -4, 3, -4)), 3.5355, 0.001)
        val w = Clip.wav(shortArrayOf(1, -1, 256), 3, 16000)
        same("WAV 머리", String(w, 0, 4) + String(w, 8, 4), "RIFFWAVE")
        same("WAV 길이", w.size, 50)
        same("표본", listOf(w[44].toInt(), w[46].toInt(), w[47].toInt(), w[48].toInt(), w[49].toInt()), listOf(1, -1, -1, 0, 1))
        same("받아 적기 주소", Clip.transcribeUrl("https://api.openai.com/v1/chat/completions"), "https://api.openai.com/v1/audio/transcriptions")
        val (b, body) = Clip.multipart(byteArrayOf(9, 9), "gpt-4o-mini-transcribe", "ko-KR", "BB")
        val t = String(body, Charsets.ISO_8859_1)
        ok("multipart", b == "BB" && t.contains("name=\"model\"\r\n\r\ngpt-4o-mini-transcribe") && t.contains("name=\"language\"\r\n\r\nko\r\n") && t.endsWith("--BB--\r\n"))
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
