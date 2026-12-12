package com.glim.recall

import android.Manifest
import android.os.Bundle
import com.glim.kit.Ears
import com.glim.kit.Geo
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Serve
import com.glim.kit.Spot
import com.glim.kit.Voice
import java.util.TimeZone

/**
 * 기억 — 안경이 본 것을 적어 두었다가, 물으면 답합니다.
 *
 * "내 열쇠 어디 뒀지?" — "부엌 식탁 위, 검은 지갑 옆. 23분 전."
 * 눈길이 머문 것만 한 줄씩 글로 적고, 사진은 남기지 않습니다. 답에는 근거가 된 줄이 같이 뜹니다.
 * 기록에 없으면 "찾아줘" 로 넘어갑니다 — 방을 둘러보는 동안 안경이 대신 찾습니다.
 *
 *   탭          묻기 ("열쇠 어디 뒀지", "아까 그 가게 이름", "리모컨 찾아줘")
 *   쓸기        지난 기록 넘겨 보기 · 답의 근거 보기
 *   길게        멈춤(카메라까지 꺼짐), 방금 본 것 지우기, 며칠 기억할지, 휴대폰에서 보기
 *
 * 앱을 닫아도 계속 봅니다. 멈추려면 두 번 톡 해서 '멈춤'.
 * 사람은 수만 적고 생김새는 적지 않습니다. 긴 숫자는 가립니다. 기록은 사흘 뒤 지웁니다.
 */
class MainActivity : LensActivity() {

    private companion object { const val PORT = 8730 }

    private enum class Stage { HOME, HEAR, THINK, ANSWER, FIND, BROWSE }

    private lateinit var ears: Ears
    private lateinit var mind: Mind
    private lateinit var voice: Voice
    private lateinit var spot: Spot
    private val zone: TimeZone get() = TimeZone.getDefault()

    private var stage = Stage.HOME
    private var question = ""
    private var heard = ""
    private var answer: Journal.Answer? = null
    private var note = ""
    private var at = 0
    private var toFind = false
    private var saidSeen = false
    private var camera = true
    private var serve: Serve? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); mind = Mind(this); voice = Voice(this); spot = Spot(this)
        Mem.load(this)
        every(20_000) { if (stage == Stage.HOME) redraw() }
        draw()
    }

    override fun onResume() {
        super.onResume()
        Mem.onChange = { changed() }
        need(Manifest.permission.CAMERA) { ok -> camera = ok; sync(); draw() }
    }

    override fun onPause() { Mem.onChange = null; ears.stop(); Mem.save(this); super.onPause() }
    override fun onDestroy() { voice.shut(); serve?.stop(); super.onDestroy() }

    /** 보는 서비스를 켜고 끕니다. 멈춤이면 카메라까지 끕니다. 찾는 동안에는 멈춤이어도 켭니다. */
    private fun sync() {
        val want = camera && (!Mem.paused || Mem.findTarget != null)
        if (want && !Watch.on) Watch.start(this) else if (!want && Watch.on) Watch.stop(this)
    }

    private fun changed() {
        val seen = Mem.findSeen
        if (stage == Stage.FIND && seen != null && !saidSeen) { saidSeen = true; voice.say(Find.say(Mem.findTarget.orEmpty(), seen)) }
        redraw()
    }

    // ---- 묻기 ----

    private fun ask(find: Boolean = false) {
        toFind = find; note = ""
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || !ears.available) { note = "받아 적기가 없습니다. 두 번 톡 해서 '휴대폰에서 보기·묻기' 를 쓰세요"; stage = Stage.HOME; draw(); return@need }
            stage = Stage.HEAR; heard = ""; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; redraw() }
                override fun heard(said: String) { if (stage == Stage.HEAR) take(said) }
                override fun failed(reason: String) { if (stage == Stage.HEAR) { stage = Stage.HOME; note = reason; redraw() } }
            })
        }
    }

    /** 물음 하나를 받아 답하거나 찾습니다. 말로 온 것도, 휴대폰에서 글로 온 것도 여기로 옵니다. */
    private fun take(q: String) {
        ears.stop()
        if (q.isBlank()) { stage = Stage.HOME; note = "아무 말도 못 들었습니다"; redraw(); return }
        question = q.trim()
        if (toFind || Journal.wantsFind(q)) { find(Journal.target(q)); return }
        val picked = Journal.pick(Mem.all, q)
        if (picked.isEmpty()) { answer = Journal.Answer("아직 적어 둔 것이 없습니다", null, true); stage = Stage.ANSWER; redraw(); return }
        stage = Stage.THINK; redraw()
        val now = System.currentTimeMillis()
        mind.ask(Journal.ANSWER_SYSTEM, Journal.question(q, picked, now, zone), tokens = 160, max = 260, to = object : Mind.To {
            override fun done(whole: String) {
                val a = Journal.answer(whole, picked)
                answer = a; stage = Stage.ANSWER
                voice.say(a.text + (a.cite?.let { " " + Journal.ago(it.to, System.currentTimeMillis(), zone) + "." } ?: ""))
                redraw()
            }
            override fun failed(reason: String) { stage = Stage.HOME; note = reason; redraw() }
        })
    }

    private fun find(target: String) {
        if (target.isBlank()) { stage = Stage.HOME; note = "무엇을 찾을지 말해 주세요 — \"리모컨 찾아줘\""; redraw(); return }
        if (!camera) { stage = Stage.HOME; note = "카메라 권한이 없어 찾을 수 없습니다"; redraw(); return }
        Mem.findTarget = target; Mem.findSeen = null; Mem.findLooks = 0; saidSeen = false
        stage = Stage.FIND; sync()
        voice.say("$target. 천천히 둘러보세요.")
        redraw()
    }

    private fun endFind() { Mem.findTarget = null; Mem.findSeen = null; stage = Stage.HOME; sync(); redraw() }

    // ---- 손짓 ----

    override fun tap() {
        when (stage) {
            Stage.HOME, Stage.ANSWER -> ask()
            Stage.HEAR -> { ears.stop(); stage = Stage.HOME; draw() }
            Stage.FIND -> endFind()
            Stage.BROWSE -> { stage = Stage.HOME; draw() }
            Stage.THINK -> {}
        }
    }

    override fun next() {
        when (stage) {
            // 기록에 없다고 했으면 앞으로 쓸어 지금 찾습니다.
            Stage.ANSWER -> { val a = answer; if (a != null && a.missing) find(Journal.target(question)) else browse(a?.cite) }
            Stage.FIND -> if (Mem.findSeen != null) { Mem.findSeen = null; saidSeen = false; redraw() }
            Stage.BROWSE -> { if (at < Mem.all.size - 1) at++; draw() }
            Stage.HOME -> browse(null)
            else -> {}
        }
    }

    override fun prev() {
        when (stage) {
            Stage.BROWSE -> { if (at > 0) at--; draw() }
            Stage.HOME -> browse(null)
            Stage.ANSWER -> browse(answer?.cite)
            else -> {}
        }
    }

    private fun browse(from: Journal.Entry?) {
        if (Mem.all.isEmpty()) return
        at = from?.let { Mem.all.indexOf(it) }?.takeIf { it >= 0 } ?: (Mem.all.size - 1)
        stage = Stage.BROWSE; draw()
    }

    override fun back(): Boolean = when (stage) {
        Stage.HOME -> false
        Stage.FIND -> { endFind(); true }
        else -> { ears.stop(); mind.cancel(); stage = Stage.HOME; draw(); true }
    }

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add((if (Mem.paused) "이어 보기" else "멈춤 (카메라까지 끕니다)") to { Mem.pause(this, !Mem.paused); sync(); draw() })
        items.add("지금 찾기 (말하기)" to { ask(find = true) })
        items.add("오늘 하루 돌아보기" to { day() })
        if (question.isNotBlank() && stage == Stage.ANSWER) items.add("지금 찾기: ${Journal.target(question)}" to { find(Journal.target(question)) })
        items.add("방금 10분 본 것 지우기" to { Mem.forget(this, System.currentTimeMillis() - 10 * 60_000L); note = "지난 10분을 지웠습니다"; stage = Stage.HOME; draw() })
        items.add("모두 지우기 (${Mem.all.size}줄)" to { Mem.wipe(this); note = "모두 지웠습니다"; stage = Stage.HOME; draw() })
        items.add("기억하는 기간: ${Mem.keepDays}일 → ${when (Mem.keepDays) { 1 -> 3; 3 -> 7; else -> 1 }}일" to { Mem.keep(this, when (Mem.keepDays) { 1 -> 3; 3 -> 7; else -> 1 }); draw() })
        items.add((if (serve == null) "휴대폰에서 보기·묻기" else "휴대폰에서 보기 끄기") to { share() })
        tools("기억", extra = items)
    }

    /** 오늘 적힌 것만 보고 하루를 세 줄로 돌아봅니다. 기록에 없는 것은 말하지 않습니다. */
    private fun day() {
        val zone = java.util.TimeZone.getDefault()
        val today = Journal.today(Mem.all, System.currentTimeMillis(), zone)
        var lines: List<String> = if (today.isEmpty()) listOf("오늘 적어 둔 것이 아직 없습니다") else emptyList()
        var failed = ""
        val modal = object : Modal {
            override fun draw() = paint("◆ 기억 · 오늘 하루 · ${today.size}줄에서",
                when { failed.isNotEmpty() -> failed; lines.isEmpty() -> "돌아보는 중…"; else -> lines[0] }, lines.drop(1), "탭: 닫기")
            override fun tap() { close() }
        }
        open(modal)
        if (today.isEmpty()) return
        com.glim.kit.Mind(this).ask(Journal.DAY_SYSTEM, Journal.dayAsk(today, zone), null, tokens = 200, max = 400, raw = true, to = object : com.glim.kit.Mind.To {
            override fun done(whole: String) { lines = Journal.dayLines(whole).ifEmpty { listOf("돌아볼 말을 받지 못했습니다") }; if (busy) modal.draw() }
            override fun failed(reason: String) { failed = reason; if (busy) modal.draw() }
        })
    }

    /** 같은 Wi-Fi 의 휴대폰에서 기록을 훑어보고, 글로 물을 수 있게 합니다. 켠 동안에만 열립니다. */
    private fun share() {
        val on = serve
        if (on != null) { on.stop(); serve = null; draw(); return }
        val key = Serve.key()
        val s = Serve(PORT, key) { req ->
            val now = System.currentTimeMillis()
            if (req.method == "POST" && req.path == "/ask") {
                val q = req.form["q"].orEmpty().trim().take(120)
                if (q.isNotEmpty()) ui.post { toFind = false; take(q) }
                Serve.Reply(303, "/?k=$key")
            } else {
                val q = req.query["q"].orEmpty().trim().take(40)
                val sb = StringBuilder()
                sb.append("<form method=post action='/ask?k=$key'><input name=q placeholder='안경에 물어보기 — 열쇠 어디 뒀지'><button>안경에 묻기 (답은 렌즈에 뜹니다)</button></form>")
                sb.append("<form method=get action='/'><input type=hidden name=k value='$key'><input name=q placeholder='기록에서 낱말 찾기' value=\"${Serve.esc(q)}\"><button>찾기</button></form>")
                val days = Journal.days(Mem.all, now, zone, q)
                if (days.isEmpty()) sb.append("<p><small>").append(if (q.isEmpty()) "아직 적어 둔 것이 없습니다." else "그 낱말이 든 줄이 없습니다.").append("</small></p>")
                for ((day, list) in days) {
                    sb.append("<h1>").append(day).append(" <small>").append(list.size).append("</small></h1><ul>")
                    for (e in list.take(400)) sb.append("<li><time>").append(Journal.clock(e.to, zone)).append("</time> ").append(Serve.esc(e.text)).append("</li>")
                    sb.append("</ul>")
                }
                Serve.Reply(200, Serve.page("Glim 기억 ${Mem.all.size}줄", sb.toString()))
            }
        }
        if (!s.start()) { note = "자리($PORT)를 열지 못했습니다"; draw(); return }
        serve = s; stage = Stage.HOME; draw()
    }

    // ---- 렌즈 ----

    /** 그 줄을 적은 곳이 여기서 얼마나 떨어져 있는지. 자리를 모르면 빈 글. */
    private fun whereFrom(e: Journal.Entry): String {
        val lat = e.lat ?: return ""; val lon = e.lon ?: return ""
        val here = spot.peek() ?: return ""
        val d = Geo.meters(here.at, Geo.At(lat, lon))
        return if (d < 40) "이 근처에서 봄" else "여기서 ${if (d < 1000) "${Math.round(d / 10) * 10}m" else "%.1fkm".format(d / 1000)} ${Geo.compass(Geo.bearing(here.at, Geo.At(lat, lon)))}쪽에서 봄"
    }

    override fun draw() {
        val now = System.currentTimeMillis()
        val url = serve?.url()
        when (stage) {
            Stage.HOME -> {
                val state = when {
                    !camera -> "카메라 권한 없음"
                    Mem.paused -> "멈춤"
                    Watch.on -> "보는 중 ●"
                    else -> "켜는 중"
                }
                val rows = Mem.all.takeLast(3).reversed().flatMap { e -> listOf(Journal.ago(e.to, now, zone) + " · " + Journal.clock(e.to, zone), "  " + Lens.clip(e.text, Lens.COLS - 2)) }
                paint("◆ 기억 · $state",
                    note.ifEmpty { Mem.status.ifEmpty { if (Mem.all.isEmpty()) "보는 대로 적어 둡니다" else "${Mem.all.size}줄 · 탭하고 물어보세요" } },
                    if (rows.isEmpty()) listOf("눈길이 머문 것만 한 줄씩 글로 적습니다.", "사진은 남기지 않습니다.", "", "\"열쇠 어디 뒀지?\" · \"리모컨 찾아줘\"") else rows,
                    url ?: if (Mem.paused) "길게: 이어 보기" else "탭: 묻기 · 쓸기: 지난 기록 · 길게: 멈춤",
                    hot = !camera || (Mem.status.isNotEmpty() && note.isEmpty()))
            }
            Stage.HEAR -> paint("◆ 기억 · 듣는 중", if (toFind) "무엇을 찾을까요?" else "무엇이 궁금한가요?",
                heard.ifEmpty { if (toFind) "\"리모컨\" · \"안경\" · \"충전기\"" else "\"내 열쇠 어디 뒀지?\"\n\"아까 그 가게 이름 뭐였지?\"\n\"리모컨 찾아줘\"" }, "탭: 그만")
            Stage.THINK -> paint("◆ 기억", "기록을 뒤지는 중…", "\"$question\"", "뒤로 가기: 그만")
            Stage.ANSWER -> {
                val a = answer ?: return
                val c = a.cite
                val body = if (c == null) emptyList() else (listOf("근거 · " + Journal.whenSay(c.to, now, zone)) + Lens.wrap(c.text).take(3) + listOf(whereFrom(c)).filter { it.isNotEmpty() })
                paint("◆ 기억 · \"" + Lens.clip(question, 22) + "\"", a.text, body,
                    if (a.missing) "앞으로 쓸기: 지금 찾기 · 탭: 다시 묻기" else "쓸기: 앞뒤 기록 · 탭: 다시 묻기",
                    hot = a.missing, big = c?.let { Journal.ago(it.to, now, zone) }.orEmpty())
            }
            Stage.FIND -> {
                val t = Mem.findTarget.orEmpty(); val s = Mem.findSeen
                if (s != null) paint("▲ 찾았습니다 · $t", if (s.where == "가운데") "바로 앞" else s.where, s.note, "탭: 닫기 · 앞으로 쓸기: 다른 곳 찾기", hot = true, big = s.arrow)
                else paint("◆ 찾는 중 · $t", Mem.status.ifEmpty { "천천히 둘러보세요" }, "고개가 멈출 때마다 한 장씩 봅니다.\n지금까지 ${Mem.findLooks}번 봤습니다.", "탭: 그만")
            }
            Stage.BROWSE -> {
                val e = Mem.all.getOrNull(at) ?: run { stage = Stage.HOME; draw(); return }
                paint("◆ 기록 ${at + 1}/${Mem.all.size} · " + Journal.whenSay(e.to, now, zone), "",
                    Lens.wrap(e.text).take(5) + listOf(if (e.to - e.from > 60_000) "${(e.to - e.from) / 60_000}분 동안 봄" else "").filter { it.isNotEmpty() },
                    "쓸기: 앞뒤 · 탭: 닫기", big = Journal.ago(e.to, now, zone))
            }
        }
    }
}
