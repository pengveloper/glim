package com.glim.ask

/**
 * 순수 로직만 돌려 보는 확인용 실행기.
 *
 * 안드로이드 SDK 없이 `kotlinc` 만으로 Setup · Lens · Flow 를 그대로 돌려 볼 수 있게 둔 것입니다.
 * 정식 시험은 같은 폴더의 JUnit 쪽이고, 이 파일은 기기도 네트워크도 없는 자리에서 쓰는 도구입니다.
 *
 *   java -cp kotlin-compiler-embeddable.jar org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
 *        Setup.kt Lens.kt Flow.kt Check.kt -include-runtime -d check.jar
 *   java -jar check.jar
 */
object Check {

    private var pass = 0
    private var fail = 0

    private fun ok(what: String, cond: Boolean, got: Any? = null) {
        if (cond) { pass++ } else { fail++; println("  FAIL  $what" + if (got != null) "  (받은 값: $got)" else "") }
    }

    /** @return 실패한 수. 0 이면 다 통과. */
    fun run(): Int {
        pass = 0; fail = 0
        setup()
        lens()
        flow()
        println()
        println(if (fail == 0) "통과 $pass, 실패 0" else "통과 $pass, 실패 $fail")
        return fail
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (run() > 0) kotlin.system.exitProcess(1)
    }

    private fun setup() {
        println("Setup — 설정 QR 읽기")

        val r = Setup.parse("GLIM1 url=http://192.168.0.12:11434/v1 model=qwen2.5-vl key=sk-abc name=\"거실 PC\"")
        ok("좋은 QR 은 읽힌다", r is Setup.Result.Ok)
        val c = (r as Setup.Result.Ok).conf
        ok("주소", c.url == "http://192.168.0.12:11434/v1", c.url)
        ok("모델", c.model == "qwen2.5-vl", c.model)
        ok("키", c.key == "sk-abc", c.key)
        ok("따옴표 안의 빈칸을 지킨다", c.name == "거실 PC", c.name)
        ok("이름이 있으면 이름을 쓴다", c.label() == "거실 PC", c.label())
        ok("호스트", c.host() == "192.168.0.12", c.host())
        ok("집 안 주소로 본다", c.isLocal())
        ok("끝점에 /chat/completions 를 붙인다",
            c.chatUrl() == "http://192.168.0.12:11434/v1/chat/completions", c.chatUrl())

        val noV1 = Setup.parse("GLIM1 url=https://api.example.com model=m")
        val c2 = (noV1 as Setup.Result.Ok).conf
        ok("/v1 이 없으면 넣어 준다", c2.chatUrl() == "https://api.example.com/v1/chat/completions", c2.chatUrl())
        ok("바깥 주소는 집 안이 아니다", !c2.isLocal())
        ok("이름이 없으면 호스트를 쓴다", c2.label() == "api.example.com", c2.label())

        val full = Setup.parse("GLIM1 url=https://api.example.com/v1/chat/completions model=m")
        ok("이미 끝점이면 그대로 둔다",
            (full as Setup.Result.Ok).conf.chatUrl() == "https://api.example.com/v1/chat/completions")

        ok("172.16~31 은 집 안", (Setup.parse("GLIM1 url=http://172.20.1.5:8000 model=m") as Setup.Result.Ok).conf.isLocal())
        ok("172.32 는 집 안이 아니다", !(Setup.parse("GLIM1 url=http://172.32.1.5:8000 model=m") as Setup.Result.Ok).conf.isLocal())

        ok("다른 QR 은 거른다", Setup.parse("https://example.com") is Setup.Result.Bad)
        ok("빈 QR 은 거른다", Setup.parse("") is Setup.Result.Bad)
        ok("주소가 없으면 거른다", Setup.parse("GLIM1 model=m") is Setup.Result.Bad)
        ok("모델이 없으면 거른다", Setup.parse("GLIM1 url=http://a.b") is Setup.Result.Bad)
        ok("http 가 아니면 거른다", Setup.parse("GLIM1 url=ftp://a.b model=m") is Setup.Result.Bad)
        ok("키는 없어도 된다", (Setup.parse("GLIM1 url=http://a.b model=m") as Setup.Result.Ok).conf.key == "")

        // 다른 Glim 앱에 넘겨줄 때는 같은 한 줄로 적습니다.
        val whole = Setup.Conf("http://192.168.0.7:11434", "qwen2.5vl", "sk-1", "거실 PC", "https://ask.example.kr", "id.access", "s3cret")
        ok("적었다 읽으면 같다", (Setup.parse(Setup.write(whole)) as? Setup.Result.Ok)?.conf == whole, Setup.write(whole))
        ok("빈 칸은 적지 않는다", Setup.write(Setup.Conf("http://a.b", "m")) == "GLIM1 url=http://a.b model=m", Setup.write(Setup.Conf("http://a.b", "m")))

        // ---- 집·밖 두 주소 ----
        val both = (Setup.parse(
            "GLIM1 url=http://192.168.0.10:11434/v1 away=https://ask.example.com/v1 model=m " +
                "cfid=abc.access cfsecret=s3cret key=sk-1"
        ) as Setup.Result.Ok).conf
        val HOME = Setup.Conf.Road.HOME
        val AWAY = Setup.Conf.Road.AWAY

        ok("밖 주소를 읽는다", both.away == "https://ask.example.com/v1", both.away)
        ok("두 길 다 있다", both.has(HOME) && both.has(AWAY))
        ok("집부터 가 본다", both.order() == listOf(HOME, AWAY), both.order())
        ok("밖 끝점", both.chatUrl(AWAY) == "https://ask.example.com/v1/chat/completions", both.chatUrl(AWAY))
        ok("집 끝점", both.chatUrl(HOME) == "http://192.168.0.10:11434/v1/chat/completions")
        ok("밖 호스트", both.host(AWAY) == "ask.example.com", both.host(AWAY))
        ok("밖은 집 안이 아니다", !both.isLocal(AWAY))
        ok("집은 집 안이다", both.isLocal(HOME))

        // Access 토큰은 밖 주소에만 붙입니다
        ok("집에는 Access 토큰을 안 붙인다",
            both.headers(HOME).keys == setOf("Authorization"), both.headers(HOME).keys)
        ok("밖에는 붙인다",
            both.headers(AWAY).keys == setOf("Authorization", "CF-Access-Client-Id", "CF-Access-Client-Secret"),
            both.headers(AWAY).keys)
        ok("토큰 값", both.headers(AWAY)["CF-Access-Client-Secret"] == "s3cret")
        ok("키가 없으면 Authorization 도 없다",
            (Setup.parse("GLIM1 url=http://a.b model=m away=https://c.d") as Setup.Result.Ok)
                .conf.headers(AWAY).isEmpty())
        ok("토큰이 반쪽이면 안 붙인다",
            (Setup.parse("GLIM1 url=http://a.b model=m away=https://c.d cfid=only") as Setup.Result.Ok)
                .conf.headers(AWAY).isEmpty())

        val homeOnly = (Setup.parse("GLIM1 url=http://192.168.0.10:11434/v1 model=m") as Setup.Result.Ok).conf
        ok("밖 주소가 없으면 집 하나만", homeOnly.order() == listOf(HOME), homeOnly.order())
        ok("밖 주소가 없으면 has 는 false", !homeOnly.has(AWAY))

        ok("밖 주소도 http 로 시작해야 한다",
            Setup.parse("GLIM1 url=http://a.b model=m away=ftp://c.d") is Setup.Result.Bad)

        ok("길 이름", both.roadName(AWAY) == "밖" && both.roadName(HOME) == "집",
            both.roadName(HOME))
        ok("이름을 넣었으면 집 쪽에 그 이름",
            (Setup.parse("GLIM1 url=http://a.b model=m name=작업실") as Setup.Result.Ok).conf.roadName(HOME) == "작업실")
    }

    private fun lens() {
        println("Lens — 렌즈 폭에 맞춰 줄 나누기")

        ok("한글은 두 칸", Lens.cols('가') == 2)
        ok("로마자는 한 칸", Lens.cols('a') == 1)
        ok("섞인 글의 폭", Lens.width("가a") == 3, Lens.width("가a"))

        val w = Lens.wrap("텀블러 하나와 머그컵, 그 오른쪽에 노트북이 열려 있습니다.", 20)
        ok("모든 줄이 폭 안에 든다", w.all { Lens.width(it) <= 20 }, w)
        ok("낱말 가운데서 끊지 않는다", w.none { it.startsWith(" ") || it.endsWith(" ") }, w)
        ok("글자를 잃지 않는다",
            w.joinToString("").replace(" ", "") ==
                "텀블러 하나와 머그컵, 그 오른쪽에 노트북이 열려 있습니다.".replace(" ", ""), w)

        val long = Lens.wrap("abcdefghijklmnopqrstuvwxyz0123456789", 10)
        ok("한 줄보다 긴 낱말은 그때만 끊는다", long.all { it.length <= 10 } && long.size == 4, long)

        val keep = Lens.wrap("첫 줄\n둘째 줄", 20)
        ok("넣어 둔 줄바꿈을 지킨다", keep.size == 2, keep)

        ok("빈 글은 빈 목록", Lens.wrap("", 20).isEmpty())
        ok("쪽으로 묶는다", Lens.pages(List(13) { "x" }, 6).size == 3)
        ok("오는 중에는 마지막 쪽", Lens.tail(List(10) { "$it" }, 3) == listOf("7", "8", "9"))
        ok("짧으면 그대로", Lens.tail(listOf("a", "b"), 6) == listOf("a", "b"))
        ok("막대 절반", Lens.bar(0.5f) == "■".repeat(10) + "□".repeat(10), Lens.bar(0.5f))
        ok("막대는 0..1 로 가둔다", Lens.bar(9f) == "■".repeat(20))
    }

    private fun flow() {
        println("Flow — 보고 묻기 흐름")

        val conf = Setup.Conf("http://a.b/v1", "m")
        var s = Flow.State()
        ok("처음엔 설정이 없다", s.stage == Flow.Stage.NEED_SETUP)
        ok("설정 전에는 탭이 아무것도 안 한다", Flow.act(s, Flow.Act.TAP).todo == Flow.Do.Nothing)

        s = Flow.onConf(s, conf)
        ok("설정이 들어오면 대기", s.stage == Flow.Stage.IDLE)

        var step = Flow.act(s, Flow.Act.TAP)
        ok("대기에서 탭하면 찍는다", step.todo == Flow.Do.Capture)
        s = Flow.onShot(step.state)
        ok("찍으면 보낼지 묻는다", s.stage == Flow.Stage.SHOT && s.hasShot)

        step = Flow.act(s, Flow.Act.TAP)
        ok("찍은 뒤 탭하면 듣는다", step.todo == Flow.Do.Listen && step.state.stage == Flow.Stage.LISTEN)
        s = step.state

        s = Flow.onHearing(s, "책상 위에")
        ok("중간 결과가 보인다", s.question == "책상 위에", s.question)

        step = Flow.onHeard(s, "책상 위에 뭐가 있어", "앞에 뭐가 보여?")
        ok("말이 끝나면 보낸다", step.todo == Flow.Do.Send)
        ok("질문이 담긴다", step.state.question == "책상 위에 뭐가 있어")

        s = Flow.onSending(step.state)
        ok("받는 중", s.stage == Flow.Stage.STREAM)
        ok("첫 번째 질문", s.turn == 1, s.turn)

        s = Flow.onPiece(s, "텀블러")
        ok("오는 대로 붙는다", s.answer == "텀블러")
        s = Flow.onFinished(s, "텀블러 하나가 있습니다.")
        ok("다 오면 답", s.stage == Flow.Stage.DONE)

        // 이어 묻기: 사진을 그대로 두고 다시 듣는다
        step = Flow.act(s, Flow.Act.TAP)
        ok("답에서 탭하면 다시 듣는다", step.todo == Flow.Do.Listen)
        ok("사진은 그대로 들고 있다", step.state.hasShot)
        s = Flow.onSending(Flow.onHeard(step.state, "상표도 보여?", "앞에 뭐가 보여?").state)
        ok("두 번째 질문", s.turn == 2, s.turn)

        // 뒤로 쓸기는 어디서든 처음으로
        val back = Flow.act(Flow.onFinished(s, "네"), Flow.Act.SWIPE_B)
        ok("뒤로 쓸면 사진을 버린다", back.todo == Flow.Do.DropShot)
        ok("뒤로 쓸면 대기로", back.state.stage == Flow.Stage.IDLE && !back.state.hasShot)
        ok("설정은 남는다", back.state.conf == conf)

        // 빈 말은 기본 질문으로
        val empty = Flow.onHeard(Flow.State(stage = Flow.Stage.LISTEN, conf = conf), "   ", "앞에 뭐가 보여?")
        ok("아무 말 없으면 기본 질문", empty.state.question == "앞에 뭐가 보여?", empty.state.question)

        // 빈 답은 잘못된 것으로
        val blank = Flow.onFinished(Flow.State(stage = Flow.Stage.STREAM, conf = conf), "  ")
        ok("빈 답은 실패로 본다", blank.stage == Flow.Stage.FAILED)

        // 받는 중에는 탭이 듣지 않는다
        ok("받는 중 탭은 무시", Flow.act(Flow.State(stage = Flow.Stage.STREAM), Flow.Act.TAP).todo == Flow.Do.Nothing)
        ok("받는 중 뒤로 쓸기는 멈춤", Flow.act(Flow.State(stage = Flow.Stage.STREAM), Flow.Act.SWIPE_B).todo == Flow.Do.Cancel)

        // 안내와 실제가 같은 곳을 본다
        for (stage in Flow.Stage.entries) {
            val st = Flow.State(stage = stage, conf = conf)
            for (a in Flow.Act.entries) {
                val moved = Flow.act(st, a).let { it.state != st || it.todo != Flow.Do.Nothing }
                ok("$stage 에서 $a : 안내와 동작이 맞는다", moved == (a in st.accepts()) || !moved)
            }
        }

        // 카메라가 안 되면 대기로 돌아간다
        val shotFail = Flow.onShotFailed(Flow.State(stage = Flow.Stage.BUSY, conf = conf, hasShot = true), "못 찍었습니다")
        ok("못 찍으면 사진이 없다", !shotFail.hasShot)
        ok("못 찍으면 이유가 남는다", shotFail.reason == "못 찍었습니다")
    }
}
