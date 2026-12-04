package com.glim.web

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 브라우저 — 읽기 모드를 기본으로 두는 안경 브라우저.
 *
 * 기존 안경 브라우저는 일반 웹 화면을 그대로 띄우고 스크롤하게 합니다. 시야 25도에서 그게 가장
 * 불편합니다. 여기서는 본문만 걷어내 렌즈 폭으로 다시 흘리고, 쪽을 미리 다 나눠 두고 넘깁니다.
 * 링크는 번호로 고릅니다. 포인터가 없는 기기라 커서를 옮기는 것보다 번호가 빠릅니다.
 *
 * 주소는 안경 조작(Glim Pad)이 휴대폰에서 넣어 줍니다. 아래 주소 칸이 늘 초점을 쥐고 있어
 * 휴대폰에서 보낸 글이 그대로 들어옵니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { ASK, LOADING, READ, LINKS, QUEUE, FAILED }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private var page: Page? = null

    private var stage = Stage.ASK
    private var doc: Reader.Doc? = null
    private var pages: List<Reader.Page> = emptyList()
    private var at = 0
    private var reason = ""
    private var typing = ""
    private var queue: List<Queue.Item> = emptyList()
    private var pick = 0
    private var digits = StringBuilder()
    private var digitsAt = 0L
    private val learn = LinkedHashMap<String, Int>()
    private var learning = false

    private lateinit var vHead: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView
    private lateinit var vAddr: EditText

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.lens)

        vHead = findViewById(R.id.head); vTitle = findViewById(R.id.title)
        vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot); vAddr = findViewById(R.id.addr)

        store = Store(this)
        queue = store.list()

        // 안경에는 키보드가 없습니다. 이 칸은 안경 조작이 글을 넣어 주는 자리라,
        // 소프트 키보드를 띄우지 않고 초점만 쥐고 있습니다.
        vAddr.showSoftInputOnFocus = false
        vAddr.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                typing = s?.toString().orEmpty()
                if (stage == Stage.ASK) draw()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        vAddr.setOnEditorActionListener { _, _, _ -> go(typing); true }

        draw()
    }

    override fun onDestroy() {
        page?.cancel()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 조작 ----

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (learning) {
            note("키 $code ${KeyEvent.keyCodeToString(code)}")
            if (code == KeyEvent.KEYCODE_BACK) { learning = false; draw() } else draw()
            return true
        }

        Keys.digit(code)?.let { d -> if (stage == Stage.READ || stage == Stage.LINKS) { digit(d); return true } }

        when (Keys.meaning(code)) {
            Keys.Act.TAP -> { tap(); return true }
            Keys.Act.NEXT -> { next(); return true }
            Keys.Act.BACK -> { back(); return true }
            else -> {}
        }
        if (code == KeyEvent.KEYCODE_BACK) { if (stage != Stage.ASK) { home(); return true } }
        if (Keys.meaning(code) == null) note("키 $code ${KeyEvent.keyCodeToString(code)}")
        return super.onKeyDown(code, e)
    }

    override fun onKeyLongPress(code: Int, e: KeyEvent?): Boolean {
        if (code in Keys.TAP) { hold(); return true }
        return super.onKeyLongPress(code, e)
    }

    private fun note(what: String) {
        learn[what] = (learn[what] ?: 0) + 1
        while (learn.size > 20) learn.remove(learn.keys.first())
    }

    private fun tap() = when (stage) {
        Stage.ASK -> go(typing)
        Stage.READ -> next()
        Stage.LINKS -> { val l = Reader.linksOn(doc!!, pages[at]).getOrNull(pick); if (l != null) go(l.href) else Unit }
        Stage.QUEUE -> { val q = queue.getOrNull(pick); if (q != null) openSaved(q.url) else Unit }
        Stage.FAILED -> { stage = Stage.ASK; draw() }
        Stage.LOADING -> Unit
    }

    private fun hold() {
        when (stage) {
            Stage.ASK -> { learning = true; draw() }
            Stage.READ -> { keep(); }
            Stage.QUEUE -> { queue.getOrNull(pick)?.let { store.drop(it.url); queue = store.list(); pick = 0; draw() } }
            else -> {}
        }
    }

    private fun next() {
        when (stage) {
            Stage.READ -> if (at < pages.size - 1) { at++; draw() }
            Stage.LINKS -> { pick = (pick + 1) % maxOf(1, Reader.linksOn(doc!!, pages[at]).size); draw() }
            Stage.QUEUE -> { pick = (pick + 1) % maxOf(1, queue.size); draw() }
            Stage.ASK -> { if (queue.isNotEmpty()) { stage = Stage.QUEUE; pick = 0; draw() } }
            else -> {}
        }
    }

    private fun back() {
        when (stage) {
            Stage.READ -> if (at > 0) { at--; draw() } else home()
            Stage.LINKS -> { stage = Stage.READ; draw() }
            Stage.QUEUE -> home()
            else -> home()
        }
    }

    private fun home() {
        page?.cancel()
        stage = Stage.ASK; doc = null; pages = emptyList(); at = 0; pick = 0
        queue = store.list()
        vAddr.setText("")
        vAddr.requestFocus()
        draw()
    }

    /**
     * 숫자를 모아 링크 번호로 씁니다. 1초 안에 이어 누르면 두 자리입니다.
     * 0 은 번호가 아니라 이 쪽의 링크를 글과 함께 펼쳐 보는 자리입니다.
     */
    private fun digit(d: Int) {
        val now = System.currentTimeMillis()
        if (now - digitsAt > 1000) digits.setLength(0)
        digitsAt = now

        if (d == 0 && digits.isEmpty()) {
            val d0 = doc ?: return
            if (stage == Stage.LINKS) { stage = Stage.READ }
            else if (Reader.linksOn(d0, pages[at]).isNotEmpty()) { stage = Stage.LINKS; pick = 0 }
            draw()
            return
        }

        digits.append(d)
        val n = digits.toString().toIntOrNull() ?: return
        val l = doc?.let { Reader.link(it, n) }
        if (l != null) { digits.setLength(0); go(l.href) } else draw()
    }

    // ---- 받기 ----

    private fun go(raw: String) {
        val what = Addr.read(raw) ?: return
        val url = when (what) {
            is Addr.What.Open -> what.url
            is Addr.What.Find -> what.url
            is Addr.What.File -> "file://" + what.path
        }
        store.open(url)?.let { saved ->
            // 이미 담아 둔 글이면 Wi-Fi 없이 바로 엽니다.
            show(saved); return
        }
        stage = Stage.LOADING; reason = ""; draw()
        page?.cancel()
        val p = Page(this)
        page = p
        p.load(url, object : Page.Watcher {
            // 식 본문으로 쓰면 Handler.post 의 Boolean 이 반환형이 되어 Unit 과 맞지 않습니다.
            override fun got(d: Reader.Doc) { ui.post { show(d) } }
            override fun failed(why: String) { ui.post { stage = Stage.FAILED; reason = why; draw() } }
        })
    }

    private fun openSaved(url: String) {
        val d = store.open(url)
        if (d == null) { stage = Stage.FAILED; reason = "담아 둔 글을 열지 못했습니다"; draw() }
        else show(d)
    }

    private fun show(d: Reader.Doc) {
        doc = d
        pages = Reader.paginate(d)
        at = 0; pick = 0
        stage = Stage.READ
        draw()
    }

    private fun keep() {
        val d = doc ?: return
        val ok = store.save(d, pages.size)
        queue = store.list()
        reason = if (ok) "담았습니다" else "담지 못했습니다"
        draw()
        ui.postDelayed({ if (stage == Stage.READ) { reason = ""; draw() } }, 2500)
    }

    // ---- 렌즈 그리기 ----

    private fun draw() {
        vAddr.visibility = if (stage == Stage.ASK) View.VISIBLE else View.GONE
        if (stage == Stage.ASK && !vAddr.hasFocus()) vAddr.requestFocus()

        val hot = stage == Stage.FAILED || learning
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vTitle.text = "무엇이든 눌러 보세요"
            vBody.text = (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(6).map { "${it.key} × ${it.value}" }).joinToString("\n")
            vFoot.text = "뒤로 가기로 나감"
            return
        }

        when (stage) {
            Stage.ASK -> {
                vHead.text = "◆ 브라우저"
                vTitle.text = if (typing.isBlank()) "어디로 갈까요" else "엔터로 엽니다"
                vBody.text = if (typing.isBlank())
                    "휴대폰의 안경 조작에서 주소나 찾을 말을 보내세요.\n관자놀이를 길게: 입력 배우기"
                else ""
                vFoot.text = if (queue.isEmpty()) "읽기 대기열 비어 있음"
                else "쓸기: 읽기 대기열 ${queue.size}개"
            }
            Stage.LOADING -> {
                vHead.text = "◆ 브라우저"
                vTitle.text = "받는 중…"
                vBody.text = "본문만 걷어내 렌즈 폭으로 다시 흘립니다."
                vFoot.text = "뒤로 쓸기: 그만두기"
            }
            Stage.READ -> {
                val d = doc ?: return
                val p = pages.getOrNull(at) ?: return
                vHead.text = "◆ " + d.site.ifEmpty { Addr.site(d.url) }
                vTitle.text = d.title
                vBody.text = p.lines.joinToString("\n") { line ->
                    when (line.kind) {
                        Reader.Kind.HEAD -> "— " + line.text
                        Reader.Kind.QUOTE -> "| " + line.text
                        Reader.Kind.GAP -> ""
                        else -> line.text
                    }
                }
                val links = Reader.linksOn(d, p)
                vFoot.text = buildString {
                    append("${p.at} / ${p.of} 쪽")
                    if (links.isNotEmpty()) append(" · 번호로 따라가기 · 0: 목록")
                    else append(" · 쓸기: 다음 · 길게: 담기")
                    if (reason.isNotEmpty()) append(" · $reason")
                    else if (store.has(d.url)) append(" · 담아 둠")
                }
            }
            Stage.LINKS -> {
                val d = doc ?: return
                val links = Reader.linksOn(d, pages[at])
                vHead.text = "◆ 이 쪽의 링크"
                vTitle.text = "번호를 누르면 따라갑니다"
                vBody.text = links.joinToString("\n") { l ->
                    (if (links.indexOf(l) == pick) "▸ " else "  ") + "[${l.n}] " + l.text.take(26)
                }
                vFoot.text = "쓸기: 다음 · 탭: 열기"
            }
            Stage.QUEUE -> {
                vHead.text = "◆ 읽기 대기열"
                vTitle.text = "담아 둔 글 ${queue.size}개"
                vBody.text = if (queue.isEmpty()) "읽는 중에 관자놀이를 길게 누르면 담깁니다."
                else queue.take(6).mapIndexed { i, q ->
                    (if (i == pick) "▸ " else "  ") + q.title.take(26)
                }.joinToString("\n")
                vFoot.text = "탭: 열기 · 길게: 버리기 · Wi-Fi 없이도 읽힘"
            }
            Stage.FAILED -> {
                vHead.text = "▲ 브라우저"
                vTitle.text = "열지 못했습니다"
                vBody.text = reason
                vFoot.text = "탭: 처음으로"
            }
        }
    }
}
