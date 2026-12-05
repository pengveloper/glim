package com.glim.rsvp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Serve

/**
 * 빠르게 읽기 — 글이 한 자리에서 한 토막씩.
 *
 *   탭      읽기 · 멈춤
 *   쓸기    한 문장 앞뒤로
 *   길게    빠르기, 찍어서 읽기, 휴대폰에서 글 넣기
 *
 * 읽을 글은 세 군데서 옵니다: 다른 앱의 '공유', 눈앞의 종이를 찍은 것, 휴대폰에서 붙여 넣은 것.
 */
class MainActivity : LensActivity() {

    private companion object { const val PORT = 8728 }

    private lateinit var eye: Eye
    private lateinit var mind: Mind
    private val keep by lazy { getSharedPreferences("rsvp", Context.MODE_PRIVATE) }
    private var st = Rsvp.State()
    private var working = ""
    private var why = ""
    private var serve: Serve? = null
    private val tick = Runnable { advance() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); mind = Mind(this)
        val cpm = keep.getInt("cpm", Rsvp.CPM_DEFAULT)
        st = Rsvp.load(shared(intent) ?: keep.getString("text", null) ?: Rsvp.SAMPLE, cpm).copy(at = if (shared(intent) == null) keep.getInt("at", 0) else 0)
        if (st.at >= st.all.size) st = st.copy(at = 0)
        draw()
    }

    private fun shared(i: Intent?): String? =
        if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } else null

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); shared(i)?.let { take(it) } }

    private fun take(text: String) {
        ui.removeCallbacks(tick)
        st = Rsvp.load(text, st.cpm)
        keep.edit().putString("text", text.take(200_000)).putInt("at", 0).apply()
        why = ""; working = ""; draw()
    }

    private fun advance() {
        if (!st.playing) return
        st = Rsvp.step(st)
        draw()
        st.now?.let { if (st.playing) ui.postDelayed(tick, Rsvp.hold(it, st.cpm)) }
    }

    private fun play(on: Boolean) {
        ui.removeCallbacks(tick)
        if (on && st.done) st = st.copy(at = 0)
        st = st.copy(playing = on && st.all.isNotEmpty())
        st.now?.let { if (st.playing) ui.postDelayed(tick, Rsvp.hold(it, st.cpm)) }
        draw()
    }

    override fun onPause() {
        play(false); eye.stop(); mind.cancel()
        keep.edit().putInt("at", st.at).putInt("cpm", st.cpm).apply()
        super.onPause()
    }
    override fun onDestroy() { serve?.stop(); super.onDestroy() }

    override fun tap() { if (working.isEmpty()) { why = ""; play(!st.playing) } }
    override fun next() { st = Rsvp.jump(st, 1); if (st.playing) play(true) else draw() }
    override fun prev() { st = Rsvp.jump(st, -1); if (st.playing) play(true) else draw() }

    /** 눈앞의 종이를 찍어 글로 옮긴 뒤 읽습니다. */
    private fun shoot() {
        play(false)
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없습니다"; draw(); return@need }
            working = "카메라를 켜는 중…"; draw()
            eye.start(ready = {
                working = "찍는 중…"; draw()
                eye.shot(ok = { jpeg ->
                    eye.stop(); working = "글로 옮기는 중…"; draw()
                    mind.ask("너는 사진 속의 글을 옮겨 적는다. 보이는 본문을 읽는 차례대로 그대로 옮긴다. 줄이 바뀌는 자리는 이어 붙이고, " +
                        "쪽 번호나 머리글은 뺀다. 설명을 붙이지 않는다. 글이 없거나 읽을 수 없으면 '읽을 수 없음' 이라고만 답한다.",
                        "이 글을 옮겨 적어 줘.", jpeg, tokens = 1400, max = 6000, to = object : Mind.To {
                            override fun done(whole: String) {
                                working = ""
                                if (whole.isBlank() || whole.replace(" ", "").startsWith("읽을수없")) { why = "읽을 수 없습니다. 글이 화면에 차게, 밝은 데서 다시"; draw() }
                                else take(whole)
                            }
                            override fun failed(reason: String) { working = ""; why = reason; draw() }
                        })
                }, fail = { eye.stop(); working = ""; why = it; draw() })
            }, fail = { working = ""; why = it; draw() })
        }
    }

    private fun paste() {
        val on = serve
        if (on != null) { on.stop(); serve = null; draw(); return }
        val key = Serve.key()
        val s = Serve(PORT, key) { req ->
            if (req.method == "POST") {
                val text = req.form["text"].orEmpty()
                if (text.isNotBlank()) ui.post { take(text) }
                Serve.Reply(200, Serve.page("빠르게 읽기", "<p>안경으로 보냈습니다. 안경에서 탭하면 읽기 시작합니다.</p><p><a href='/?k=$key'>다른 글 넣기</a></p>"))
            } else Serve.Reply(200, Serve.page("빠르게 읽기", "<form method=post action='/?k=$key'><textarea name=text rows=12 placeholder='읽을 글을 붙여 넣으세요'></textarea><button>안경으로 보내기</button></form>"))
        }
        if (!s.start()) { why = "자리($PORT)를 열지 못했습니다"; draw(); return }
        serve = s; play(false)
    }

    override fun hold() {
        play(false)
        tools("빠르게 읽기", extra = listOf(
            "더 빠르게 (지금 분당 ${st.cpm}자)" to { st = Rsvp.faster(st, 1); draw() },
            "더 느리게" to { st = Rsvp.faster(st, -1); draw() },
            "눈앞의 글 찍어서 읽기" to { shoot() },
            (if (serve == null) "휴대폰에서 글 넣기" else "휴대폰에서 글 넣기 끄기") to { paste() },
            "처음부터" to { st = st.copy(at = 0); draw() },
        ))
    }

    override fun draw() {
        if (working.isNotEmpty()) { paint("◆ 빠르게 읽기", working, "", "글이 화면에 차게 보세요"); return }
        if (why.isNotEmpty()) { paint("▲ 빠르게 읽기", why, "", "탭: 이어 읽기 · 길게: 다시 찍기", hot = true); return }
        val url = serve?.url()
        val c = st.now
        paint(
            "◆ ${Rsvp.percent(st)}% · 분당 ${st.cpm}자" + (if (!st.done) " · 남은 ${Lens.clock(Rsvp.left(st))}" else ""),
            if (st.playing) "" else if (st.done) "다 읽었습니다" else if (st.at == 0) "탭하면 읽기 시작" else "멈춤",
            "",
            url ?: if (st.playing) "탭: 멈춤 · 쓸기: 문장 앞뒤" else "탭: 읽기 · 쓸기: 문장 앞뒤 · 길게: 빠르기·글 넣기",
            big = if (c == null) "끝" else Rsvp.centered(c.text),
        )
    }
}
