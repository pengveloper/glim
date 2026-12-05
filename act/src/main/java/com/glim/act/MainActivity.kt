package com.glim.act

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Deed
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Nod
import com.glim.kit.Phone
import com.glim.kit.Voice
import java.time.LocalDateTime

/**
 * 보고 시키기 — 보고, 말하고, 끄덕이면 휴대폰이 합니다.
 *
 * 공연 포스터를 보고 "일정에 넣어줘". 명함을 보고 "연락처에". 카페의 와이파이 안내문을 보고
 * "붙여줘". 렌즈에 무엇을 할지 카드가 뜨고, 끄덕이면 휴대폰이 실제로 그 일을 합니다.
 * 휴대폰은 주머니에서 나오지 않습니다.
 *
 *   탭              지금 보는 것을 찍고 듣기 (말이 없으면 알아서 정합니다)
 *   끄덕임 / 앞으로  카드대로 한다
 *   가로젓기 / 뒤로  그만둔다
 *   탭 (카드에서)    말로 고치기 — "일곱 시가 아니라 여덟 시"
 *   길게            말없이 고르기, 도구
 *
 * 사진은 내 모델에만 가고 남기지 않습니다. 끄덕이기 전에는 휴대폰에 아무것도 가지 않습니다.
 * 휴대폰과는 HUD 커넥터로 이어집니다(같은 Wi-Fi).
 */
class MainActivity : LensActivity() {

    private enum class Stage { IDLE, SHOT, HEAR, THINK, CARD, SEND, DONE, FAIL }

    private lateinit var eye: Eye
    private lateinit var ears: Ears
    private lateinit var mind: Mind
    private lateinit var phone: Phone
    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("act", Context.MODE_PRIVATE) }

    private var stage = Stage.IDLE
    private var jpeg: ByteArray? = null
    private var said = ""
    private var deed: Deed.One? = null
    private var fixing = false
    private var why = ""
    private var msg = ""
    private var past: List<Wish.Past> = emptyList()
    private var linked: Boolean? = null
    private var camOk = false
    private var nod = Nod.Watch()
    private var back: Runnable? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); ears = Ears(this); mind = Mind(this); phone = Phone(this); head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
        past = Wish.read(keep.getString("past", null))
        linked = phone.linked()
        every(5000) { val l = phone.linked(); if (l != linked) { linked = l; if (stage == Stage.IDLE) redraw() } }
        draw()
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) fail("카메라 권한이 없으면 볼 수 없습니다")
            else eye.start(ready = { camOk = true }, fail = { fail(it) })
        }
        head.start { look, t ->
            if (stage != Stage.CARD || busy) return@start
            when (nod.feed(t, look.yaw, look.pitch)) {
                Nod.Sign.YES -> go()
                Nod.Sign.NO -> drop()
                null -> {}
            }
        }
    }

    override fun onPause() {
        eye.stop(); camOk = false; head.stop(); ears.stop(); mind.cancel()
        // 보내는 중이던 것은 휴대폰에 이미 갔을 수 있습니다. 나머지는 처음으로.
        if (stage != Stage.SEND && stage != Stage.DONE) { stage = Stage.IDLE; jpeg = null }
        super.onPause()
    }

    override fun onDestroy() { phone.cancel(); voice.shut(); tone?.release(); super.onDestroy() }

    private fun beep(t: Int) { try { tone?.startTone(t, 140) } catch (e: Exception) {} }

    private fun fail(reason: String) { stage = Stage.FAIL; why = reason; jpeg = null; redraw() }

    // ---- 흐름 ----

    /** 지금 보는 것을 찍고, 무엇을 할지 듣습니다. @param forced 말 대신 고른 것. */
    private fun begin(forced: String? = null) {
        if (!camOk) { fail("카메라가 아직 준비되지 않았습니다. 잠시 뒤 다시"); return }
        stop(back); stage = Stage.SHOT; said = ""; deed = null; fixing = false; draw()
        eye.shot(ok = { shot ->
            jpeg = shot
            beep(ToneGenerator.TONE_PROP_BEEP)
            if (forced != null) { said = forced; think() } else listen()
        }, fail = { fail(it) })
    }

    private fun listen() {
        stage = Stage.HEAR; draw()
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            // 마이크나 받아 적기가 없어도 됩니다. 사진만 보고 알아서 정합니다.
            if (!ok || !ears.available) { think(); return@need }
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(s: String) { said = s; redraw() }
                override fun heard(s: String) { if (stage == Stage.HEAR) { said = s; think() } }
                override fun failed(reason: String) { if (stage == Stage.HEAR) think() }
            })
        }
    }

    private fun think() {
        ears.stop()
        val d = deed
        val shot = jpeg
        if (!fixing && shot == null) { fail("사진이 없습니다. 다시 탭해 주세요"); return }
        stage = Stage.THINK; draw()
        val system = Deed.system(Deed.today(LocalDateTime.now()))
        val user = if (fixing && d != null) Deed.fix(d, said) else Deed.ask(said)
        mind.ask(system, user, if (fixing) null else shot, tokens = 420, max = 4600, raw = true, to = object : Mind.To {
            override fun done(whole: String) {
                when (val p = Deed.parse(whole)) {
                    is Deed.Parsed.Ok -> show(p.deed)
                    is Deed.Parsed.No -> if (fixing && d != null) { msg = p.why; show(d) } else fail(p.why)
                }
            }
            override fun failed(reason: String) { fail(reason) }
        })
    }

    private fun show(d: Deed.One) {
        deed = d; fixing = false; jpeg = null; stage = Stage.CARD; nod = Nod.Watch()
        voice.say(Wish.speak(Deed.card(d, LocalDateTime.now())))
        draw()
    }

    /** 카드대로 합니다. 여기서 처음으로 휴대폰에 갑니다. */
    private fun go() {
        val d = deed ?: return
        if (stage != Stage.CARD) return
        voice.hush(); beep(ToneGenerator.TONE_PROP_ACK)
        stage = Stage.SEND; draw()
        phone.send(d) { ok, text ->
            past = Wish.add(past, Wish.Past(System.currentTimeMillis(), Deed.write(d), ok, text))
            keep.edit().putString("past", Wish.write(past)).apply()
            msg = text
            if (ok) { stage = Stage.DONE; voice.say(text); back = later(6000) { if (stage == Stage.DONE) { stage = Stage.IDLE; msg = ""; redraw() } } }
            else { stage = Stage.FAIL; why = text; beep(ToneGenerator.TONE_PROP_NACK) }
            redraw()
        }
    }

    private fun drop() {
        if (stage != Stage.CARD) return
        voice.hush(); beep(ToneGenerator.TONE_PROP_NACK)
        stage = Stage.IDLE; deed = null; msg = ""; draw()
    }

    // ---- 손짓 ----

    override fun tap() {
        when (stage) {
            Stage.IDLE, Stage.DONE -> begin()
            Stage.HEAR -> think()
            Stage.CARD -> { fixing = true; said = ""; msg = ""; voice.hush(); listenFix() }
            Stage.FAIL -> if (deed != null) { stage = Stage.CARD; go() } else begin()
            else -> {}
        }
    }

    private fun listenFix() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || !ears.available) { fixing = false; msg = "받아 적기가 없어 말로 고칠 수 없습니다"; draw(); return@need }
            stage = Stage.HEAR; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(s: String) { said = s; redraw() }
                override fun heard(s: String) { if (stage != Stage.HEAR) return; said = s; if (s.isBlank()) deed?.let { show(it) } else think() }
                override fun failed(reason: String) { if (stage == Stage.HEAR) deed?.let { show(it) } }
            })
        }
    }

    override fun next() { if (stage == Stage.CARD) go() }
    override fun prev() { if (stage == Stage.CARD) drop() }

    override fun back(): Boolean = when (stage) {
        Stage.IDLE -> false
        Stage.SEND -> true
        else -> { ears.stop(); mind.cancel(); voice.hush(); stage = Stage.IDLE; deed = null; jpeg = null; msg = ""; draw(); true }
    }

    override fun hold() {
        if (stage != Stage.IDLE && stage != Stage.FAIL && stage != Stage.DONE) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (q in Wish.QUICK) items.add("보고: $q" to { begin(q) })
        if (past.isNotEmpty()) items.add("지난 일 지우기" to { past = emptyList(); keep.edit().remove("past").apply(); draw() })
        tools("보고 시키기", head, items)
    }

    // ---- 렌즈 ----

    override fun draw() {
        val now = System.currentTimeMillis()
        val link = when (linked) { true -> "휴대폰 ✓"; false -> "휴대폰 기다리는 중"; null -> "HUD 커넥터 없음" }
        when (stage) {
            Stage.IDLE -> {
                val rows = past.mapNotNull { p -> Wish.row(p)?.let { Lens.row(it, Wish.ago(now - p.at)) } }.take(4)
                paint("◆ 보고 시키기 · $link", "보고 탭, 그리고 말하세요",
                    if (rows.isEmpty()) listOf("포스터 → \"일정에 넣어줘\"", "명함 → \"연락처에\"", "와이파이 안내문 → \"붙여줘\"", "간판 → \"가는 길\"") else rows,
                    if (linked == null) Phone.NO_HUD else "길게: 말없이 고르기", hot = linked == null)
            }
            Stage.SHOT -> paint("◆ 보고 시키기", "찍는 중…", "", "움직이지 마세요")
            Stage.HEAR -> paint("◆ 보고 시키기 · 듣는 중", if (fixing) "어떻게 고칠까요?" else "무엇을 할까요?",
                said.ifEmpty { if (fixing) "\"일곱 시가 아니라 여덟 시\"\n\"장소는 빼줘\"" else "\"일정에 넣어줘\" · \"연락처에\"\n\"붙여줘\" · \"가는 길\" · \"복사\"" },
                if (fixing) "말이 없으면 그대로 둡니다" else "말이 없으면 알아서 정합니다 · 탭: 바로")
            Stage.THINK -> paint("◆ 보고 시키기", if (fixing) "고치는 중…" else "무엇을 할지 정하는 중…", if (said.isBlank()) "" else "\"$said\"", "뒤로 가기: 그만")
            Stage.CARD -> {
                val c = Deed.card(deed ?: return, LocalDateTime.now())
                val warn = listOf(c.warn, msg).filter { it.isNotEmpty() }
                paint("▲ 시킬 일 · ${c.head}" + (if (warn.isNotEmpty()) " · " + warn.first() else ""), c.title,
                    c.lines.map { Lens.clip(it) }, "끄덕: 한다 · 가로젓기: 그만 · 탭: 말로 고치기", hot = true, big = c.big)
            }
            Stage.SEND -> paint("◆ 보고 시키기", "휴대폰에 보내는 중…", deed?.let { Deed.line(it) }.orEmpty(), link, big = "→")
            Stage.DONE -> paint("◆ 했습니다", msg, deed?.let { Deed.line(it) }.orEmpty(), "탭: 다음 것 보기", big = "✓")
            Stage.FAIL -> paint("▲ 보고 시키기", why, deed?.let { Deed.line(it) }.orEmpty(), if (deed != null) "탭: 다시 보내기 · 뒤로 가기: 그만" else "탭: 다시", hot = true)
        }
    }
}
