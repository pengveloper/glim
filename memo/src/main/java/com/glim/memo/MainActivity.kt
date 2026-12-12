package com.glim.memo

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Ears
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Serve
import com.glim.kit.Voice

/**
 * 말로 메모 — 탭하고 말하면 끝.
 *
 *   탭      말하기 (말이 끝나면 저절로 들어갑니다)
 *   쓸기    메모 넘기기 · 긴 메모는 쪽 넘기기
 *   길게    읽어 주기, 지우기, 휴대폰으로 꺼내기
 *
 * 메모는 안경 안에만 있습니다. '휴대폰으로 꺼내기' 를 켠 동안에만 같은 Wi-Fi 에서
 * 주소로 열 수 있고, 거기서 글로 넣을 수도 있습니다.
 */
class MainActivity : LensActivity() {

    private companion object { const val PORT = 8726 }

    private lateinit var ears: Ears
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("memo", Context.MODE_PRIVATE) }
    private var all: List<Memo.Note> = emptyList()
    private var at = 0
    private var page = 0
    private var listening = false
    private var heard = ""
    private var note = ""
    private var serve: Serve? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); voice = Voice(this)
        all = Memo.read(keep.getString("all", null))
        draw()
    }

    private fun save() { keep.edit().putString("all", Memo.write(all)).apply() }

    override fun onDestroy() { ears.stop(); voice.shut(); serve?.stop(); super.onDestroy() }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { note = "마이크 권한이 없습니다. 두 번 톡 해서 휴대폰에서 글로 넣을 수 있습니다"; draw(); return@need }
            listening = true; heard = ""; note = ""
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { heard = said; draw() }
                override fun heard(said: String) {
                    listening = false
                    if (said.isBlank()) note = "아무 말도 못 들었습니다"
                    else { all = Memo.add(all, said, System.currentTimeMillis()); save(); at = 0; page = 0; note = "넣었습니다" }
                    draw()
                }
                override fun failed(reason: String) { listening = false; note = "$reason · 두 번 톡 해서 휴대폰에서 글로 넣을 수 있습니다"; draw() }
            })
            draw()
        }
    }

    override fun tap() { if (listening) { ears.stop(); listening = false; draw() } else listen() }

    override fun next() {
        val n = all.getOrNull(at) ?: return
        note = ""
        if (page + 1 < Memo.pages(n).size) page++ else if (at + 1 < all.size) { at++; page = 0 }
        draw()
    }

    override fun prev() {
        note = ""
        if (page > 0) page-- else if (at > 0) { at--; page = 0 }
        draw()
    }

    override fun hold() {
        val n = all.getOrNull(at)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (n != null) {
            items.add("읽어 주기" to { voice.say(n.text) })
            items.add("이 메모 지우기" to { all = Memo.drop(all, at); save(); at = at.coerceAtMost((all.size - 1).coerceAtLeast(0)); page = 0; note = "지웠습니다"; draw() })
        }
        items.add((if (serve == null) "휴대폰으로 꺼내기 · 글로 넣기" else "휴대폰으로 꺼내기 끄기") to { share() })
        tools("말로 메모", extra = items)
    }

    /** 같은 Wi-Fi 의 휴대폰·PC 에서 열 수 있게. 켠 동안에만 열립니다. */
    private fun share() {
        val on = serve
        if (on != null) { on.stop(); serve = null; note = ""; draw(); return }
        val key = Serve.key()
        val s = Serve(PORT, key) { req ->
            val now = System.currentTimeMillis()
            when {
                req.method == "POST" && req.path == "/add" -> {
                    val text = req.form["text"].orEmpty()
                    ui.post { all = Memo.add(all, text, System.currentTimeMillis()); save(); at = 0; page = 0; redraw() }
                    Serve.Reply(303, "/?k=$key")
                }
                req.path == "/text" -> Serve.Reply(200, Memo.text(all, now), "text/plain; charset=utf-8")
                else -> Serve.Reply(200, Memo.html(all, now, key))
            }
        }
        if (!s.start()) { note = "자리($PORT)를 열지 못했습니다"; draw(); return }
        serve = s
        draw()
    }

    override fun draw() {
        if (listening) { paint("◆ 말로 메모 · 듣는 중", "말하세요", heard, "말이 끝나면 저절로 들어갑니다 · 탭: 그만"); return }
        val url = serve?.url()
        val n = all.getOrNull(at)
        val foot = when {
            serve != null -> url ?: "Wi-Fi 에 붙어 있지 않습니다"
            else -> "탭: 말하기 · 쓸기: 넘기기 · 길게: 더"
        }
        if (n == null) {
            paint("◆ 말로 메모", note.ifEmpty { "탭하고 말하세요" }, "생각난 그 자리에서.\n말이 끝나면 저절로 들어갑니다.", foot)
            return
        }
        val pages = Memo.pages(n)
        val now = System.currentTimeMillis()
        paint(
            "◆ 메모 ${at + 1}/${all.size} · ${Memo.dayName(n.at, now)} ${Memo.clock(n.at)}" + Lens.pageNo(page, pages.size).let { if (it.isEmpty()) "" else " · $it" },
            note,
            pages[page.coerceIn(0, pages.size - 1)].joinToString("\n"),
            foot,
        )
    }
}
