package com.glim.web

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/**
 * 브라우저 — 읽기 모드를 기본으로 두는 안경 브라우저.
 *
 * 기존 안경 브라우저는 일반 웹 화면을 그대로 띄우고 스크롤하게 합니다. 시야 25도에서 그게 가장
 * 불편합니다. 여기서는 본문만 걷어내 렌즈 폭으로 다시 흘리고, 쪽을 미리 다 나눠 두고 넘깁니다.
 * 링크는 번호로 고릅니다. 포인터가 없는 기기라 커서를 옮기는 것보다 번호가 빠릅니다.
 *
 * 주소는 안경 조작(Glim Pad)이 휴대폰에서 넣어 줍니다. 아래 주소 칸이 늘 초점을 쥐고 있어
 * 휴대폰에서 보낸 글이 그대로 들어옵니다.
 *
 * 인터넷의 쪽만 읽는 것이 아닙니다. 안경에 받아 둔 PDF·HTML·글도 같은 엔진으로 읽습니다.
 * 읽는 모양이 같아야 하므로 길을 나누지 않았습니다 — 쪽 넘기기, 링크 번호, 담아 두기가
 * 웹에서든 받아 둔 문서에서든 똑같이 됩니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { ASK, LOADING, READ, LINKS, QUEUE, FILES, FAILED }

    private companion object {
        /** 읽기 권한을 물어볼 때 쓰는 번호. */
        const val ASK_READ = 41
    }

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
    private var files: List<Files.Item> = emptyList()
    private var scanning = false
    private var scanned = false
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
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vTitle = findViewById(R.id.title)
        vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot); vAddr = findViewById(R.id.addr)

        store = Store(this)
        queue = store.list()
        Open.clean(this)
        Shelf.mine(this)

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

        // 파일 관리자가 바로 띄운 경우에는 첫 화면을 건너뛰고 그 문서를 엽니다.
        if (!handed(intent)) draw()
    }

    override fun onDestroy() {
        page?.cancel()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 조작 ----

    /** 다른 앱이 문서나 주소를 건넸는지 봅니다. 건넨 것이 있으면 바로 읽습니다. */
    private fun handed(intent: Intent?): Boolean {
        val it0 = intent ?: return false
        if (it0.action == Intent.ACTION_VIEW) {
            val u = it0.data ?: return false
            if (u.scheme == "http" || u.scheme == "https") { go(u.toString()); return true }
            return hand(u)
        }
        if (it0.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val u = it0.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (u != null) return hand(u)
            val t = it0.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!t.isNullOrEmpty()) { go(t); return true }
        }
        return false
    }

    private fun hand(u: Uri): Boolean {
        val src = Open.of(this, u)
        if (src == null) {
            stage = Stage.FAILED
            reason = "이 문서는 읽을 수 없습니다. PDF · HTML · 글만 읽습니다"
            draw(); return true
        }
        openDoc(src); return true
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handed(intent)
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (learning) {
            note("키 $code ${KeyEvent.keyCodeToString(code)}")
            if (code == KeyEvent.KEYCODE_BACK) { learning = false; draw() } else draw()
            return true
        }

        Keys.digit(code)?.let { d ->
            if (stage == Stage.READ || stage == Stage.LINKS) { digit(d); return true }
            if (stage == Stage.FILES) { fileDigit(d); return true }
        }

        when (Keys.meaning(code)) {
            Keys.Act.TAP -> {
                if ((e?.repeatCount ?: 0) == 0) { held = false; ui.removeCallbacks(holdRun); ui.postDelayed(holdRun, HOLD_MS) }
                return true
            }
            Keys.Act.NEXT -> { next(); return true }
            Keys.Act.BACK -> { back(); return true }
            else -> {}
        }
        if (code == KeyEvent.KEYCODE_BACK) { if (stage != Stage.ASK) { home(); return true } }
        if (Keys.meaning(code) == null) note("키 $code ${KeyEvent.keyCodeToString(code)}")
        return super.onKeyDown(code, e)
    }

    // 길게 누르기는 누르고 있는 동안 스스로 잽니다. 전에는 시스템이 알려 주기를 기다렸는데,
    // 그 신호는 따로 청하지 않으면 오지 않아서 길게 누르기가 통하지 않았습니다.
    // 이제 기기가 반복 키를 보내든 말든 똑같이 동작하고, 탭은 손을 뗄 때 셉니다.
    private val HOLD_MS = 550L
    private var held = false
    private val holdRun = Runnable { held = true; hold() }

    override fun onKeyUp(code: Int, e: KeyEvent?): Boolean {
        if (code in Keys.TAP) {
            ui.removeCallbacks(holdRun)
            if (!held && !learning) tap()
            held = false
            return true
        }
        return super.onKeyUp(code, e)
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
        Stage.FILES -> { val f = files.getOrNull(pick); if (f != null) openFile(f) else rescan() }
        Stage.FAILED -> { stage = Stage.ASK; draw() }
        Stage.LOADING -> Unit
    }

    private fun hold() {
        when (stage) {
            Stage.ASK -> { learning = true; draw() }
            Stage.READ -> { keep(); }
            Stage.QUEUE -> { queue.getOrNull(pick)?.let { store.drop(it.url); queue = store.list(); pick = 0; draw() } }
            Stage.FILES -> rescan()
            else -> {}
        }
    }

    private fun next() {
        when (stage) {
            Stage.READ -> if (at < pages.size - 1) { at++; draw() }
            Stage.LINKS -> { pick = (pick + 1) % maxOf(1, Reader.linksOn(doc!!, pages[at]).size); draw() }
            Stage.QUEUE -> { pick = (pick + 1) % maxOf(1, queue.size); draw() }
            Stage.FILES -> { pick = (pick + 1) % maxOf(1, files.size); draw() }
            Stage.ASK -> { if (queue.isNotEmpty()) { stage = Stage.QUEUE; pick = 0; draw() } }
            else -> {}
        }
    }

    private fun back() {
        when (stage) {
            Stage.READ -> if (at > 0) { at--; draw() } else home()
            Stage.LINKS -> { stage = Stage.READ; draw() }
            Stage.QUEUE -> home()
            // 앞으로 쓸기는 담아 둔 글, 뒤로 쓸기는 받아 둔 문서. 양쪽으로 갈라 둡니다.
            Stage.ASK -> openFiles()
            Stage.FILES -> home()
            else -> home()
        }
    }

    private fun home() {
        page?.cancel()
        stage = Stage.ASK; doc = null; pages = emptyList(); at = 0; pick = 0
        queue = store.list()
        scanning = false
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

    // ---- 받아 둔 문서 ----

    /**
     * 문서 목록을 엽니다. 처음 열 때 한 번만 긁습니다. 긁는 데 디스크를 읽어
     * 딴 가닥에서 합니다. 안드로이드 12 까지는 받은 폴더를 보려면 권한이 필요합니다.
     */
    private fun openFiles() {
        stage = Stage.FILES; pick = 0; reason = ""
        if (!scanned) rescan() else draw()
        askRead()
    }

    /** 안드로이드 12 까지만 뜻이 있습니다. 13 이상에서는 무시되므로 묻지 않습니다. */
    private fun askRead() {
        if (Build.VERSION.SDK_INT > 32) return
        if (granted()) return
        try {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), ASK_READ)
        } catch (e: Exception) {}
    }

    private fun granted(): Boolean =
        Build.VERSION.SDK_INT > 32 || ContextCompat.checkSelfPermission(
            this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == ASK_READ && stage == Stage.FILES) rescan()
    }

    private fun rescan() {
        if (scanning) return
        scanning = true; reason = ""; draw()
        val can = granted()
        thread(name = "glim-shelf") {
            val found = try { Shelf.scan(this, can) } catch (e: Throwable) { emptyList() }
            ui.post {
                scanning = false; scanned = true
                files = found
                if (pick >= files.size) pick = 0
                if (stage == Stage.FILES) draw()
            }
        }
    }

    /** 목록에서 번호를 눌러 고릅니다. 지금 보이는 쪽의 번호입니다. */
    private fun fileDigit(d: Int) {
        val f = Files.at(files, pick / Files.PER, d) ?: return
        openFile(f)
    }

    private fun openFile(item: Files.Item) {
        val src = Open.of(item.path)
        if (src == null) {
            stage = Stage.FAILED; reason = "문서가 사라졌습니다"; draw(); rescan(); return
        }
        openDoc(src)
    }

    private fun openDoc(src: Open.Src) {
        stage = Stage.LOADING; reason = Files.label(src.kind); draw()
        page?.cancel()
        val p = Page(this)
        page = p
        Open.open(this, src, p, object : Open.Watcher {
            override fun got(d: Reader.Doc) { ui.post { show(d) } }
            override fun failed(why: String) { ui.post { stage = Stage.FAILED; reason = why; draw() } }
        })
    }

    // ---- 받기 ----

    private fun go(raw: String) {
        val what = Addr.read(raw) ?: return
        // 경로를 받으면 받아 둔 문서로 봅니다. PDF 는 WebView 가 못 여므로 길이 달라야 합니다.
        if (what is Addr.What.File) {
            val src = Open.of(what.path)
            if (src != null) { openDoc(src); return }
            stage = Stage.FAILED; reason = "그 자리에 읽을 문서가 없습니다"; draw(); return
        }
        val url = when (what) {
            is Addr.What.Open -> what.url
            is Addr.What.Find -> what.url
            is Addr.What.File -> what.path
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
                    "휴대폰의 안경 조작에서 주소나 찾을 말을 보내세요.\n안경에 받아 둔 PDF·HTML·글도 읽습니다.\n관자놀이를 길게: 입력 배우기"
                else ""
                vFoot.text = if (queue.isEmpty()) "뒤로 쓸기: 받아 둔 문서"
                else "쓸기: 담아 둔 글 ${queue.size}개 · 뒤로 쓸기: 받아 둔 문서"
            }
            Stage.LOADING -> {
                vHead.text = "◆ 브라우저"
                vTitle.text = if (reason.isEmpty()) "받는 중…" else "$reason 읽는 중…"
                vBody.text = if (reason == "PDF")
                    "쪽마다 글자를 뽑아 렌즈 폭으로 다시 흘립니다.\n쪽이 많으면 조금 걸립니다."
                else "본문만 걷어내 렌즈 폭으로 다시 흘립니다."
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
                // 여섯 개가 넘으면 고른 것이 보이지 않으므로, 고른 것이 있는 쪽을 보여 줍니다.
                val from = (pick / Files.PER) * Files.PER
                val part = queue.drop(from).take(Files.PER)
                vHead.text = "◆ 담아 둔 글"
                vTitle.text = "${queue.size}개" +
                    if (queue.size > Files.PER) " · ${from / Files.PER + 1} / ${(queue.size + Files.PER - 1) / Files.PER} 쪽" else ""
                vBody.text = if (queue.isEmpty()) "읽는 중에 관자놀이를 두 번 톡 하면 담깁니다."
                else part.mapIndexed { i, q ->
                    (if (from + i == pick) "▸ " else "  ") + Files.fold(q.title, Reader.COLS - 2)
                }.joinToString("\n")
                vFoot.text = if (queue.isEmpty()) "탭: 처음으로"
                else "탭: 열기 · 쓸기: 다음 · 길게: 버리기 · Wi-Fi 없이 읽힘"
            }
            Stage.FILES -> {
                val from = (pick / Files.PER) * Files.PER
                val part = files.drop(from).take(Files.PER)
                vHead.text = "◆ 받아 둔 문서"
                vTitle.text = when {
                    scanning -> "찾는 중…"
                    files.isEmpty() -> "읽을 문서가 없습니다"
                    files.size > Files.PER ->
                        "${files.size}개 · ${from / Files.PER + 1} / ${(files.size + Files.PER - 1) / Files.PER} 쪽"
                    else -> "${files.size}개"
                }
                vBody.text = when {
                    scanning -> "안경 안을 훑고 있습니다."
                    files.isEmpty() -> "Hi Rokid 로 PDF·HTML·글 파일을 안경에 넣으면\n여기에 뜹니다. 다른 앱에서 바로 건네줘도 열립니다."
                    else -> part.mapIndexed { i, f ->
                        (if (from + i == pick) "▸ " else "  ") +
                            "${i + 1} " + Files.fold(f.name, Reader.COLS - 4)
                    }.joinToString("\n")
                }
                val now = files.getOrNull(pick)
                vFoot.text = when {
                    scanning -> "잠시만"
                    files.isEmpty() -> "길게: 다시 찾기 · 뒤로 쓸기: 처음으로"
                    else -> "번호: 열기 · 쓸기: 다음" + (now?.let { " · " + it.tail() } ?: "")
                }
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
