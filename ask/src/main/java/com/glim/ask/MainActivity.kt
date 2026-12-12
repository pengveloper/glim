package com.glim.ask

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * 보고 묻기 — 로키드 글래스 2 안경 앱.
 *
 * 앞을 한 장 찍어 그 사진을 읽는 모델에게 묻고, 답을 렌즈에 띄웁니다. 같은 사진으로 이어 묻습니다.
 * 흐름은 [Flow]에 따로 두어 기기 없이도 시험합니다. 이 파일은 그 흐름을 화면·카메라·마이크·
 * 네트워크에 이어 붙이는 일만 합니다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var vault: Vault
    private lateinit var shot: Shot
    private lateinit var hear: Hear
    private lateinit var input: Input
    private var scan: Scan? = null
    private var vision: Vision? = null

    private var st = Flow.State()
    private var jpeg: ByteArray? = null
    private var thumb: Bitmap? = null
    private var learnScreen = false
    /** 지금 어느 길로 물었는지. 집인지 밖인지 렌즈 아랫줄에 적습니다. */
    private var road: Setup.Conf.Road? = null

    private val ui = Handler(Looper.getMainLooper())
    private val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault())

    private lateinit var vHead: TextView
    private lateinit var vClock: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView
    private lateinit var vBar: TextView
    private lateinit var vShot: ImageView

    private val askPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted(Manifest.permission.CAMERA)) begin() else {
            st = st.copy(stage = Flow.Stage.FAILED, reason = "카메라 권한이 없으면 아무것도 못 봅니다")
            draw()
        }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.lens)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vClock = findViewById(R.id.clock)
        vTitle = findViewById(R.id.title); vBody = findViewById(R.id.body)
        vFoot = findViewById(R.id.foot); vBar = findViewById(R.id.bar); vShot = findViewById(R.id.shot)

        vault = Vault(this)
        shot = Shot(this, this)
        hear = Hear(this)
        input = Input { act -> onAct(act) }

        val root = findViewById<View>(R.id.root)
        root.setOnTouchListener { _, e -> input.touch(e) }
        root.requestFocus()

        vault.load()?.let { st = Flow.onConf(st, it) }
        draw()
        tick()

        val need = buildList {
            if (!granted(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
            if (!granted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
        }
        if (need.isEmpty()) begin() else askPerms.launch(need.toTypedArray())
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    /** 권한이 있고 난 뒤. 설정이 있으면 카메라를 미리 붙이고, 없으면 QR을 찾습니다. */
    private fun begin() {
        if (st.conf == null) startScan() else shot.open { fail -> onShotFailed(fail) }
        draw()
    }

    override fun onDestroy() {
        super.onDestroy()
        shot.close(); scan?.stop(); hear.stop(); vision?.cancel()
        ui.removeCallbacksAndMessages(null)
    }

    // ---- 설정 QR ----

    private fun startScan() {
        scan?.stop()
        scan = Scan(this, this).also {
            it.start(
                found = { conf ->
                    vault.save(conf)
                    st = Flow.onConf(st, conf)
                    scan?.stop(); scan = null
                    shot.open { f -> onShotFailed(f) }
                    draw()
                },
                bad = { why -> st = st.copy(reason = why); draw() },
            )
        }
    }

    // ---- 조작 ----

    private fun onAct(a: Flow.Act) {
        if (learnScreen) { if (a == Flow.Act.SWIPE_B) { learnScreen = false; draw() }; return }
        if (a !in st.accepts()) return
        val step = Flow.act(st, a)
        st = step.state
        when (step.todo) {
            Flow.Do.Capture -> capture()
            Flow.Do.Listen -> listen()
            Flow.Do.Send -> send()
            Flow.Do.DropShot -> { jpeg = null; thumb = null; vision?.cancel() }
            Flow.Do.Cancel -> { hear.stop(); vision?.cancel() }
            Flow.Do.LearnInput -> { learnScreen = true; input.learning = true }
            Flow.Do.Nothing -> {}
        }
        draw()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean =
        if (input.key(e)) true else super.dispatchKeyEvent(e)

    override fun onTouchEvent(e: MotionEvent): Boolean =
        if (input.touch(e)) true else super.onTouchEvent(e)

    // ---- 바깥일 ----

    private fun capture() {
        road = null
        shot.take(
            ok = { bytes, small ->
                jpeg = bytes; thumb = small
                st = Flow.onShot(st)
                draw()
            },
            fail = { why -> onShotFailed(why) },
        )
    }

    private fun onShotFailed(why: String) {
        st = Flow.onShotFailed(st, why)
        jpeg = null; thumb = null
        draw()
    }

    private fun listen() {
        if (!hear.available) {
            // 말을 못 받는 안경이면 기본 질문으로 바로 보냅니다.
            val step = Flow.onHeard(st, "", Vision.defaultQuestion(vault.lang))
            st = step.state
            if (step.todo == Flow.Do.Send) send()
            draw()
            return
        }
        hear.start(vault.lang, object : Hear.Ears {
            override fun hearing(partial: String) { st = Flow.onHearing(st, partial); draw() }
            override fun heard(text: String) {
                val step = Flow.onHeard(st, text, Vision.defaultQuestion(vault.lang))
                st = step.state
                if (step.todo == Flow.Do.Send) send()
                draw()
            }
            override fun failed(reason: String) { st = Flow.onFailed(st, reason); draw() }
        })
    }

    private fun send() {
        val conf = st.conf ?: return
        val bytes = jpeg ?: run { onShotFailed("보낼 사진이 없습니다"); return }
        hear.stop()
        // 아무 말도 듣지 못한 채 탭으로 바로 보낸 경우에도 질문이 비지 않게 합니다.
        if (st.question.isBlank()) st = st.copy(question = Vision.defaultQuestion(vault.lang))
        st = Flow.onSending(st)
        draw()

        vision?.cancel()
        val v = Vision(conf)
        vision = v
        thread(name = "glim-ask") {
            v.ask(bytes, st.question, vault.lang, object : Vision.Watcher {
                override fun road(r: Setup.Conf.Road) { ui.post { road = r; draw() } }
                override fun piece(whole: String) { ui.post { st = Flow.onPiece(st, whole); draw() } }
                override fun done(whole: String) { ui.post { st = Flow.onFinished(st, whole); draw() } }
                override fun failed(reason: String) { ui.post { st = Flow.onFailed(st, reason); draw() } }
            })
        }
    }

    // ---- 렌즈 그리기 ----

    private fun tick() {
        vClock.text = hhmm.format(Date())
        ui.postDelayed({ tick() }, 20_000)
    }

    private fun card(): Lens.Card {
        if (learnScreen) {
            val seen = input.seen()
            return Lens.Card(
                head = "입력 배우기", title = "무엇이든 눌러 보세요",
                lines = if (seen.isEmpty()) listOf("아직 받은 입력이 없습니다.") else Lens.tail(seen),
                foot = "뒤로 쓸기 또는 뒤로 가기로 나감", hot = true,
            )
        }
        val conf = st.conf
        val name = conf?.label().orEmpty()
        val where = conf?.let {
            when {
                it.has(Setup.Conf.Road.AWAY) && it.has(Setup.Conf.Road.HOME) -> "집·밖"
                it.isLocal() -> "집 안"
                else -> "바깥"
            }
        }.orEmpty()
        // 받는 중과 답에서는 실제로 어느 길로 갔는지 보여 줍니다.
        val via = road?.let { conf?.roadName(it) }.orEmpty()
        val model = st.conf?.model.orEmpty()

        return when (st.stage) {
            Flow.Stage.NEED_SETUP -> Lens.Card(
                head = "보고 묻기", title = "설정 QR을 보세요",
                lines = Lens.wrap("휴대폰이나 PC로 glim.oddunit.co.kr/setup 을 열어 만든 QR을 보면 모델 주소가 들어갑니다.", COLS),
                foot = if (st.reason.isNotBlank()) st.reason else "길게: 입력 배우기",
                hot = st.reason.isNotBlank(),
            )
            Flow.Stage.IDLE -> Lens.Card(
                head = "보고 묻기", title = "무엇을 볼까요",
                lines = Lens.wrap("관자놀이를 한 번 탭하면 앞을 찍습니다. 보낼지는 찍은 뒤에 고릅니다.", COLS),
                foot = "$model · $name · $where",
            )
            Flow.Stage.BUSY -> Lens.Card(
                head = "보고 묻기", title = "잠시만요", lines = listOf("…"), foot = model,
            )
            Flow.Stage.SHOT -> Lens.Card(
                head = "보고 묻기", title = "이 그림을 보낼까요",
                lines = listOf("탭: 묻기 · 뒤로 쓸기: 다시 찍기"),
                foot = "${(jpeg?.size ?: 0) / 1024} KB · $name 으로만 나갑니다",
                showShot = true,
            )
            Flow.Stage.LISTEN -> Lens.Card(
                head = "보고 묻기", title = "듣고 있습니다",
                lines = Lens.wrap(st.question.ifBlank { "말해 보세요…" }, COLS),
                foot = if (vault.lang == "en") "English · 안경 마이크" else "한국어 · 안경 마이크",
                hot = true, caret = true,
            )
            Flow.Stage.STREAM -> Lens.Card(
                head = "보고 묻기", title = short(st.question),
                lines = Lens.tail(Lens.wrap(st.answer.ifBlank { "…" }, COLS), Lens.LINES - 1),
                foot = (if (via.isNotEmpty()) "$model · $via · 받는 중" else "$model · 받는 중"), caret = true,
            )
            Flow.Stage.DONE -> Lens.Card(
                head = "보고 묻기", title = short(st.question),
                lines = Lens.tail(Lens.wrap(st.answer, COLS), Lens.LINES - 1),
                foot = (if (via.isNotEmpty()) "$model · $via · 탭: 이어 묻기" else "$model · ${st.turn}번째 답 · 탭: 이어 묻기"),
            )
            Flow.Stage.FAILED -> Lens.Card(
                head = "보고 묻기", title = "되지 않았습니다",
                lines = Lens.wrap(st.reason, COLS),
                foot = if (st.hasShot) "탭: 다시 묻기 · 뒤로 쓸기: 처음으로" else "뒤로 쓸기: 처음으로",
                hot = true,
            )
        }
    }

    private fun draw() {
        val c = card()
        vHead.text = (if (c.hot) "▲ " else "◆ ") + c.head
        vHead.setTextColor(ContextCompat.getColor(this, if (c.hot) R.color.lens_hot else R.color.lens_dim))
        vTitle.text = c.title
        vBody.text = c.lines.joinToString("\n") + if (c.caret) " ▌" else ""
        vBody.visibility = if (c.lines.isEmpty()) View.GONE else View.VISIBLE
        vFoot.text = c.foot
        vBar.visibility = if (c.bar >= 0f) View.VISIBLE else View.GONE
        if (c.bar >= 0f) vBar.text = Lens.bar(c.bar)

        val t = thumb
        if (c.showShot && t != null) { vShot.setImageBitmap(t); vShot.visibility = View.VISIBLE }
        else vShot.visibility = View.GONE
    }

    private fun short(s: String) = if (Lens.width(s) <= 24) s else Lens.wrap(s, 24).first() + "…"

    companion object {
        /** 렌즈 한 줄에 들어가는 칸 수. 한글 기준 약 열여덟 자. */
        const val COLS = 36
    }
}
