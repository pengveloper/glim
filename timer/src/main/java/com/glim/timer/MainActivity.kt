package com.glim.timer

import android.Manifest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import com.glim.kit.Ears
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Voice

/**
 * 말로 타이머 — "라면 3분", "한 시간 반 뒤에 빨래".
 *
 * 손이 젖어 있어도, 타이머가 여러 개여도 됩니다. 이름과 시간을 한 번에 말하면
 * 렌즈에 남은 시간이 죽 떠 있고, 끝나면 이름을 불러 줍니다.
 *
 *   탭      말하기 ("계란 7분", "라면 취소", "다 지워")
 *   쓸기    타이머 고르기
 *   길게    고른 것 멈춤·더하기·지우기, 말 없이 바로 넣기
 */
class MainActivity : LensActivity() {

    private lateinit var ears: Ears
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private var st = Timers.State()
    private var pick = 0
    private var listening = false
    private var heard = ""
    private var note = ""

    private fun now() = SystemClock.elapsedRealtime()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 90) } catch (e: Exception) { null }
        every(250) {
            val (s, rang) = Timers.tick(st, now())
            st = s
            if (rang.isNotEmpty()) {
                try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1200) } catch (e: Exception) {}
                voice.say(rang.joinToString(", ") { it.label } + " 다 됐습니다")
            }
            redraw()
        }
        draw()
    }

    override fun onDestroy() { ears.stop(); voice.shut(); tone?.release(); super.onDestroy() }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { note = "마이크 권한이 없습니다. 두 번 톡 해서 바로 넣을 수 있습니다"; draw(); return@need }
            listening = true; heard = ""; note = ""
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; draw() }
                override fun heard(said: String) { listening = false; take(said); draw() }
                override fun failed(reason: String) { listening = false; note = "$reason · 두 번 톡 해서 바로 넣을 수 있습니다"; draw() }
            })
            draw()
        }
    }

    private fun take(said: String) {
        if (said.isBlank()) { note = "아무 말도 못 들었습니다"; return }
        val cmd = Says.command(said)
        if (cmd != null) {
            val before = st.all.size
            st = if (cmd.first == Says.Verb.CLEAR_ALL) Timers.State(next = st.next) else Timers.cancel(st, cmd.second)
            note = if (st.all.size < before) "지웠습니다" else "그런 타이머가 없습니다"
            return
        }
        val ask = Says.timer(said)
        if (ask == null) { note = "\"$said\" — 시간을 못 알아들었습니다. \"라면 3분\" 처럼 말해 주세요"; return }
        add(ask.label, ask.seconds)
    }

    private fun add(label: String, secs: Int) {
        st = Timers.add(st, label, secs, now())
        val t = st.all.last()
        note = ""
        voice.say("${t.label} ${Says.span(secs)}")
    }

    private fun sorted() = Timers.sorted(st, now())
    private fun picked(): Timers.One? = sorted().getOrNull(pick.coerceIn(0, (st.all.size - 1).coerceAtLeast(0)))

    override fun tap() { if (listening) { ears.stop(); listening = false; draw() } else listen() }
    override fun next() { if (st.all.isNotEmpty()) { pick = (pick + 1) % st.all.size; draw() } }
    override fun prev() { if (st.all.isNotEmpty()) { pick = (pick - 1 + st.all.size) % st.all.size; draw() } }

    override fun hold() {
        val p = picked()
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (p != null) {
            items.add((if (p.paused) "'${p.label}' 이어 가기" else "'${p.label}' 멈춤") to { st = Timers.toggle(st, p.id, now()); draw() })
            items.add("'${p.label}' 1분 더" to { st = Timers.more(st, p.id, 60, now()); draw() })
            items.add("'${p.label}' 지우기" to { st = Timers.drop(st, p.id); pick = 0; draw() })
        }
        for (m in listOf(3, 5, 10, 30)) items.add("${m}분 바로 넣기" to { add("", m * 60); draw() })
        if (st.all.isNotEmpty()) items.add("모두 지우기" to { st = Timers.State(next = st.next); draw() })
        tools("말로 타이머", extra = items)
    }

    override fun draw() {
        val t = now()
        if (listening) {
            paint("◆ 말로 타이머 · 듣는 중", "말하세요", heard.ifEmpty { "\"라면 3분\"\n\"한 시간 반 뒤에 빨래\"\n\"라면 취소\" · \"다 지워\"" }, "탭: 그만")
            return
        }
        val list = sorted()
        if (pick >= list.size) pick = 0
        val soon = Timers.soonest(st, t)
        paint(
            "◆ 말로 타이머" + (if (list.isNotEmpty()) " · ${list.size}개" else ""),
            note,
            if (list.isEmpty()) "탭하고 말하세요.\n\"라면 3분\" · \"계란 7분 반\"\n\"한 시간 뒤에 빨래\""
            else list.take(Lens.LINES).mapIndexed { i, one -> Timers.row(one, t, i == pick) }.joinToString("\n"),
            "탭: 말하기 · 쓸기: 고르기 · 길게: 고친다",
            big = if (soon == null) "" else Lens.clock((soon.remain(t) + 999) / 1000),
            hot = list.any { it.done(t) },
        )
    }
}
