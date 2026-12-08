package com.glim.cue

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * 프롬프터 — 말하는 속도에 맞춰 올라가는 대본.
 *
 * 기존 프롬프터는 속도를 미리 정해 놓고 글을 밀어 올립니다. 그러면 쓰는 사람이 글을
 * 쫓아가거나 글을 기다리게 되고, 무대에서 한 번 어긋나면 되돌릴 수가 없습니다.
 *
 * 여기서는 거꾸로입니다. 말한 낱말을 받아 적어 대본의 어디쯤인지 찾고, 거기에 맞춰
 * 글을 올립니다. 말을 멈추면 글도 멈춥니다. 한 문단을 건너뛰면 글도 건너뜁니다.
 * 안경에는 마이크가 다섯 개 있고 입 바로 앞에 있어, 이게 됩니다.
 *
 * 받아 적기가 없는 기기에서는 탭으로 한 줄씩 넘깁니다. 그래도 쓸 수는 있습니다.
 *
 * 대본은 안경 조작(Glim Pad)이 휴대폰에서 넣어 줍니다. 길어도 됩니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { ASK, RUN, PAUSED, DONE }

    private companion object { const val ASK_MIC = 91 }

    private val ui = Handler(Looper.getMainLooper())
    private var hear: Hear? = null

    private var stage = Stage.ASK
    private var script = ""
    private var words: List<String> = emptyList()
    private var lines: List<Cue.Line> = emptyList()
    private var at = 0
    private var typing = ""
    private var note = ""
    private var listening = false
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vFoot: TextView
    private lateinit var vScript: EditText
    private lateinit var box: LinearLayout
    private val rows = ArrayList<TextView>()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.cue)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vFoot = findViewById(R.id.foot)
        vScript = findViewById(R.id.script); box = findViewById(R.id.box)
        for (i in 0 until box.childCount) (box.getChildAt(i) as? TextView)?.let { rows.add(it) }

        // 안경에는 키보드가 없습니다. 이 칸은 안경 조작이 글을 넣어 주는 자리라,
        // 소프트 키보드를 띄우지 않고 초점만 쥐고 있습니다.
        vScript.showSoftInputOnFocus = false
        vScript.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                typing = s?.toString().orEmpty()
                if (stage == Stage.ASK) draw()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        vScript.setOnEditorActionListener { _, _, _ -> begin(typing); true }

        hear = Hear(this)
        draw()
    }

    override fun onDestroy() {
        hear?.stop()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 대본 받기 ----

    private fun begin(text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        script = t
        words = Cue.words(t)
        lines = Cue.lines(t)
        at = 0
        note = ""
        stage = Stage.RUN
        listen()
        draw()
    }

    // ---- 말소리 따라가기 ----

    private fun micOk(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun listen() {
        val h = hear ?: return
        if (!h.available) { note = "받아 적기가 없어 탭으로 넘깁니다"; return }
        if (!micOk()) {
            try {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
            } catch (e: Exception) {}
            return
        }
        listening = true
        h.start(object : Hear.Ears {
            override fun hearing(said: String) { ui.post { onSaid(said) } }
            override fun heard(said: String) {
                ui.post {
                    onSaid(said)
                    // 한 마디가 끝나면 받아 적기가 멈춥니다. 발표는 이어지므로 바로 다시 켭니다.
                    if (stage == Stage.RUN) listen()
                }
            }
            override fun failed(reason: String) {
                ui.post {
                    listening = false
                    // 조용하면 멈춥니다. 잘못된 게 아니라 다시 켜면 됩니다.
                    if (stage == Stage.RUN) ui.postDelayed({ if (stage == Stage.RUN) listen() }, 400)
                    else { note = reason; draw() }
                }
            }
        })
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == ASK_MIC) {
            if (micOk()) listen()
            else { note = "마이크 없이 탭으로 넘깁니다"; draw() }
        }
    }

    private fun onSaid(said: String) {
        if (stage != Stage.RUN) return
        val moved = Cue.locate(words, Cue.tail(said), at)
        if (moved == at) return
        at = moved
        if (Cue.done(words, at)) { stage = Stage.DONE; hear?.stop(); listening = false }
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
            Keys.Act.NEXT -> { step(1); return true }
            Keys.Act.BACK -> { step(-1); return true }
            else -> {}
        }
        if (code == KeyEvent.KEYCODE_BACK && stage != Stage.ASK) { home(); return true }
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
            Stage.ASK -> begin(typing)
            // 받아 적기가 없거나 빗나갈 때 손으로 한 줄 넘깁니다.
            Stage.RUN -> step(1)
            Stage.PAUSED -> { stage = Stage.RUN; listen(); draw() }
            Stage.DONE -> home()
        }
    }

    /** 한 줄 앞뒤로. 말이 꼬였을 때 손으로 되짚는 길입니다. */
    private fun step(dir: Int) {
        if (stage != Stage.RUN && stage != Stage.PAUSED) return
        val cur = Cue.lineOf(lines, at)
        val go = (cur + dir).coerceIn(0, maxOf(0, lines.size - 1))
        at = if (dir > 0) lines[go].to.coerceAtMost(words.size) else lines[go].from
        if (Cue.done(words, at)) { stage = Stage.DONE; hear?.stop(); listening = false }
        draw()
    }

    private fun hold() {
        when (stage) {
            Stage.ASK -> { learning = true; draw() }
            // 발표 중에 질문을 받을 때. 멈추면 받아 적기도 끕니다.
            Stage.RUN -> { stage = Stage.PAUSED; hear?.stop(); listening = false; draw() }
            Stage.PAUSED -> { stage = Stage.RUN; listen(); draw() }
            Stage.DONE -> home()
        }
    }

    private fun home() {
        hear?.stop()
        listening = false
        stage = Stage.ASK
        at = 0; note = ""
        vScript.requestFocus()
        draw()
    }

    // ---- 렌즈 그리기 ----

    private fun draw() {
        vScript.visibility = if (stage == Stage.ASK) View.VISIBLE else View.GONE
        box.visibility = if (stage == Stage.ASK || learning) View.GONE else View.VISIBLE
        if (stage == Stage.ASK && !vScript.hasFocus()) vScript.requestFocus()

        val hot = learning || stage == Stage.PAUSED
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vFoot.text = "뒤로 가기로 나감"
            showRows(
                (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(5).map { "${it.key} × ${it.value}" }),
                -1,
            )
            box.visibility = View.VISIBLE
            return
        }

        when (stage) {
            Stage.ASK -> {
                vHead.text = "◆ 프롬프터"
                vFoot.text = if (typing.isBlank())
                    "휴대폰의 안경 조작에서 대본을 보내세요"
                else "엔터로 시작 · ${Cue.words(typing).size} 낱말"
            }
            Stage.RUN, Stage.PAUSED -> {
                val (shown, cur) = Cue.view(lines, at)
                showRows(shown.map { it.text }, cur)
                vHead.text = if (stage == Stage.PAUSED) "▲ 멈춤" else
                    "◆ " + (if (listening) "듣는 중" else "탭으로 넘기기")
                vFoot.text = buildString {
                    append("${Cue.percent(words, at)}%")
                    append(" · 남은 ${Cue.clock(Cue.secondsLeft(words, at))}")
                    if (note.isNotEmpty()) append(" · $note")
                    else if (stage == Stage.PAUSED) append(" · 탭: 이어서")
                    else append(" · 길게: 멈춤")
                }
            }
            Stage.DONE -> {
                showRows(listOf("", "대본을 다 읽었습니다.", ""), -1)
                vHead.text = "◆ 프롬프터"
                vFoot.text = "탭: 처음으로"
            }
        }
    }

    /** 읽는 줄만 밝고 굵게, 나머지는 가라앉힙니다. 눈이 한 줄에 머물게 하려는 것입니다. */
    private fun showRows(texts: List<String>, cur: Int) {
        for ((i, row) in rows.withIndex()) {
            val t = texts.getOrNull(i)
            row.text = t.orEmpty()
            val on = i == cur
            row.setTextColor(ContextCompat.getColor(this, if (on) R.color.lens else R.color.lens_dim))
            row.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            row.textSize = if (on) 19f else 15f
        }
    }
}
