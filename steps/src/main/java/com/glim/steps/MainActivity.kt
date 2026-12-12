package com.glim.steps

import android.Manifest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Nod
import com.glim.kit.Serve
import com.glim.kit.Voice

/**
 * 단계 안내 — 무엇을 할지 말하면, 한 번에 한 단계씩.
 *
 *   탭              (처음) 무엇을 할지 말하기 · (안내 중) 다음 단계
 *   끄덕임 / 앞으로  다음 단계
 *   가로젓기 / 뒤로  앞 단계
 *   길게            찍어서 이 단계가 됐는지 보기, 다시 듣기, 새로 시작, 글로 넣기
 *
 * 단계마다 소리로 읽어 주고, "5분" 같은 시간이 들어 있으면 저절로 잽니다.
 */
class MainActivity : LensActivity() {

    private companion object { const val PORT = 8729 }

    private lateinit var head: Head
    private lateinit var ears: Ears
    private lateinit var voice: Voice
    private lateinit var mind: Mind
    private lateinit var eye: Eye
    private var tone: ToneGenerator? = null
    private var st = Guide.State()
    private var nod = Nod.Watch()
    private var working = ""
    private var heard = ""
    private var why = ""
    private var check = ""
    private var rung = false
    private var serve: Serve? = null

    private fun now() = SystemClock.elapsedRealtime()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); ears = Ears(this); voice = Voice(this); mind = Mind(this); eye = Eye(this)
        tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 90) } catch (e: Exception) { null }
        every(500) {
            val left = Guide.left(st, now())
            if (left == 0 && !rung) {
                rung = true
                try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900) } catch (e: Exception) {}
                voice.say("시간이 됐습니다")
            }
            if (left >= 0 && !busy) draw()
        }
        draw()
    }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            if (st.steps.isEmpty() || working.isNotEmpty() || busy) return@start
            when (nod.feed(t, look.yaw, look.pitch)) {
                Nod.Sign.YES -> move(1)
                Nod.Sign.NO -> move(-1)
                null -> {}
            }
        }
    }

    override fun onPause() { head.stop(); ears.stop(); eye.stop(); mind.cancel(); working = ""; super.onPause() }
    override fun onDestroy() { voice.shut(); tone?.release(); serve?.stop(); super.onDestroy() }

    private fun move(by: Int) {
        val before = st.at
        st = Guide.go(st, by, now())
        if (st.at != before) { rung = false; check = ""; nod = Nod.Watch(); voice.say(Guide.speak(st)) }
        draw()
    }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { why = "마이크 권한이 없습니다. 두 번 톡 해서 휴대폰에서 글로 넣을 수 있습니다"; draw(); return@need }
            working = "무엇을 할까요?"; heard = ""; why = ""; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; draw() }
                override fun heard(said: String) { if (said.isBlank()) { working = ""; why = "아무 말도 못 들었습니다"; draw() } else plan(said) }
                override fun failed(reason: String) { working = ""; why = "$reason · 두 번 톡 해서 휴대폰에서 글로 넣을 수 있습니다"; draw() }
            })
        }
    }

    private fun plan(task: String) {
        working = "차례를 짜는 중…"; heard = task; why = ""; draw()
        mind.ask(Guide.system(), Guide.ask(task), tokens = 500, max = 1500, to = object : Mind.To {
            override fun done(whole: String) {
                working = ""
                val steps = Guide.parse(whole)
                if (steps.isEmpty()) { why = "차례를 짜지 못했습니다. 다르게 말해 보세요" }
                else { st = Guide.start(task, steps, now()); rung = false; check = ""; nod = Nod.Watch(); voice.say("${steps.size}단계입니다. " + Guide.speak(st)) }
                draw()
            }
            override fun failed(reason: String) { working = ""; why = reason; draw() }
        })
    }

    /** 지금 하고 있는 것을 찍어 이 단계가 됐는지 봅니다. */
    private fun look() {
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { check = "카메라 권한이 없습니다"; draw(); return@need }
            working = "보는 중…"; draw()
            eye.start(ready = {
                eye.shot(ok = { jpeg ->
                    eye.stop()
                    mind.ask(Guide.checkSystem(), Guide.checkAsk(st), jpeg, tokens = 120, max = 200, to = object : Mind.To {
                        override fun done(whole: String) { working = ""; check = whole; voice.say(whole); draw() }
                        override fun failed(reason: String) { working = ""; check = reason; draw() }
                    })
                }, fail = { eye.stop(); working = ""; check = it; draw() })
            }, fail = { working = ""; check = it; draw() })
        }
    }

    private fun typed() {
        val on = serve
        if (on != null) { on.stop(); serve = null; draw(); return }
        val key = Serve.key()
        val s = Serve(PORT, key) { req ->
            val task = req.form["task"].orEmpty().trim()
            if (req.method == "POST" && task.isNotEmpty()) { ui.post { plan(task) }; Serve.Reply(200, Serve.page("단계 안내", "<p>안경으로 보냈습니다.</p><p><a href='/?k=$key'>다른 일 넣기</a></p>")) }
            else Serve.Reply(200, Serve.page("단계 안내", "<form method=post action='/?k=$key'><input name=task placeholder='무엇을 할까요? 예: 수육 삶기'><button>안경으로 보내기</button></form>"))
        }
        if (!s.start()) { why = "자리($PORT)를 열지 못했습니다"; draw(); return }
        serve = s; draw()
    }

    override fun tap() { if (working.isNotEmpty()) return; if (st.steps.isEmpty()) listen() else move(1) }
    override fun next() = move(1)
    override fun prev() = move(-1)

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (st.steps.isNotEmpty()) {
            items.add("찍어서 이 단계가 됐는지 보기" to { look() })
            items.add("다시 듣기" to { voice.say(Guide.speak(st)) })
            items.add("새로 시작" to { st = Guide.State(); check = ""; listen() })
        }
        items.add((if (serve == null) "휴대폰에서 글로 넣기" else "휴대폰에서 글로 넣기 끄기") to { typed() })
        tools("단계 안내", head, items)
    }

    override fun draw() {
        val url = serve?.url()
        if (working.isNotEmpty()) { paint("◆ 단계 안내", working, heard, "잠시만요"); return }
        if (why.isNotEmpty()) { paint("▲ 단계 안내", why, "", "탭: 다시 말하기", hot = true); return }
        val s = st.now
        if (s == null) {
            paint("◆ 단계 안내", "탭하고 무엇을 할지 말하세요", "\"라면 끓이기\"\n\"자전거 펑크 때우기\"\n\"셔츠 다리기\"", url ?: "길게: 휴대폰으로 넣기")
            return
        }
        val left = Guide.left(st, now())
        paint("◆ ${Lens.clip(st.task, 16)} · ${st.at + 1}/${st.steps.size}",
            if (left == 0) "시간이 됐습니다" else "",
            (Lens.wrap(s.text) + (if (check.isNotEmpty()) listOf("") + Lens.wrap("확인: $check") else emptyList())).take(Lens.LINES),
            url ?: if (st.last) "마지막 단계 · 가로젓기: 앞 단계 · 길게: 더" else "끄덕: 다음 · 가로젓기: 앞 · 길게: 찍어서 확인",
            big = if (left > 0) Lens.clock(left.toLong()) else "",
            hot = left == 0)
    }
}
