package com.glim.talk

import android.Manifest
import android.content.Context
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
import com.glim.ask.Vault
import java.util.Locale

/**
 * 라이브 통역 — 상대 말이 상대 얼굴 위에 뜹니다.
 *
 * 휴대폰 통역 앱은 화면을 상대에게 내밀었다 거둬들였다 해야 합니다. 그 동작 때문에
 * 대화가 한 박자씩 끊기고 눈을 맞추지 못합니다. 안경을 쓰면 상대 말이 얼굴 위에 떠서
 * 눈을 떼지 않고 이야기할 수 있습니다. 안경이 통역에서 이기는 지점은 그것 하나라,
 * 여기서는 그것만 잘하게 만듭니다.
 *
 *   탭      상대 말을 듣습니다. 옮긴 말이 렌즈에 뜨고, 소리는 내지 않습니다
 *   길게    내가 말합니다. 옮긴 말이 소리로 나갑니다
 *   쓸기    상대 말을 바꿉니다
 *
 * 누가 말할 차례인지는 사람이 정합니다. 소리로 가르려 해 봐야 시끄러운 자리에서는
 * 틀리고, 틀리면 대화가 엉킵니다.
 *
 * 옮기는 일은 보고 묻기와 **같은 모델**이 합니다. 설정 QR 도 같은 것입니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { NEED_SETUP, IDLE, HEARING, TURNING }

    private companion object { const val ASK_MIC = 101 }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var vault: Vault
    private var scan: Scan? = null
    private var hear: Hear? = null
    private var turn: Turn? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var stage = Stage.NEED_SETUP
    private var conf: Setup.Conf? = null
    private var log: List<Talk.Said> = emptyList()
    private var mine = "ko"
    private var theirs = "en"
    private var who = Talk.Who.THEM
    private var partial = ""
    private var note = ""
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.talk)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot)

        vault = Vault(this)
        conf = vault.load()
        hear = Hear(this)
        val sp = getSharedPreferences("glim-talk", Context.MODE_PRIVATE)
        mine = sp.getString("mine", "ko").orEmpty()
        theirs = sp.getString("theirs", "en").orEmpty()

        tts = TextToSpeech(this) { s -> if (s == TextToSpeech.SUCCESS) ttsReady = true }

        stage = if (conf == null) Stage.NEED_SETUP else Stage.IDLE
        if (conf == null) startScan()
        draw()
    }

    override fun onDestroy() {
        scan?.stop(); hear?.stop(); turn?.cancel()
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun startScan() {
        scan = Scan(this, this).also {
            it.start(
                found = { c -> vault.save(c); conf = c; stage = Stage.IDLE; draw() },
                bad = { why -> note = why; draw() },
            )
        }
    }

    private fun remember() {
        getSharedPreferences("glim-talk", Context.MODE_PRIVATE).edit()
            .putString("mine", mine).putString("theirs", theirs).apply()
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
            Keys.Act.NEXT -> { swap(); return true }
            Keys.Act.BACK -> { back(); return true }
            else -> {}
        }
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
            Stage.NEED_SETUP -> {}
            Stage.IDLE -> listen(Talk.Who.THEM)
            Stage.HEARING -> { hear?.stop(); stage = Stage.IDLE; partial = ""; draw() }
            Stage.TURNING -> {}
        }
    }

    private fun hold() {
        when (stage) {
            Stage.IDLE -> listen(Talk.Who.ME)
            Stage.HEARING -> { hear?.stop(); stage = Stage.IDLE; partial = ""; draw() }
            Stage.NEED_SETUP -> { learning = true; draw() }
            Stage.TURNING -> {}
        }
    }

    /** 상대 말을 바꿉니다. 내 말은 거의 안 바뀌므로 돌리는 것은 상대 쪽만 둡니다. */
    private fun swap() {
        if (stage != Stage.IDLE) return
        theirs = Talk.nextTongue(theirs)
        if (theirs == mine) theirs = Talk.nextTongue(theirs)
        remember()
        draw()
    }

    private fun back() {
        if (stage == Stage.HEARING) { hear?.stop(); stage = Stage.IDLE; partial = ""; draw(); return }
        if (log.isNotEmpty()) { log = emptyList(); note = ""; draw(); return }
        finish()
    }

    // ---- 듣고 옮기기 ----

    private fun micOk(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun listen(speaker: Talk.Who) {
        val h = hear ?: return
        if (!h.available) { note = "이 안경에는 받아 적기가 없습니다"; draw(); return }
        if (!micOk()) {
            try {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
            } catch (e: Exception) {}
            return
        }
        who = speaker
        partial = ""; note = ""
        stage = Stage.HEARING
        draw()
        val from = if (speaker == Talk.Who.ME) Talk.tongue(mine) else Talk.tongue(theirs)
        h.start(from.speech, object : Hear.Ears {
            override fun hearing(said: String) { ui.post { partial = said; draw() } }
            override fun heard(said: String) { ui.post { onHeard(said, speaker) } }
            override fun failed(reason: String) {
                ui.post { note = reason; stage = Stage.IDLE; partial = ""; draw() }
            }
        })
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == ASK_MIC && res.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen(who)
    }

    private fun onHeard(said: String, speaker: Talk.Who) {
        partial = ""
        val t = said.trim()
        if (t.isEmpty()) { stage = Stage.IDLE; note = "아무 말도 못 들었습니다"; draw(); return }
        val c = conf
        if (c == null) { stage = Stage.NEED_SETUP; draw(); return }

        log = Talk.put(log, Talk.Said(speaker, t, "", System.currentTimeMillis()))
        stage = Stage.TURNING
        draw()

        val from = if (speaker == Talk.Who.ME) Talk.tongue(mine) else Talk.tongue(theirs)
        val to = if (speaker == Talk.Who.ME) Talk.tongue(theirs) else Talk.tongue(mine)
        turn?.cancel()
        val tn = Turn(c)
        turn = tn
        tn.go(t, from, to, object : Turn.Watcher {
            override fun piece(whole: String) { log = Talk.turn(log, whole); draw() }
            override fun done(whole: String) {
                log = Talk.turn(log, whole)
                stage = Stage.IDLE
                // 내가 한 말만 소리로 내보냅니다. 상대 말까지 읽으면 대화가 두 배로 길어집니다.
                if (speaker == Talk.Who.ME) speak(whole, to)
                draw()
            }
            override fun failed(reason: String) {
                note = reason; stage = Stage.IDLE; draw()
            }
        })
    }

    private fun speak(text: String, tongue: Talk.Tongue) {
        if (!ttsReady) return
        try {
            tts?.language = Locale.forLanguageTag(tongue.speech)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "glim-talk")
        } catch (e: Exception) {}
    }

    // ---- 렌즈 그리기 ----

    private fun draw() {
        val hot = learning || stage == Stage.HEARING || note.isNotEmpty()
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vBody.text = (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(6).map { "${it.key} × ${it.value}" }).joinToString("\n")
            vFoot.text = "뒤로 가기로 나감"
            return
        }

        when (stage) {
            Stage.NEED_SETUP -> {
                vHead.text = "◆ 라이브 통역"
                vBody.text = "설정 QR 을 보여 주세요.\n보고 묻기와 같은 QR 입니다.\n이미 넣었다면 그걸 한 번 더 보여 주면 됩니다."
                vFoot.text = note.ifEmpty { "휴대폰으로 glim.oddunit.co.kr/setup 에서 만듭니다" }
            }
            Stage.HEARING -> {
                val from = if (who == Talk.Who.ME) Talk.tongue(mine) else Talk.tongue(theirs)
                vHead.text = "▲ ${from.name} 듣는 중"
                vBody.text = if (partial.isBlank())
                    (if (who == Talk.Who.ME) "말씀하세요. 옮겨서 소리로 내보냅니다." else "상대가 말하기를 기다립니다.")
                else Talk.wrap(partial).takeLast(Talk.LINES).joinToString("\n")
                vFoot.text = "탭: 멈춤"
            }
            Stage.IDLE, Stage.TURNING -> {
                vHead.text = "◆ ${Talk.tongue(mine).name} ↔ ${Talk.tongue(theirs).name}"
                vBody.text = if (log.isEmpty())
                    "탭하면 상대 말을 듣습니다.\n두 번 톡 하면 내가 말합니다.\n쓸기로 상대 말을 바꿉니다."
                else Talk.view(log).joinToString("\n")
                vFoot.text = when {
                    note.isNotEmpty() -> note
                    stage == Stage.TURNING -> "옮기는 중…"
                    else -> Talk.foot(mine, theirs, false, who)
                }
            }
        }
    }
}
