package com.glim.hud

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * HUD 커넥터 — 휴대폰 알림을 렌즈로, 그리고 **말로 답장**.
 *
 * 원스토어의 HUD 커넥터를 비롯한 기존 앱들은 알림을 그대로 눈앞에 흘립니다. 쇼핑 앱
 * 광고가 시야 한가운데 뜨는 걸 삼십 분 참으면 안경을 벗게 됩니다. 그리고 읽기만 됩니다 —
 * 답을 하려면 결국 휴대폰을 꺼냅니다. 그러면 안경을 쓸 까닭이 없습니다.
 *
 * 여기서 다른 것은 셋입니다.
 *
 *   거르기   앱마다 규칙을 둡니다. 다 띄움 · 고른 말만 · 안 띄움, 조용한 시각, 걸을 때는 가림
 *   묶기     같은 방에서 다섯 개가 와도 카드는 한 장, 수만 올라갑니다
 *   답장     관자놀이를 길게 누르고 말하면 그대로 답장이 나갑니다
 *
 * 알림은 안경에 적지 않습니다. 스쳐 가는 것이고, 안경을 잃어버렸을 때 남의 손에
 * 들어가면 안 됩니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { PAIR, CARDS, LIST, RULES, REPLY }

    private companion object {
        const val ASK_MIC = 61
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private lateinit var link: Link
    private var hear: Hear? = null

    private var stage = Stage.PAIR
    private var cards: List<Deck.Card> = emptyList()
    private var pick = 0
    private var book = Rule.Book()
    private var rulePick = 0
    private var heard = ""
    private var note = ""
    private var linked = false
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView
    private lateinit var vQr: ImageView

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val before = cards.size
            cards = Deck.sweep(cards, now)
            val on = now - link.phoneSeen < 90_000L
            if (cards.size != before || on != linked) { linked = on; draw() }
            ui.postDelayed(this, 2000)
        }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.hud)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vTitle = findViewById(R.id.title)
        vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot)
        vQr = findViewById(R.id.qr)

        store = Store(this)
        book = store.rules()
        hear = Hear(this)
        // 휴대폰을 받는 자리는 화면과 따로 살아 있습니다. 다른 Glim 앱이 자리를 물을 때도 써야 해서.
        val shared = Hub.link(this)
        link = shared ?: Link(store.key())
        if (shared == null) note = "자리(8724)를 열지 못했습니다. 앱을 다시 켜 보세요"
        Hub.watch(object : Link.Watcher {
            override fun came(notes: List<Note.Item>) { ui.post { onNotes(notes) } }
            override fun linked(on: Boolean) { ui.post { if (!linked) { linked = true; if (stage == Stage.PAIR) stage = Stage.CARDS; draw() } } }
        })

        ui.post(tick)
        draw()
    }

    override fun onDestroy() {
        Hub.watch(null)
        hear?.stop()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 들어오는 알림 ----

    private fun onNotes(ns: List<Note.Item>) {
        val now = System.currentTimeMillis()
        val minute = java.util.Calendar.getInstance().let {
            it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE)
        }
        var shown = 0
        for (n in ns) {
            when (Rule.judge(book, n, minute, store.walking())) {
                Rule.Verdict.HIDE -> {}
                Rule.Verdict.SHOW, Rule.Verdict.SILENT -> { cards = Deck.put(cards, n, now); shown++ }
            }
        }
        if (shown > 0 && stage != Stage.REPLY && stage != Stage.RULES) {
            stage = Stage.CARDS
            pick = 0
        }
        draw()
    }

    // ---- 조작 ----

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        note(KeyEvent.keyCodeToString(code))
        if (learning) {
            if (code == KeyEvent.KEYCODE_BACK) { learning = false; draw() } else draw()
            return true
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
        if (code == KeyEvent.KEYCODE_BACK && stage != Stage.CARDS) { home(); return true }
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

    private fun tap() {
        when (stage) {
            Stage.PAIR -> { stage = Stage.CARDS; draw() }
            // 보고 있던 카드를 치웁니다. 읽었으면 눈앞에서 사라지는 게 맞습니다.
            Stage.CARDS -> dropNow()
            Stage.LIST -> { if (cards.isNotEmpty()) { stage = Stage.CARDS; draw() } }
            Stage.RULES -> cycleRule()
            Stage.REPLY -> {}
        }
    }

    private fun next() {
        when (stage) {
            Stage.CARDS -> { if (cards.size > 1) { stage = Stage.LIST; pick = 0; draw() } }
            Stage.LIST -> { pick = (pick + 1) % maxOf(1, cards.size); draw() }
            Stage.RULES -> { rulePick = (rulePick + 1) % maxOf(1, book.rules.size + 1); draw() }
            Stage.PAIR -> { stage = Stage.RULES; rulePick = 0; draw() }
            Stage.REPLY -> {}
        }
    }

    private fun back() {
        when (stage) {
            Stage.LIST, Stage.RULES -> home()
            Stage.REPLY -> { hear?.stop(); stage = Stage.CARDS; draw() }
            Stage.CARDS -> { stage = Stage.PAIR; draw() }
            Stage.PAIR -> {}
        }
    }

    private fun hold() {
        when (stage) {
            Stage.CARDS -> reply()
            Stage.PAIR -> { learning = true; draw() }
            Stage.LIST -> { stage = Stage.RULES; rulePick = 0; draw() }
            else -> {}
        }
    }

    private fun home() {
        stage = if (cards.isEmpty()) Stage.PAIR else Stage.CARDS
        pick = 0
        draw()
    }

    private fun dropNow() {
        val c = cards.getOrNull(pick) ?: return
        link.push(Note.Do.Drop(c.last.key))
        cards = Deck.drop(cards, c.group)
        if (pick >= cards.size) pick = 0
        if (cards.isEmpty()) stage = Stage.PAIR
        draw()
    }

    // ---- 답장 ----

    private fun reply() {
        val c = cards.getOrNull(pick) ?: return
        if (!c.last.canReply) { note = "이 알림에는 답장할 수 없습니다"; draw(); return }
        val h = hear ?: return
        if (!h.available) { note = "이 안경에는 음성 인식이 없습니다"; draw(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            try {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
            } catch (e: Exception) {}
            return
        }
        stage = Stage.REPLY; heard = ""; note = ""; draw()
        h.start("ko-KR", object : Hear.Ears {
            override fun hearing(partial: String) { ui.post { heard = partial; draw() } }
            override fun heard(text: String) { ui.post { send(c, text) } }
            override fun failed(reason: String) {
                ui.post { note = reason; stage = Stage.CARDS; draw() }
            }
        })
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == ASK_MIC && res.firstOrNull() == PackageManager.PERMISSION_GRANTED) reply()
    }

    private fun send(c: Deck.Card, text: String) {
        val t = text.trim()
        if (t.isEmpty()) { note = "아무 말도 못 들었습니다"; stage = Stage.CARDS; draw(); return }
        link.push(Note.Do.Reply(c.last.key, t))
        cards = Deck.drop(cards, c.group)
        if (pick >= cards.size) pick = 0
        note = "보냈습니다: " + Deck.clip(t, 22)
        stage = if (cards.isEmpty()) Stage.PAIR else Stage.CARDS
        draw()
        ui.postDelayed({ if (note.startsWith("보냈습니다")) { note = ""; draw() } }, 3000)
    }

    // ---- 규칙 고치기 ----

    /**
     * 고른 앱의 규칙을 한 칸 돌립니다. 다 띄움 → 중요한 것만 → 안 띄움 → 다 띄움.
     * 안경에서 규칙을 고치는 가장 빠른 길입니다. 긴 설정 화면을 열지 않습니다.
     */
    private fun cycleRule() {
        val apps = seen()
        val app = apps.getOrNull(rulePick) ?: return
        val now = book.of(app)?.show ?: book.rest
        val next = when (now) {
            Rule.Show.ALL -> Rule.Show.SOME
            Rule.Show.SOME -> Rule.Show.NONE
            Rule.Show.NONE -> Rule.Show.ALL
        }
        book = Rule.set(book, (book.of(app) ?: Rule.One(app)).copy(show = next))
        store.save(book)
        draw()
    }

    /** 규칙이 있는 앱과, 지금 떠 있는 카드의 앱. 아직 안 온 앱은 보여 줄 수 없습니다. */
    private fun seen(): List<String> =
        (book.rules.map { it.app } + cards.map { it.app }).distinct()

    // ---- 렌즈 그리기 ----

    private fun draw() {
        val hot = learning || note.isNotEmpty() && !note.startsWith("보냈습니다")
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))
        vQr.visibility = View.GONE

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vTitle.text = "무엇이든 눌러 보세요"
            vBody.text = (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(6).map { "${it.key} × ${it.value}" }).joinToString("\n")
            vFoot.text = "뒤로 가기로 나감"
            return
        }

        when (stage) {
            Stage.PAIR -> drawPair()
            Stage.CARDS -> drawCard()
            Stage.LIST -> {
                vHead.text = "◆ 온 알림 ${cards.size}개"
                vTitle.text = "탭: 보기 · 쓸기: 다음"
                vBody.text = Deck.list(cards, pick).joinToString("\n")
                vFoot.text = "길게: 규칙 · 뒤로: 나가기"
            }
            Stage.RULES -> drawRules()
            Stage.REPLY -> {
                val c = cards.getOrNull(pick)
                vHead.text = "◆ 답장 · " + (c?.who.orEmpty())
                vTitle.text = "듣고 있습니다"
                vBody.text = if (heard.isBlank()) "말하면 그대로 보냅니다." else Deck.wrap(heard).joinToString("\n")
                vFoot.text = "뒤로 쓸기: 그만두기"
            }
        }
    }

    private fun drawPair() {
        val url = link.url()
        vHead.text = "◆ HUD 커넥터"
        if (url == null) {
            vTitle.text = "Wi-Fi 에 붙어 있지 않습니다"
            vBody.text = "안경과 휴대폰이 같은 Wi-Fi 에 있어야 합니다."
            vFoot.text = "붙으면 여기에 QR 이 뜹니다"
            return
        }
        vTitle.text = if (linked) "휴대폰이 붙어 있습니다" else "휴대폰에서 이 QR 을 찍으세요"
        vBody.text = if (linked) "알림이 오면 여기에 뜹니다.\n쓸기: 규칙 보기" else ""
        vFoot.text = Pairing.pretty(link.key) + " · " + (link.ip() ?: "")
        if (!linked) {
            vQr.visibility = View.VISIBLE
            vQr.setImageBitmap(qr(url))
        }
    }

    private fun drawCard() {
        val c = cards.getOrNull(pick)
        if (c == null) { stage = Stage.PAIR; drawPair(); return }
        vHead.text = "◆ " + c.who + (if (cards.size > 1) "  (${pick + 1}/${cards.size})" else "")
        val ls = Deck.lines(c)
        vTitle.text = ls.firstOrNull().orEmpty()
        vBody.text = ls.drop(1).joinToString("\n")
        vFoot.text = when {
            note.isNotEmpty() -> note
            c.last.canReply -> "길게: 말로 답장 · 탭: 치우기 · 쓸기: 목록"
            else -> "탭: 치우기 · 쓸기: 목록"
        }
    }

    private fun drawRules() {
        val apps = seen()
        vHead.text = "◆ 알림 규칙"
        if (apps.isEmpty()) {
            vTitle.text = "아직 받은 앱이 없습니다"
            vBody.text = "알림이 한 번 오면 그 앱이 여기 뜹니다.\n그때부터 앱마다 규칙을 둘 수 있습니다."
            vFoot.text = "뒤로: 나가기"
            return
        }
        vTitle.text = "탭: 바꾸기 · 쓸기: 다음"
        val from = (rulePick / 5) * 5
        vBody.text = apps.drop(from).take(5).mapIndexed { i, app ->
            val mark = if (from + i == rulePick) "▸ " else "  "
            val label = cards.firstOrNull { it.app == app }?.last?.label.orEmpty()
            mark + Deck.clip(Rule.say(book.of(app) ?: Rule.One(app, book.rest), label), Deck.COLS - 2)
        }.joinToString("\n")
        vFoot.text = "다 띄움 → 중요한 것만 → 안 띄움"
    }

    /** 짝짓기 QR. 안경 조작과 같은 모눈 만들기를 씁니다. */
    private fun qr(text: String): Bitmap {
        val m = Qr.make(text)
        val n = m.size
        val quiet = 2
        val size = n + quiet * 2
        val scale = 5
        val bmp = Bitmap.createBitmap(size * scale, size * scale, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (y in 0 until n) for (x in 0 until n) {
            if (!m[y][x]) continue
            for (dy in 0 until scale) for (dx in 0 until scale) {
                bmp.setPixel((x + quiet) * scale + dx, (y + quiet) * scale + dy, Color.BLACK)
            }
        }
        return bmp
    }
}
