package com.glim.room

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.util.Base64
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Voice
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 대화방 — 주제별 방과 이어지는 맥락으로 묻고 답합니다.
 *
 * 방과 기록은 내 대화방 서버에 있습니다. 처음 열면 여섯 자리 숫자가 뜨고, 휴대폰의 대화방 화면
 * (연결 › 안경 짝짓기)에 그 숫자를 넣으면 이 안경이 이어집니다.
 *
 *   탭              말하기 / 그만 듣기 / 기다리는 중이면 그만두기 / 실패했으면 다시 보내기
 *   앞으로·뒤로 쓸기  긴 답 넘기기, 목록에서 고르기
 *   길게             방 목록 · 지난 대화 · 새 방 · 소리로 읽기 · 다시 짝짓기
 *
 * "새 방 제주 여행", "여행 방으로", "방 목록", "기억해 둬 …", "이게 뭐야" 같은 말은 서버가 알아듣습니다.
 *
 * 끊김에 강하게: 닿지 못하면 같은 물음 번호로 두 번까지 다시 보냅니다(서버가 두 번 적지 않습니다).
 * 그래도 안 되면 물음을 들고 있다가 탭 한 번으로 다시 보냅니다.
 */
class MainActivity : LensActivity() {

    private enum class Stage { INTRO, PAIR, HOME, HEAR, THINK, SHOT, ANSWER, ROOMS, RECENT, FAIL }

    private lateinit var ears: Ears
    private lateinit var eye: Eye
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("room", Context.MODE_PRIVATE) }

    private var stage = Stage.HOME
    private var base = Talk.DEFAULT_BASE
    private var key = ""
    private var device = ""
    private var room = ""
    private var heard = ""
    private var answer = ""
    private var page = 0
    private var why = ""
    private var code = ""
    private var aloud = true
    private var camOk = false
    private var online: Boolean? = null
    private var rooms: Talk.Rooms? = null
    private var pick = 0
    private var recent: Talk.Recent? = null
    private var recentAt = 0
    private var lastLine = ""
    /** 실패했을 때 다시 보낼 물음: (번호, 글, 사진) */
    private var pending: Triple<String, String, String?>? = null
    @Volatile private var turn = 0
    private var intro = 0
    private lateinit var qr: ImageView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); eye = Eye(this); voice = Voice(this)
        // 안경에 받아 적기가 없으면, 녹음해서 대화방 서버에 맡깁니다(서버가 넣어 둔 OpenAI 모델로 받아 적습니다).
        ears.cloud = object : Ears.Cloud {
            override fun hear(wav: ByteArray, lang: String, done: (String?, String?) -> Unit) {
                Thread({
                    val (st, body) = http("POST", "$base/agent/hear", null, auth() + mapOf("Content-Type" to "audio/wav", "x-lang" to lang), wav)
                    if (st == 401) ui.post { forget() }
                    val text = Talk.heard(body)
                    if (text != null) done(text, null) else done(null, Talk.hearFail(st, body))
                }, "room-hear").start()
            }
        }
        qr = ImageView(this).apply { visibility = View.GONE; setBackgroundColor(Color.BLACK) }
        // 글자는 왼쪽 절반에 두고, QR 은 오른쪽에 둡니다(렌즈 너비의 4할 남짓).
        val side = minOf((resources.displayMetrics.widthPixels * 0.42f).toInt(), (170 * resources.displayMetrics.density).toInt())
        canvas.addView(qr, FrameLayout.LayoutParams(side, side, Gravity.END or Gravity.CENTER_VERTICAL))
        base = Talk.base(keep.getString("base", null)) ?: Talk.DEFAULT_BASE
        key = keep.getString("key", "").orEmpty()
        device = keep.getString("device", null) ?: UUID.randomUUID().toString().also { keep.edit().putString("device", it).apply() }
        room = keep.getString("room", "").orEmpty()
        lastLine = keep.getString("last", "").orEmpty()
        aloud = keep.getBoolean("aloud", true)
        when {
            !keep.getBoolean("intro", false) -> { stage = Stage.INTRO; draw() }
            key.isEmpty() -> pair()
            else -> { stage = Stage.HOME; draw(); refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok -> if (ok) eye.start(ready = { camOk = true }, fail = { camOk = false }) }
        if (key.isNotEmpty() && stage == Stage.HOME) refresh()
    }

    override fun onPause() {
        ears.stop(); eye.stop(); camOk = false; voice.hush()
        if (stage == Stage.HEAR) stage = Stage.HOME
        super.onPause()
    }

    override fun onDestroy() { turn++; voice.shut(); super.onDestroy() }

    // ---- 서버와 ----

    private fun http(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap(), bytes: ByteArray? = null): Pair<Int, String?> = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = if (bytes != null) 30_000 else 15_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (method == "POST") { c.doOutput = true; c.outputStream.use { it.write(bytes ?: (body ?: "").toByteArray()) } }
        val st = c.responseCode
        val s = if (st in 200..299) c.inputStream.bufferedReader().readText() else null
        c.disconnect(); st to s
    } catch (e: Exception) { -1 to null }

    private fun auth() = mapOf("Authorization" to "Bearer $key")
    private fun userQ() = "user=" + URLEncoder.encode(device, "UTF-8")

    /** 첫 화면에 띄울 것: 지금 방 이름과 마지막으로 나눈 말. 닿지 않아도 지난번 것을 그대로 보여 줍니다. */
    private fun refresh() {
        Thread({
            val (st, body) = http("GET", "$base/agent/recent?${userQ()}", headers = auth())
            val r = Talk.recent(body)
            ui.post {
                online = st in 200..299
                if (st == 401) { forget(); return@post }
                if (r != null) {
                    recent = r
                    if (r.title.isNotEmpty()) { room = r.title; keep.edit().putString("room", room).apply() }
                    r.lines.lastOrNull { !it.me }?.let { lastLine = it.text; keep.edit().putString("last", lastLine).apply() }
                }
                if (stage == Stage.HOME && !busy) draw()
            }
        }, "room-refresh").start()
    }

    private fun forget() { key = ""; keep.edit().remove("key").apply(); pair() }

    // ---- 짝짓기 ----

    private fun pair() {
        stage = Stage.PAIR; code = ""; why = "숫자를 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val p = Talk.pairStart(http("POST", "$base/pair/start").second)
            ui.post {
                if (mine != turn) return@post
                if (p == null) { why = "서버에 닿지 못했습니다. 6초 뒤 다시 해 봅니다"; draw(); later(6000) { if (mine == turn) pair() }; return@post }
                code = p.code; why = "휴대폰에서 넣어 주기를 기다리는 중…"
                qr.setImageBitmap(qrBitmap(Talk.pairLink(base, p.code))); draw()
                poll(p, System.currentTimeMillis() + p.minutes * 60_000L, mine)
            }
        }, "room-pair").start()
    }

    private fun poll(p: Talk.Pair, until: Long, mine: Int) {
        Thread({
            val got = Talk.pairPoll(http("GET", "$base/pair/poll?id=${p.id}", headers = mapOf("x-pair" to p.poll)).second)
            ui.post {
                if (mine != turn) return@post
                when {
                    got == null || System.currentTimeMillis() > until -> pair()
                    got.isEmpty() -> later(2500) { if (mine == turn) poll(p, until, mine) }
                    else -> { key = got; keep.edit().putString("key", got).apply(); stage = Stage.HOME; why = "이어졌습니다! 톡 두드리고 말해 보세요"; online = true; draw(); refresh() }
                }
            }
        }, "room-poll").start()
    }

    // ---- 듣고 묻기 ----

    private fun listen() {
        voice.hush()
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { fail("마이크 권한이 있어야 말할 수 있습니다"); return@need }
            if (!ears.available) { fail("이 안경에서는 받아 적기를 쓸 수 없습니다"); return@need }
            stage = Stage.HEAR; heard = ""; why = ""; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; if (!busy) draw() }
                override fun heard(said: String) {
                    if (stage != Stage.HEAR) return
                    if (said.isBlank()) { stage = Stage.HOME; why = "들린 말이 없습니다. 톡 두드리고 다시 말해 주세요"; draw() } else ask(said.trim())
                }
                override fun failed(reason: String) { if (stage == Stage.HEAR) { stage = Stage.HOME; why = "잘 듣지 못했습니다. 톡 두드리고 다시 말해 주세요"; draw() } }
            })
        }
    }

    /** @param id 같은 물음을 다시 보낼 때는 같은 번호를 씁니다. */
    private fun ask(text: String, image: String? = null, id: String = System.currentTimeMillis().toString(), attempt: Int = 0) {
        heard = text; if (attempt == 0) { answer = ""; page = 0 }
        stage = Stage.THINK; why = if (attempt > 0) "다시 보내는 중… (${attempt + 1}번째)" else ""; draw()
        val mine = ++turn
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val body = Talk.ask(id, device, text, image, now)
        Thread({
            val reply = Talk.Reply()
            var status = 0
            try {
                val c = URL("$base/agent/sse").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 10_000; c.readTimeout = 45_000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("x-glim-client", "aiui")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                status = c.responseCode
                if (status == 200) c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (l in lines) {
                        if (mine != turn) break
                        if (reply.feed(l)) {
                            val t = reply.text.toString()
                            ui.post { if (mine == turn) { answer = t; why = ""; if (stage == Stage.THINK) stage = Stage.ANSWER; if (!busy) draw() } }
                        }
                        if (reply.done) break
                    }
                }
                c.disconnect()
            } catch (e: Exception) { if (status == 0 || status == 200) status = -1 }
            ui.post {
                if (mine != turn) return@post
                online = status > 0
                val got = reply.text.isNotEmpty()
                when {
                    status == 401 -> forget()
                    reply.photo && image == null -> shoot(text, id)
                    reply.done && got -> done(reply)
                    else -> {
                        val wait = Talk.retryAfter(attempt, status, got)
                        if (wait != null) { why = "연결이 불안정합니다. 다시 보내는 중…"; draw(); later(wait) { if (mine == turn) ask(text, image, id, attempt + 1) } }
                        else if (got) { answer = reply.text.toString() + " …(끊김)"; pending = Triple(id, text, image); stage = Stage.ANSWER; why = "답이 끊겼습니다 · 톡: 다시 받기"; draw() }
                        else { pending = Triple(id, text, image); fail(Talk.failSay(status) + " · 톡: 다시 보내기") }
                    }
                }
            }
        }, "room-ask").start()
    }

    private fun done(reply: Talk.Reply) {
        pending = null
        answer = reply.text.toString(); stage = Stage.ANSWER; page = 0; why = ""
        lastLine = answer; keep.edit().putString("last", answer).apply()
        if (reply.room.isNotEmpty()) { room = reply.room; keep.edit().putString("room", room).apply() }
        rooms = null; recent = null
        if (aloud) voice.say(answer)
        draw()
    }

    /** 서버가 사진을 부탁하면 한 장 찍어 같은 물음과 함께 다시 보냅니다. 사진은 남기지 않습니다. */
    private fun shoot(text: String, id: String) {
        if (!camOk) { fail("카메라가 준비되지 않았습니다. 잠시 뒤 다시 물어봐 주세요"); return }
        stage = Stage.SHOT; draw()
        eye.shot(ok = { jpeg -> ask(text, "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP), id + "p") }, fail = { fail(it) })
    }

    private fun fail(reason: String) { stage = Stage.FAIL; why = reason; draw() }

    // ---- 방 목록 · 지난 대화 ----

    private fun openRooms() {
        stage = Stage.ROOMS; rooms = null; why = "방 목록을 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val (st, body) = http("GET", "$base/agent/rooms?${userQ()}", headers = auth())
            val r = Talk.rooms(body)
            ui.post {
                if (mine != turn) return@post
                if (st == 401) { forget(); return@post }
                if (r == null) { fail(Talk.failSay(st)); return@post }
                rooms = r; why = ""
                pick = r.list.indexOfFirst { it.id == r.current }.coerceAtLeast(0)
                draw()
            }
        }, "room-rooms").start()
    }

    private fun openRecent() {
        stage = Stage.RECENT; why = "지난 대화를 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val (st, body) = http("GET", "$base/agent/recent?${userQ()}", headers = auth())
            val r = Talk.recent(body)
            ui.post {
                if (mine != turn) return@post
                if (st == 401) { forget(); return@post }
                if (r == null) { fail(Talk.failSay(st)); return@post }
                recent = r; why = ""; recentAt = (r.lines.size - 1).coerceAtLeast(0); draw()
            }
        }, "room-recent").start()
    }

    // ---- 손짓 ----

    override fun tap() {
        when (stage) {
            Stage.INTRO -> nextIntro()
            Stage.PAIR -> {}
            Stage.HEAR -> ears.stop()
            Stage.THINK, Stage.SHOT -> { turn++; stage = Stage.HOME; why = "그만두었습니다"; draw() }
            Stage.ROOMS -> rooms?.list?.getOrNull(pick)?.let { ask(Talk.switchTo(it.title)) }
            Stage.FAIL -> pending?.let { (id, t, img) -> ask(t, img, id) } ?: run { stage = Stage.HOME; why = ""; listen() }
            Stage.ANSWER -> { val p = pending; if (p != null && why.isNotEmpty()) ask(p.second, p.third, p.first) else listen() }
            else -> listen()
        }
    }

    private fun nextIntro() {
        intro++
        if (intro < Talk.INTRO.size) { draw(); return }
        keep.edit().putBoolean("intro", true).apply()
        if (key.isEmpty()) pair() else { stage = Stage.HOME; draw(); refresh() }
    }

    /** 렌즈는 초록 한 색이라 QR 도 초록과 검정으로 그립니다. */
    private fun qrBitmap(text: String): Bitmap {
        val m = try { Qr.make(text) } catch (e: Exception) { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        val n = m.size; val quiet = 2; val side = n + quiet * 2; val scale = 5
        val px = IntArray(side * scale * side * scale)
        val on = Color.rgb(0x6e, 0xf7, 0xa0)
        for (y in 0 until side * scale) { val my = y / scale - quiet
            for (x in 0 until side * scale) { val mx = x / scale - quiet
                px[y * side * scale + x] = if (my in 0 until n && mx in 0 until n && m[my][mx]) on else Color.BLACK } }
        return Bitmap.createBitmap(px, side * scale, side * scale, Bitmap.Config.ARGB_8888)
    }

    private fun pages(): List<List<String>> = Lens.pages(Lens.wrap(answer), Lens.LINES - 2).ifEmpty { listOf(emptyList()) }

    override fun next() {
        when (stage) {
            Stage.INTRO -> nextIntro()
            Stage.ANSWER -> { page = (page + 1).coerceAtMost(pages().size - 1); draw() }
            Stage.ROOMS -> rooms?.let { if (it.list.isNotEmpty()) { pick = (pick + 1) % it.list.size; draw() } }
            Stage.RECENT -> recent?.let { recentAt = (recentAt + 1).coerceAtMost((it.lines.size - 1).coerceAtLeast(0)); draw() }
            else -> {}
        }
    }

    override fun prev() {
        when (stage) {
            Stage.INTRO -> { intro = (intro - 1).coerceAtLeast(0); draw() }
            Stage.ANSWER -> { page = (page - 1).coerceAtLeast(0); draw() }
            Stage.ROOMS -> rooms?.let { if (it.list.isNotEmpty()) { pick = (pick - 1 + it.list.size) % it.list.size; draw() } }
            Stage.RECENT -> { recentAt = (recentAt - 1).coerceAtLeast(0); draw() }
            else -> {}
        }
    }

    override fun back(): Boolean = when (stage) {
        Stage.ROOMS, Stage.RECENT, Stage.FAIL, Stage.ANSWER -> { turn++; voice.hush(); stage = Stage.HOME; why = ""; draw(); true }
        Stage.HEAR -> { ears.stop(); stage = Stage.HOME; draw(); true }
        else -> false
    }

    override fun hold() {
        if (stage == Stage.PAIR) {
            tools("대화방", null, listOf("숫자 새로 받기" to { pair() }))
            return
        }
        tools("대화방", null, listOf(
            "방 목록" to { openRooms() },
            "이 방의 지난 대화" to { openRecent() },
            "새 방 열기" to { ask("새 방") },
            "소리로 읽기: ${if (aloud) "켜짐" else "꺼짐"}" to { aloud = !aloud; keep.edit().putBoolean("aloud", aloud).apply(); if (!aloud) voice.hush(); draw() },
            "쓰는 법 다시 보기" to { intro = 0; stage = Stage.INTRO; draw() },
            "다시 짝짓기" to { forget() },
        ))
    }

    // ---- 렌즈 ----

    private fun head(extra: String = ""): String {
        val dot = when (online) { true -> "●"; false -> "○"; null -> "·" }
        return "$dot ${room.ifEmpty { "대화방" }}$extra"
    }

    override fun draw() {
        qr.visibility = if (stage == Stage.PAIR && code.isNotEmpty() && !busy) View.VISIBLE else View.GONE
        when (stage) {
            Stage.INTRO -> { val (t, b, f) = Talk.INTRO[intro.coerceIn(0, Talk.INTRO.size - 1)]
                paint("◆ 대화방 · 쓰는 법 ${intro + 1}/${Talk.INTRO.size}", t, b, f) }
            Stage.PAIR -> paint("◆ 대화방 · 휴대폰과 잇기", "휴대폰 카메라로 QR을 찍으세요",
                Lens.wrap(Talk.PAIR_HOW, 19).joinToString("\n"), why, big = if (code.isEmpty()) "··· ···" else Talk.spaced(code))
            Stage.HOME -> {
                val body = when {
                    lastLine.isNotEmpty() -> Lens.wrap("지난번: $lastLine").take(3).joinToString("\n")
                    else -> "예: \"제주 3월 날씨 어때?\"\n\"새 방 제주 여행\" · \"이게 뭐야?\""
                }
                paint(head(if (online == false) " · 연결 안 됨" else ""), why.ifEmpty { "톡 두드리고 말하세요" }, body, "톡: 말하기 · 길게 누르기: 방 목록", hot = online == false)
            }
            Stage.HEAR -> paint(head(" · 듣는 중"), heard.ifEmpty { "말씀하세요" }, "", "말이 끝나면 저절로 보냅니다 · 톡: 그만", hot = true)
            Stage.THINK -> paint(head(), Lens.clip(heard), why.ifEmpty { "생각하는 중…" }, "톡: 그만두기")
            Stage.SHOT -> paint(head(), Lens.clip(heard), "눈앞을 한 장 찍는 중…", "사진은 남기지 않습니다")
            Stage.ANSWER -> {
                val ps = pages()
                val at = page.coerceIn(0, ps.size - 1)
                val foot = when {
                    why.isNotEmpty() -> why
                    ps.size > 1 && at < ps.size - 1 -> "앞으로 쓸기: 다음 쪽 · 톡: 또 묻기"
                    ps.size > 1 -> "뒤로 쓸기: 앞 쪽 · 톡: 또 묻기"
                    else -> "톡: 또 묻기 · 길게 누르기: 방 목록"
                }
                paint(head(if (ps.size > 1) " · ${at + 1}/${ps.size}" else ""), Lens.clip(heard), ps[at].joinToString("\n"), foot, hot = why.isNotEmpty())
            }
            Stage.ROOMS -> {
                val r = rooms
                if (r == null) { paint("◆ 방 목록", why, "", "뒤로: 닫기"); return }
                if (r.list.isEmpty()) { paint("◆ 방 목록", "아직 방이 없습니다", "말을 걸면 첫 방이 생깁니다", "뒤로: 닫기"); return }
                val from = (pick - 2).coerceIn(0, (r.list.size - 5).coerceAtLeast(0))
                val rows = r.list.drop(from).take(5).mapIndexed { i, x ->
                    val n = from + i
                    Lens.row((if (n == pick) "▸ " else "  ") + (if (x.pinned) "● " else "") + x.title + if (x.id == r.current) " ✓" else "", "${x.n}")
                }
                paint("◆ 방 목록 · ${pick + 1}/${r.list.size}", "", rows.joinToString("\n"), "쓸기: 고르기 · 톡: 이 방으로", hot = true)
            }
            Stage.RECENT -> {
                val r = recent
                if (r == null) { paint("◆ 지난 대화", why, "", "뒤로: 닫기"); return }
                if (r.lines.isEmpty()) { paint("◆ ${r.title.ifEmpty { "지난 대화" }}", "아직 나눈 말이 없습니다", "", "뒤로: 닫기"); return }
                val l = r.lines[recentAt.coerceIn(0, r.lines.size - 1)]
                paint("◆ ${r.title} · ${recentAt + 1}/${r.lines.size}", if (l.me) "나" else "답",
                    Lens.wrap(l.text).take(Lens.LINES - 2).joinToString("\n"), "쓸기: 앞뒤로 · 뒤로: 닫기")
            }
            Stage.FAIL -> paint("▲ " + room.ifEmpty { "대화방" }, why, if (pending != null) Lens.clip("물음: ${pending!!.second}") else "", "톡: ${if (pending != null) "다시 보내기" else "다시"}", hot = true)
        }
    }
}
