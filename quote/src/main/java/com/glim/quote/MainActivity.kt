package com.glim.quote

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Serve

/**
 * 밑줄 — 문장을 보고 탭하면 옮겨 적어 모읍니다.
 *
 *   탭      한가운데 문장 모으기
 *   쓸기    모은 문장 넘겨 보기
 *   길게    책 이름 말하기, 지우기, 휴대폰으로 꺼내기
 *
 * 사진은 내 모델에만 가고 남기지 않습니다. 모은 문장은 안경 안에 있고,
 * '휴대폰으로 꺼내기' 를 켠 동안에만 같은 Wi-Fi 에서 열 수 있습니다.
 */
class MainActivity : LensActivity() {

    private companion object { const val PORT = 8727 }

    private lateinit var eye: Eye
    private lateinit var mind: Mind
    private lateinit var ears: Ears
    private val keep by lazy { getSharedPreferences("quote", Context.MODE_PRIVATE) }
    private var all: List<Lines.Line> = emptyList()
    private var book = ""
    private var at = 0
    private var page = 0
    private var working = ""
    private var why = ""
    private var note = ""
    private var serve: Serve? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); mind = Mind(this); ears = Ears(this)
        all = Lines.read(keep.getString("all", null)); book = keep.getString("book", "").orEmpty()
        draw()
    }

    private fun save() { keep.edit().putString("all", Lines.write(all)).putString("book", book).apply() }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없으면 볼 수 없습니다"; draw() }
            else eye.start(ready = { }, fail = { why = it; draw() })
        }
    }

    override fun onPause() { eye.stop(); mind.cancel(); ears.stop(); working = ""; super.onPause() }
    override fun onDestroy() { serve?.stop(); super.onDestroy() }

    override fun tap() {
        if (working.isNotEmpty()) return
        why = ""; note = ""; working = "보는 중…"; draw()
        eye.shot(ok = { jpeg ->
            working = "옮겨 적는 중…"; draw()
            mind.ask(Lines.SYSTEM, Lines.ASK, jpeg, tokens = 260, max = 600, to = object : Mind.To {
                override fun done(whole: String) {
                    working = ""
                    val t = Lines.tidy(whole)
                    if (t == null) why = "읽을 수 없습니다. 문장이 가운데 오게, 조금 가까이서 다시"
                    else { all = Lines.add(all, t, book, System.currentTimeMillis()); save(); at = 0; page = 0; note = "모았습니다" }
                    draw()
                }
                override fun failed(reason: String) { working = ""; why = reason; draw() }
            })
        }, fail = { working = ""; why = it; draw() })
    }

    override fun next() {
        val l = all.getOrNull(at) ?: return
        note = ""; why = ""
        if (page + 1 < Lines.pages(l).size) page++ else if (at + 1 < all.size) { at++; page = 0 }
        draw()
    }
    override fun prev() { note = ""; why = ""; if (page > 0) page-- else if (at > 0) { at--; page = 0 }; draw() }

    private fun nameBook() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { why = "마이크 권한이 없습니다. 휴대폰으로 꺼내기에서 책 이름을 넣을 수 있습니다"; draw(); return@need }
            working = "책 이름을 말하세요"; draw()
            ears.once("ko-KR", object : Ears.To {
                override fun heard(said: String) { working = ""; if (said.isNotBlank()) { book = said.trim(); save(); note = "이제 '$book' 으로 모읍니다" }; draw() }
                override fun failed(reason: String) { working = ""; why = "$reason · 휴대폰으로 꺼내기에서 책 이름을 넣을 수 있습니다"; draw() }
            })
        }
    }

    private fun share() {
        val on = serve
        if (on != null) { on.stop(); serve = null; draw(); return }
        val key = Serve.key()
        val s = Serve(PORT, key) { req ->
            when {
                req.method == "POST" && req.path == "/book" -> {
                    val b = req.form["book"].orEmpty().trim().take(60)
                    ui.post { book = b; save(); redraw() }
                    Serve.Reply(303, "/?k=$key")
                }
                req.path == "/md" -> Serve.Reply(200, Lines.markdown(all), "text/plain; charset=utf-8")
                else -> Serve.Reply(200, Lines.html(all, book, key))
            }
        }
        if (!s.start()) { why = "자리($PORT)를 열지 못했습니다"; draw(); return }
        serve = s; draw()
    }

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("책 이름 말하기" + (if (book.isNotEmpty()) " (지금: ${Lens.clip(book, 14)})" else "") to { nameBook() })
        if (all.getOrNull(at) != null) items.add("이 문장 지우기" to { all = Lines.drop(all, at); save(); at = 0; page = 0; note = "지웠습니다"; draw() })
        items.add((if (serve == null) "휴대폰으로 꺼내기" else "휴대폰으로 꺼내기 끄기") to { share() })
        tools("밑줄", extra = items)
    }

    override fun draw() {
        val head = "밑줄" + (if (book.isNotEmpty()) " · " + Lens.clip(book, 16) else "")
        if (working.isNotEmpty()) { paint("◆ $head", working, "", "문장이 가운데 오게 보세요"); return }
        if (why.isNotEmpty()) { paint("▲ $head", why, "", "탭: 다시", hot = true); return }
        val foot = serve?.let { it.url() ?: "Wi-Fi 에 붙어 있지 않습니다" } ?: "탭: 모으기 · 쓸기: 넘기기 · 길게: 더"
        val l = all.getOrNull(at)
        if (l == null) { paint("◆ $head", "문장을 보고 탭", "그 문장이 글로 옮겨져 쌓입니다.\n두 번 톡 해서 책 이름을 말해 두면 책별로 모입니다.", foot); return }
        val pages = Lines.pages(l)
        paint("◆ $head · ${at + 1}/${all.size}" + Lens.pageNo(page, pages.size).let { if (it.isEmpty()) "" else " · $it" },
            note, pages[page.coerceIn(0, pages.size - 1)].joinToString("\n"), foot)
    }
}
