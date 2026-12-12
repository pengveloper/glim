package com.glim.read

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.glim.ask.Scan
import com.glim.ask.Setup
import com.glim.ask.Shot
import com.glim.ask.Vault
import com.glim.ask.Vision
import java.util.Locale

/**
 * 확대·읽기 — 작은 글씨를 렌즈 글꼴로 다시 그려 줍니다.
 *
 * 기존 안경 돋보기 앱들은 카메라 그림을 확대해서 띄웁니다. 폭 480 에 초록 한 색인
 * 화면에서는 확대한 글자 사진이 원래보다 **더** 안 읽힙니다. 해상도가 모자라고 색이
 * 없어 획이 뭉개집니다.
 *
 * 그래서 그림을 키우지 않습니다. 글자를 읽어 내서 렌즈 글꼴로 다시 그립니다. 약병의
 * 6 포인트 글씨도 렌즈에서는 또렷해지고, 쪽으로 넘기며 읽고, 소리로 들을 수도 있습니다.
 *
 * 글자를 읽어 내는 일은 보고 묻기(Glim Ask)와 **같은 모델**이 합니다. 설정 QR 도 같은
 * 것을 씁니다 — 안경에 설정을 두 번 넣게 하지 않습니다. 집·밖 두 주소도 그대로 따릅니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { NEED_SETUP, IDLE, SHOT, READING, DONE, FAILED }

    private companion object {
        const val ASK_CAM = 81
        /** 글자를 옮겨 적는 일이라 넉넉히 받습니다. 한 쪽 분량은 되어야 합니다. */
        const val TOKENS = 1400
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var vault: Vault
    private lateinit var shot: Shot
    private var scan: Scan? = null
    private var vision: Vision? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var stage = Stage.NEED_SETUP
    private var conf: Setup.Conf? = null
    private var text = ""
    private var pages: List<Sheet.Page> = emptyList()
    private var at = 0
    private var reason = ""
    private var jpeg: ByteArray? = null
    private var speaking = false
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.read)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vTitle = findViewById(R.id.title)
        vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot)

        vault = Vault(this)
        shot = Shot(this, this)
        conf = vault.load()
        stage = if (conf == null) Stage.NEED_SETUP else Stage.IDLE

        tts = TextToSpeech(this) { s ->
            if (s == TextToSpeech.SUCCESS) {
                try { tts?.language = if (vault.lang == "en") Locale.ENGLISH else Locale.KOREAN } catch (e: Exception) {}
                ttsReady = true
            }
        }

        if (!camOk()) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), ASK_CAM)
        } else {
            begin()
        }
        draw()
    }

    override fun onDestroy() {
        scan?.stop()
        shot.close()
        vision?.cancel()
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun camOk(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req != ASK_CAM) return
        if (camOk()) begin()
        else { stage = Stage.FAILED; reason = "카메라 권한이 없으면 글자를 읽을 수 없습니다"; draw() }
    }

    private fun begin() {
        if (conf == null) startScan() else shot.open { why -> onFail(why) }
    }

    /** 설정 QR 은 보고 묻기와 같은 것입니다. 한 번 만들어 두 앱에 씁니다. */
    private fun startScan() {
        stage = Stage.NEED_SETUP; draw()
        scan = Scan(this, this).also {
            it.start(
                found = { c ->
                    vault.save(c)
                    conf = c
                    stage = Stage.IDLE
                    shot.open { why -> onFail(why) }
                    draw()
                },
                bad = { why -> reason = why; draw() },
            )
        }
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
        if (code == KeyEvent.KEYCODE_BACK && stage != Stage.IDLE) { home(); return true }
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
            Stage.IDLE -> capture()
            Stage.SHOT -> send()
            Stage.DONE -> next()
            Stage.FAILED -> home()
            Stage.NEED_SETUP -> {}
            Stage.READING -> {}
        }
    }

    private fun next() {
        when (stage) {
            Stage.DONE, Stage.READING -> if (at < pages.size - 1) { at++; draw() }
            else -> {}
        }
    }

    private fun back() {
        when (stage) {
            Stage.DONE, Stage.READING -> if (at > 0) { at--; draw() } else home()
            Stage.SHOT -> { jpeg = null; stage = Stage.IDLE; draw() }
            else -> home()
        }
    }

    private fun hold() {
        when (stage) {
            // 읽어 낸 글을 소리로. 걸으면서 들을 때, 또는 글자가 아주 많을 때 씁니다.
            Stage.DONE -> speak()
            Stage.IDLE -> { learning = true; draw() }
            else -> {}
        }
    }

    private fun home() {
        vision?.cancel()
        stopSpeak()
        stage = if (conf == null) Stage.NEED_SETUP else Stage.IDLE
        text = ""; pages = emptyList(); at = 0; reason = ""; jpeg = null
        draw()
    }

    // ---- 찍고 읽기 ----

    private fun capture() {
        shot.take(
            ok = { bytes, _ -> ui.post { jpeg = bytes; stage = Stage.SHOT; draw() } },
            fail = { why -> ui.post { onFail(why) } },
        )
    }

    private fun send() {
        val c = conf ?: return
        val bytes = jpeg ?: return
        stage = Stage.READING; text = ""; pages = emptyList(); at = 0; reason = ""; draw()
        vision?.cancel()
        val v = Vision(c)
        vision = v
        Thread {
            v.ask(
                bytes, Sheet.question(vault.lang), vault.lang,
                object : Vision.Watcher {
                    override fun piece(whole: String) { ui.post { onText(whole, false) } }
                    override fun done(whole: String) { ui.post { onText(whole, true) } }
                    override fun failed(why: String) { ui.post { onFail(why) } }
                },
                system = Sheet.orders(vault.lang),
                tokens = TOKENS,
            )
        }.start()
    }

    private fun onText(whole: String, finished: Boolean) {
        text = Sheet.tidy(whole)
        val before = pages.size
        pages = Sheet.pages(text)
        // 받는 중에도 읽을 수 있게 합니다. 쪽이 늘어나도 보던 자리는 지킵니다.
        if (at >= pages.size) at = maxOf(0, pages.size - 1)
        if (finished) {
            stage = Stage.DONE
            if (text.isBlank()) { reason = "글자를 찾지 못했습니다"; stage = Stage.FAILED }
        }
        if (finished || pages.size != before || at == pages.size - 1) draw()
    }

    private fun onFail(why: String) {
        stage = Stage.FAILED; reason = why; draw()
    }

    // ---- 소리로 읽기 ----

    private fun speak() {
        if (!ttsReady || text.isBlank()) return
        if (speaking) { stopSpeak(); draw(); return }
        speaking = true
        try {
            var first = true
            for (bit in Sheet.speakable(text)) {
                tts?.speak(
                    bit,
                    if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                    null, "glim-read",
                )
                first = false
            }
        } catch (e: Exception) {
            speaking = false
        }
        draw()
    }

    private fun stopSpeak() {
        speaking = false
        try { tts?.stop() } catch (e: Exception) {}
    }

    // ---- 렌즈 그리기 ----

    private fun draw() {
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
            Stage.NEED_SETUP -> {
                vHead.text = "◆ 확대·읽기"
                vTitle.text = "설정 QR 을 보여 주세요"
                vBody.text = "보고 묻기와 **같은** QR 입니다.\n이미 넣었다면 그걸 한 번 더 보여 주면 됩니다."
                vFoot.text = reason.ifEmpty { "휴대폰으로 glim.oddunit.co.kr/setup 에서 만듭니다" }
            }
            Stage.IDLE -> {
                vHead.text = "◆ 확대·읽기"
                vTitle.text = "읽을 것을 보세요"
                vBody.text = "관자놀이를 한 번 탭하면 앞을 찍습니다.\n약병, 메뉴판, 계약서처럼 작은 글씨를\n렌즈 글꼴로 다시 그려 줍니다."
                vFoot.text = (conf?.label().orEmpty()) + " · 길게: 입력 배우기"
            }
            Stage.SHOT -> {
                vHead.text = "◆ 확대·읽기"
                vTitle.text = "이 그림에서 읽을까요"
                vBody.text = "글자가 화면에 꽉 차게 가까이 대면\n더 잘 읽습니다."
                vFoot.text = "탭: 읽기 · 뒤로 쓸기: 다시 찍기"
            }
            Stage.READING, Stage.DONE -> drawText()
            Stage.FAILED -> {
                vHead.text = "▲ 확대·읽기"
                vTitle.text = "읽지 못했습니다"
                vBody.text = reason
                vFoot.text = "탭: 처음으로"
            }
        }
    }

    private fun drawText() {
        val p = pages.getOrNull(at)
        vHead.text = "◆ 읽은 글"
        vTitle.text = if (stage == Stage.READING) "읽는 중…" else ""
        vBody.text = p?.lines?.joinToString("\n").orEmpty()
        vFoot.text = buildString {
            if (p != null) append("${p.at} / ${p.of} 쪽")
            if (stage == Stage.READING) append(" · 받는 중")
            else {
                append(" · 쓸기: 다음")
                if (ttsReady) append(if (speaking) " · 길게: 멈춤" else " · 길게: 소리로")
            }
        }
    }
}
