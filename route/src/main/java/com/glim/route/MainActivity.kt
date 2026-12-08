package com.glim.route

import com.glim.kit.Geo
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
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
import java.util.Locale

/**
 * 길 안내 — 다음 한 가지만 크게.
 *
 * 기존 안경 길 안내는 휴대폰 지도를 그대로 렌즈에 옮깁니다. 시야 25도에 폭 480, 초록 한
 * 색인 화면에서 지도는 읽히지 않습니다. 길 이름도 안 보이고, 내가 어느 점인지도 모릅니다.
 *
 * 여기서는 지도를 아예 그리지 않습니다. 다음 회전 하나, 거기까지 몇 미터인지, 그리고
 * **땅에 박힌 화살표** 하나. 화살표는 나침반을 읽어 실제 방위를 가리키므로, 골목이
 * 여럿인 자리에서 어느 골목인지 손가락으로 짚어 주는 것과 같습니다. 그 골목을 정면으로
 * 보면 화살표가 위를 향하고 속이 찹니다.
 *
 * 목적지는 안경 조작(Glim Pad)이 휴대폰에서 넣어 줍니다. 좌표를 그대로 넣어도 됩니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { ASK, FINDING, GO, OFF, DONE, FAILED }

    private companion object {
        const val ASK_WHERE = 51
        /** 화면을 다시 그리는 가장 짧은 사이(ms). 고개를 돌릴 때마다 다 그리면 배터리가 녹습니다. */
        const val REDRAW_MS = 90L
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var where: Where
    private var fetch: Fetch? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var stage = Stage.ASK
    private var trip: Route.Trip? = null
    private var guide = Guide.State()
    private var heading: Double? = null
    private var shown: Double? = null
    private var typing = ""
    private var reason = ""
    private var lastDraw = 0L
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vFar: TextView
    private lateinit var vWhat: TextView
    private lateinit var vStreet: TextView
    private lateinit var vFoot: TextView
    private lateinit var vDest: EditText
    private lateinit var dial: Dial

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.nav)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vFar = findViewById(R.id.far)
        vWhat = findViewById(R.id.what); vStreet = findViewById(R.id.street)
        vFoot = findViewById(R.id.foot); vDest = findViewById(R.id.dest)
        dial = findViewById(R.id.dial)

        where = Where(this)

        // 안경에는 키보드가 없습니다. 이 칸은 안경 조작이 글을 넣어 주는 자리라,
        // 소프트 키보드를 띄우지 않고 초점만 쥐고 있습니다.
        vDest.showSoftInputOnFocus = false
        vDest.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                typing = s?.toString().orEmpty()
                if (stage == Stage.ASK) draw()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        vDest.setOnEditorActionListener { _, _, _ -> go(typing); true }

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                try { tts?.language = Locale.KOREAN } catch (e: Exception) {}
                ttsReady = true
            }
        }

        askWhere()
        draw()
    }

    override fun onDestroy() {
        where.stop()
        fetch?.cancel()
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 권한과 센서 ----

    private fun granted(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun askWhere() {
        if (granted()) { listen(); return }
        try {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                ASK_WHERE,
            )
        } catch (e: Exception) {}
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req != ASK_WHERE) return
        // 권한을 주지 않아도 휴대폰의 자리를 빌려 쓸 수 있습니다. 늘 듣기 시작합니다.
        listen()
    }

    private fun listen() {
        where.start(object : Where.Watcher {
            override fun moved(fix: Guide.Fix) { ui.post { onMove(fix) } }
            override fun looked(deg: Double) { ui.post { onLook(deg) } }
            override fun lost(why: String) { ui.post { reason = why; draw() } }
        })
        draw()
    }

    // ---- 들어오는 것들 ----

    private fun onMove(fix: Guide.Fix) {
        val t = trip ?: return
        guide = Guide.onFix(t, guide, fix)
        stage = when (guide.stage) {
            Guide.Stage.ARRIVED -> Stage.DONE
            Guide.Stage.OFF -> Stage.OFF
            Guide.Stage.GO -> Stage.GO
            Guide.Stage.WAITING -> stage
        }
        Say.due(t, guide)?.let { guide = it.state; speak(it.text) }
        // 길을 벗어났으면 한 번만 다시 받아 옵니다.
        if (stage == Stage.OFF && guide.streak == Guide.OFF_STREAK) reroute(fix.at)
        draw(force = true)
    }

    private fun onLook(deg: Double) {
        heading = deg
        // 고개는 쉴 새 없이 움직입니다. 그릴 때마다 다 그리지 않고 사이를 둡니다.
        val now = System.currentTimeMillis()
        if (now - lastDraw < REDRAW_MS) return
        draw()
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        try {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "glim")
        } catch (e: Exception) {}
    }

    // ---- 길 받기 ----

    private fun go(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val from = where.last()
        if (from == null) {
            stage = Stage.FAILED
            reason = where.say()
            draw(); return
        }
        stage = Stage.FINDING; reason = q; draw()
        fetch?.cancel()
        val f = Fetch(Setup.Conf())
        fetch = f
        f.go(from, q, object : Fetch.Watcher {
            override fun got(t: Route.Trip) {
                ui.post {
                    trip = t
                    guide = Guide.State()
                    stage = Stage.GO
                    speak("${t.dest} 까지 ${Geo.say(t.meters)} 입니다")
                    draw(force = true)
                }
            }
            override fun failed(why: String) {
                ui.post { stage = Stage.FAILED; reason = why; draw() }
            }
        })
    }

    /** 벗어났을 때 지금 자리에서 다시 받아 옵니다. 목적지는 그대로입니다. */
    private fun reroute(from: Geo.At) {
        val dest = trip?.dest ?: return
        val last = trip?.steps?.lastOrNull()?.at ?: return
        val f = Fetch(Setup.Conf())
        fetch?.cancel()
        fetch = f
        f.go(from, "${last.lat},${last.lon}", object : Fetch.Watcher {
            override fun got(t: Route.Trip) {
                ui.post {
                    trip = t.copy(dest = dest)
                    guide = Guide.State()
                    stage = Stage.GO
                    speak("길을 다시 찾았습니다")
                    draw(force = true)
                }
            }
            override fun failed(why: String) { /* 그냥 벗어난 화면을 둡니다 */ }
        })
    }

    private fun home() {
        fetch?.cancel()
        trip = null; guide = Guide.State(); stage = Stage.ASK; reason = ""
        vDest.setText("")
        vDest.requestFocus()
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
            Keys.Act.NEXT -> { return true }
            Keys.Act.BACK -> { back(); return true }
            else -> {}
        }
        if (code == KeyEvent.KEYCODE_BACK) { if (stage != Stage.ASK) { home(); return true } }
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
            Stage.ASK -> go(typing)
            Stage.FAILED -> home()
            Stage.DONE -> home()
            // 걷는 중에 탭하면 지금 할 일을 다시 말해 줍니다. 못 들었을 때 씁니다.
            Stage.GO, Stage.OFF -> repeatNow()
            Stage.FINDING -> {}
        }
    }

    private fun hold() {
        if (stage == Stage.ASK) { learning = true; draw() }
    }

    private fun back() {
        if (stage != Stage.ASK) home()
    }

    private fun repeatNow() {
        val t = trip ?: return
        val s = Guide.stepOf(t, guide) ?: return
        speak(Say.speech(s, guide.toTurn, Guide.nextOf(t, guide)))
    }

    // ---- 렌즈 그리기 ----

    private fun draw(force: Boolean = false) {
        lastDraw = System.currentTimeMillis()
        vDest.visibility = if (stage == Stage.ASK) View.VISIBLE else View.GONE
        if (stage == Stage.ASK && !vDest.hasFocus()) vDest.requestFocus()

        val hot = stage == Stage.FAILED || stage == Stage.OFF || learning
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vFar.text = ""
            vWhat.text = "무엇이든 눌러 보세요"
            vStreet.text = (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(5).map { "${it.key} × ${it.value}" }).joinToString("\n")
            vFoot.text = "뒤로 가기로 나감"
            dial.visibility = View.GONE
            return
        }
        dial.visibility = if (stage == Stage.GO || stage == Stage.OFF) View.VISIBLE else View.GONE

        when (stage) {
            Stage.ASK -> {
                vHead.text = "◆ 길 안내"
                vFar.text = ""
                vWhat.text = if (typing.isBlank()) "어디로 갈까요" else "엔터로 출발"
                vStreet.text = if (typing.isBlank())
                    "휴대폰의 안경 조작에서 목적지를 보내세요.\n좌표도 됩니다: 37.5745,126.9590"
                else ""
                vFoot.text = if (where.last() == null) where.say() else where.say() + " · 길게: 입력 배우기"
            }
            Stage.FINDING -> {
                vHead.text = "◆ 길 안내"
                vFar.text = ""
                vWhat.text = "길을 찾는 중…"
                vStreet.text = reason
                vFoot.text = "걷는 길로 찾습니다"
            }
            Stage.GO, Stage.OFF -> drawGo()
            Stage.DONE -> {
                vHead.text = "◆ 길 안내"
                vFar.text = "도착"
                vWhat.text = trip?.dest.orEmpty()
                vStreet.text = ""
                vFoot.text = "탭: 처음으로"
            }
            Stage.FAILED -> {
                vHead.text = "▲ 길 안내"
                vFar.text = ""
                vWhat.text = "길을 찾지 못했습니다"
                vStreet.text = reason
                vFoot.text = "탭: 처음으로"
            }
        }
    }

    private fun drawGo() {
        val t = trip ?: return
        val s = Guide.stepOf(t, guide) ?: return

        // 화살표를 땅에 박습니다. 보는 쪽을 아직 모르면 할 일만 보고 눕힙니다.
        val rel = Arrow.lock(guide.aim, heading)
        if (rel != null) {
            shown = Arrow.blend(shown, rel)
            dial.turn = shown
            dial.locked = Arrow.ahead(shown)
        } else {
            dial.turn = null
            dial.plain = s.turn
            dial.locked = false
        }

        vHead.text = "◆ " + t.dest + (if (stage == Stage.OFF) " · 경로 벗어남" else "")
        vFar.text = if (s.turn == Route.Turn.ARRIVE && guide.toTurn < 30) "도착" else Geo.say(guide.toTurn)
        vWhat.text = Say.verb(s.turn) + (if (s.exit > 0) " ${s.exit}번째 출구" else "")
        vStreet.text = buildString {
            if (s.name.isNotBlank()) append(s.name)
            val next = Guide.nextOf(t, guide)
            if (next != null && Route.isTurn(next.turn)) {
                if (isNotEmpty()) append(" · ")
                append("그다음 ${Say.verb(next.turn)}")
            }
        }
        vFoot.text = buildString {
            append("남은 ${Geo.say(guide.toEnd)}")
            if (rel != null) append(" · ${Arrow.where(shown)}")
            // 방위는 걸으면 맞춰집니다. 그 전에는 화살표를 길 기준으로만 보여 줍니다.
            else append(" · 조금 걸으면 화살표가 땅에 붙습니다")
            if (stage == Stage.OFF) append(" · 다시 찾는 중")
        }
    }
}
