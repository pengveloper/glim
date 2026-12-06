package com.glim.room

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.util.Base64
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Voice
import java.net.HttpURLConnection
import java.net.URL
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
 *   탭        말하기 / 그만 듣기 / 답을 기다리는 중이면 그만두기
 *   쓸기      긴 답 넘기기
 *   길게      소리로 읽기 켜고 끄기 · 다시 짝짓기
 *
 * "새 방 제주 여행", "여행 방으로", "방 목록", "기억해 둬 …", "이게 뭐야" 같은 말은 서버가 알아듣습니다.
 */
class MainActivity : LensActivity() {

    private enum class Stage { PAIR, IDLE, HEAR, THINK, SHOT, ANSWER, FAIL }

    private lateinit var ears: Ears
    private lateinit var eye: Eye
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("room", Context.MODE_PRIVATE) }

    private var stage = Stage.IDLE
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
    @Volatile private var turn = 0

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); eye = Eye(this); voice = Voice(this)
        base = Talk.base(keep.getString("base", null)) ?: Talk.DEFAULT_BASE
        key = keep.getString("key", "").orEmpty()
        device = keep.getString("device", null) ?: UUID.randomUUID().toString().also { keep.edit().putString("device", it).apply() }
        room = keep.getString("room", "").orEmpty()
        aloud = keep.getBoolean("aloud", true)
        if (key.isEmpty()) pair() else { stage = Stage.IDLE; draw() }
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok -> if (ok) eye.start(ready = { camOk = true }, fail = { camOk = false }) }
    }

    override fun onPause() {
        ears.stop(); eye.stop(); camOk = false; voice.hush()
        if (stage == Stage.HEAR) stage = Stage.IDLE
        super.onPause()
    }

    override fun onDestroy() { turn++; voice.shut(); super.onDestroy() }

    // ---- 짝짓기 ----

    private fun pair() {
        stage = Stage.PAIR; code = ""; why = "숫자를 받는 중…"; draw()
        val mine = ++turn
        Thread({
            val p = Talk.pairStart(http("POST", "$base/pair/start", null, null))
            ui.post {
                if (mine != turn) return@post
                if (p == null) { why = "서버에 닿지 못했습니다. 잠시 뒤 다시 해 봅니다"; draw(); later(6000) { if (mine == turn) pair() }; return@post }
                code = p.code; why = "휴대폰에서 넣어 주기를 기다리는 중…"; draw()
                poll(p, System.currentTimeMillis() + p.minutes * 60_000L, mine)
            }
        }, "room-pair").start()
    }

    private fun poll(p: Talk.Pair, until: Long, mine: Int) {
        Thread({
            val got = Talk.pairPoll(http("GET", "$base/pair/poll?id=${p.id}", null, mapOf("x-pair" to p.poll)))
            ui.post {
                if (mine != turn) return@post
                when {
                    got == null || System.currentTimeMillis() > until -> pair()
                    got.isEmpty() -> later(2500) { if (mine == turn) poll(p, until, mine) }
                    else -> { key = got; keep.edit().putString("key", got).apply(); stage = Stage.IDLE; why = "짝이 맞았습니다. 탭해서 말해 보세요"; draw() }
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
            stage = Stage.HEAR; heard = ""; answer = ""; page = 0; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; if (!busy) draw() }
                override fun heard(said: String) {
                    if (stage != Stage.HEAR) return
                    if (said.isBlank()) { stage = Stage.IDLE; why = "들린 말이 없습니다. 탭해서 다시"; draw() } else ask(said.trim(), null)
                }
                override fun failed(reason: String) { if (stage == Stage.HEAR) { stage = Stage.IDLE; why = "잘 듣지 못했습니다. 탭해서 다시"; draw() } }
            })
        }
    }

    private fun ask(text: String, image: String?) {
        heard = text; answer = ""; page = 0
        stage = if (image != null) Stage.THINK else Stage.THINK; why = ""; draw()
        val mine = ++turn
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val body = Talk.ask(System.currentTimeMillis().toString(), device, text, image, now)
        Thread({
            val reply = Talk.Reply()
            var status = 0
            try {
                val c = URL("$base/agent/sse").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 10_000; c.readTimeout = 60_000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("x-glim-client", "aiui")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                status = c.responseCode
                if (status == 200) c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (l in lines) {
                        if (mine != turn) break
                        if (reply.feed(l)) { val t = reply.text.toString(); ui.post { if (mine == turn) { answer = t; if (stage == Stage.THINK) stage = Stage.ANSWER; if (!busy) draw() } } }
                        if (reply.done) break
                    }
                }
                c.disconnect()
            } catch (e: Exception) { if (status == 0) status = -1 }
            ui.post {
                if (mine != turn) return@post
                when {
                    status == 401 -> { key = ""; keep.edit().remove("key").apply(); pair() }
                    reply.photo && image == null -> shoot(text)
                    reply.text.isEmpty() -> fail(if (status == -1 || status == 0) "서버에 닿지 못했습니다. 연결을 확인해 주세요" else "답을 받지 못했습니다 ($status)")
                    else -> {
                        answer = reply.text.toString(); stage = Stage.ANSWER
                        if (reply.room.isNotEmpty()) { room = reply.room; keep.edit().putString("room", room).apply() }
                        if (aloud) voice.say(answer)
                        draw()
                    }
                }
            }
        }, "room-ask").start()
    }

    /** 서버가 사진을 부탁하면 한 장 찍어 같은 물음과 함께 다시 보냅니다. 사진은 남기지 않습니다. */
    private fun shoot(text: String) {
        if (!camOk) { fail("카메라가 준비되지 않았습니다"); return }
        stage = Stage.SHOT; draw()
        eye.shot(ok = { jpeg -> ask(text, "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP)) }, fail = { fail(it) })
    }

    private fun fail(reason: String) { stage = Stage.FAIL; why = reason; draw() }

    private fun http(method: String, url: String, body: String?, headers: Map<String, String>?): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = 15_000
        headers?.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (method == "POST") { c.doOutput = true; c.outputStream.use { it.write((body ?: "").toByteArray()) } }
        val s = if (c.responseCode in 200..299) c.inputStream.bufferedReader().readText() else null
        c.disconnect(); s
    } catch (e: Exception) { null }

    // ---- 손짓 ----

    override fun tap() {
        when (stage) {
            Stage.PAIR -> {}
            Stage.HEAR -> ears.stop()
            Stage.THINK, Stage.SHOT -> { turn++; stage = Stage.IDLE; why = "그만두었습니다"; draw() }
            else -> { why = ""; listen() }
        }
    }

    private fun pages(): List<List<String>> = Lens.pages(Lens.wrap(answer), Lens.LINES - 2)
    override fun next() { if (stage == Stage.ANSWER) { page = (page + 1).coerceAtMost(pages().size - 1); draw() } }
    override fun prev() { if (stage == Stage.ANSWER) { page = (page - 1).coerceAtLeast(0); draw() } }

    override fun hold() {
        tools("대화방", null, listOf(
            "소리로 읽기: ${if (aloud) "켜짐" else "꺼짐"}" to { aloud = !aloud; keep.edit().putBoolean("aloud", aloud).apply(); if (!aloud) voice.hush(); draw() },
            "다시 짝짓기" to { key = ""; keep.edit().remove("key").apply(); pair() },
        ))
    }

    // ---- 렌즈 ----

    override fun draw() {
        val head = "◆ " + (room.ifEmpty { "대화방" })
        when (stage) {
            Stage.PAIR -> paint("◆ 대화방 · 처음 한 번", "휴대폰 대화방 › 연결 › 안경 짝짓기", why, "숫자는 10분 동안 쓸 수 있습니다", big = if (code.isEmpty()) "··· ···" else Talk.spaced(code))
            Stage.IDLE -> paint(head, why.ifEmpty { "탭하고 말하세요" }, "\"새 방 제주 여행\" · \"여행 방으로\"\n\"방 목록\" · \"기억해 둬 …\"", "탭: 말하기 · 길게: 더")
            Stage.HEAR -> paint("$head · 듣는 중", heard.ifEmpty { "말씀하세요" }, "", "말이 끝나면 보냅니다 · 탭: 그만 듣기", hot = true)
            Stage.THINK -> paint(head, Lens.clip(heard), "생각하는 중…", "탭: 그만두기")
            Stage.SHOT -> paint(head, Lens.clip(heard), "한 장 찍는 중…", "")
            Stage.ANSWER -> {
                val ps = pages()
                val at = page.coerceIn(0, (ps.size - 1).coerceAtLeast(0))
                paint(head + if (ps.size > 1) " · ${at + 1}/${ps.size}" else "", Lens.clip(heard), ps.getOrNull(at).orEmpty().joinToString("\n"),
                    if (ps.size > 1) "쓸기: 넘기기 · 탭: 또 묻기" else "탭: 또 묻기 · 길게: 더")
            }
            Stage.FAIL -> paint("▲ 대화방", why, "", "탭: 다시", hot = true)
        }
    }
}
