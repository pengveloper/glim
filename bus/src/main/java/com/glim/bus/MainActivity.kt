package com.glim.bus

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.glim.kit.Fix
import com.glim.kit.Spot

/**
 * 버스 — 둘레 정류소와 실시간 도착.
 *
 * 해외 안경 커뮤니티에도 대중교통 안내가 있지만 구글 지도를 쓰기 때문에 한국에서는
 * 거의 쓸모가 없습니다. 한국 버스 도착 정보는 공개 API 로 열려 있는데 아무도 안경에
 * 붙이지 않았습니다.
 *
 * 정류소에 서서 휴대폰을 꺼내 앱을 열고 정류소를 찾는 그 삼십 초 — 안경이 없애려던
 * 것이 바로 그겁니다. 여기서는 앱을 켜면 둘레 정류소가 가까운 것부터 떠 있고, 탭 한
 * 번이면 도착 시각입니다.
 *
 *   탭      고른 정류소의 도착 시각
 *   쓸기    다음 정류소 · 다음 노선
 *   길게    지금 쪽을 다시 받기
 *   뒤로    정류소 목록으로
 *
 * 받아 온 것은 어디에도 적지 않습니다. 버스 도착 시각은 삼십 초 뒤면 거짓이 됩니다.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { NEED_SETUP, FINDING, STOPS, TIMES, FAILED }

    private companion object {
        const val ASK_WHERE = 111
        /** 도착 시각을 이 사이로 다시 받습니다(ms). 버스는 금방 움직입니다. */
        const val REFRESH_MS = 20_000L
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private var scan: Scan? = null
    private lateinit var spot: Spot
    private var waiting = false
    private var feed: Feed? = null

    private var stage = Stage.NEED_SETUP
    private var conf: Setup.Conf? = null
    private var stops: List<Bus.Stop> = emptyList()
    private var stopAt = 0
    private var lines: List<Bus.Line> = emptyList()
    private var lineAt = 0
    private var reason = ""
    /** 자리가 어디서 왔는지. 휴대폰에서 빌렸는지, 묵은 것인지 보여 줍니다. */
    private var from = ""
    private var loading = false
    private var learning = false
    private val learn = LinkedHashMap<String, Int>()

    private lateinit var vHead: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView

    private val again = object : Runnable {
        override fun run() {
            if (stage == Stage.TIMES) load()
            ui.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.bus)
        com.glim.kit.HudWrap.attach(this)

        vHead = findViewById(R.id.head); vTitle = findViewById(R.id.title)
        vBody = findViewById(R.id.body); vFoot = findViewById(R.id.foot)

        store = Store(this)
        spot = Spot(this)
        conf = store.load()
        if (conf == null) { stage = Stage.NEED_SETUP; startScan() } else askWhere()
        draw()
    }

    override fun onDestroy() {
        scan?.stop(); feed?.cancel(); spot.stop()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** 설정 QR 은 버스 전용입니다 — 공개 API 열쇠라 모델 설정과 섞지 않습니다. */
    private fun startScan() {
        scan = Scan(this, this).also {
            it.start(
                found = { raw ->
                    when (val r = Setup.parse(raw)) {
                        is Setup.Result.Ok -> { store.save(r.conf); conf = r.conf; scan?.stop(); askWhere() }
                        is Setup.Result.Bad -> { reason = r.reason; draw() }
                    }
                },
                bad = { why -> reason = why; draw() },
            )
        }
    }

    // ---- 내 자리 ----

    private fun granted(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun askWhere() {
        if (granted()) { findStops(); return }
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
        // 권한을 주지 않아도 휴대폰의 자리를 빌려 쓸 수 있습니다.
        findStops()
    }

    /**
     * 지금 자리. 이 안경에는 GPS 가 없어서 안경 자체 → 휴대폰(HUD 커넥터) 차례로 묻습니다.
     * 정류소는 몇십 미터 차이로 안 바뀌어서 조금 묵은 자리도 씁니다. 다만 오래전에 알던
     * 곳은 쓰지 않습니다 — 엉뚱한 동네의 정류소를 보여 주느니 못 찾았다고 하는 편이 낫습니다.
     */
    private fun here(): Fix? = spot.now()?.takeIf { it.from != Fix.From.SAVED }

    private fun findStops() {
        val c = conf ?: return
        // 자리를 듣기 시작합니다. 휴대폰은 묻는 동안에만 GPS 를 켭니다.
        if (!waiting) { waiting = true; spot.start { f -> if (stage == Stage.FAILED && stops.isEmpty() && f.from != Fix.From.SAVED) findStops() } }
        val at = here()
        if (at == null) {
            stage = Stage.FAILED
            reason = spot.why()
            draw(); return
        }
        from = at.say(System.currentTimeMillis())
        stage = Stage.FINDING; loading = true; reason = ""; draw()
        feed?.cancel()
        val f = Feed(c)
        feed = f
        f.near(at.at.lat, at.at.lon, object : Feed.Stops {
            override fun got(got: List<Bus.Stop>) {
                loading = false; stops = got; stopAt = 0; stage = Stage.STOPS; draw()
            }
            override fun failed(why: String) {
                loading = false; stage = Stage.FAILED; reason = why; draw()
            }
        })
    }

    private fun load() {
        val c = conf ?: return
        val stop = stops.getOrNull(stopAt) ?: return
        loading = true
        if (stage != Stage.TIMES) { lines = emptyList(); lineAt = 0 }
        draw()
        feed?.cancel()
        val f = Feed(c)
        feed = f
        f.times(stop, object : Feed.Times {
            override fun got(got: List<Bus.Line>) {
                loading = false
                lines = got
                if (lineAt >= lines.size) lineAt = 0
                stage = Stage.TIMES
                reason = ""
                draw()
                ui.removeCallbacks(again)
                ui.postDelayed(again, REFRESH_MS)
            }
            override fun failed(why: String) {
                loading = false
                // 이미 보여 주던 것이 있으면 지우지 않습니다. 한 번 못 받았다고
                // 화면이 비면 버스를 놓칩니다.
                if (lines.isEmpty()) { stage = Stage.FAILED; reason = why } else reason = why
                draw()
            }
        })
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
            Stage.STOPS -> load()
            Stage.FAILED -> if (conf == null) startScan() else findStops()
            Stage.TIMES -> load()
            else -> {}
        }
    }

    private fun next() {
        when (stage) {
            Stage.STOPS -> { if (stops.isNotEmpty()) { stopAt = (stopAt + 1) % stops.size; draw() } }
            Stage.TIMES -> { if (lines.isNotEmpty()) { lineAt = (lineAt + 1) % lines.size; draw() } }
            else -> {}
        }
    }

    private fun back() {
        when (stage) {
            Stage.TIMES -> { ui.removeCallbacks(again); stage = Stage.STOPS; draw() }
            Stage.STOPS -> finish()
            Stage.FAILED -> { if (stops.isNotEmpty()) { stage = Stage.STOPS; draw() } else finish() }
            else -> finish()
        }
    }

    private fun hold() {
        when (stage) {
            Stage.STOPS -> findStops()
            Stage.TIMES -> load()
            Stage.NEED_SETUP -> { learning = true; draw() }
            else -> {}
        }
    }

    // ---- 렌즈 그리기 ----

    private fun draw() {
        val hot = learning || stage == Stage.FAILED || (reason.isNotEmpty() && stage == Stage.TIMES)
        vHead.setTextColor(ContextCompat.getColor(this, if (hot) R.color.lens_hot else R.color.lens_dim))

        if (learning) {
            vHead.text = "▲ 입력 배우기"
            vTitle.text = "무엇이든 눌러 보세요"
            vBody.text = (if (learn.isEmpty()) listOf("아직 받은 입력이 없습니다.")
                else learn.entries.reversed().take(5).map { "${it.key} × ${it.value}" }).joinToString("\n")
            vFoot.text = "뒤로 가기로 나감"
            return
        }

        when (stage) {
            Stage.NEED_SETUP -> {
                vHead.text = "◆ 버스"
                vTitle.text = "설정 QR 을 보여 주세요"
                vBody.text = "버스 도착 정보는 공개 API 라 열쇠가 하나 있어야 합니다.\n" +
                    "data.go.kr 에서 받아 glim.oddunit.co.kr/setup/bus.html 에서 QR 을 만드세요."
                vFoot.text = reason.ifEmpty { "모델 설정 QR 과는 다른 것입니다" }
            }
            Stage.FINDING -> {
                vHead.text = "◆ 버스"
                vTitle.text = "둘레 정류소를 찾는 중…"
                vBody.text = "${Bus.NEAR}m 안을 봅니다.\n자리: $from"
                vFoot.text = conf?.label().orEmpty()
            }
            Stage.STOPS -> {
                vHead.text = "◆ 둘레 정류소 ${stops.size}곳"
                vTitle.text = "탭: 도착 시각 · 쓸기: 다음"
                vBody.text = Bus.stopPage(stops, stopAt).joinToString("\n")
                val s = stops.getOrNull(stopAt)
                vFoot.text = buildString {
                    if (s != null && s.ars.isNotBlank()) append(s.ars).append(" · ")
                    append(conf?.label().orEmpty())
                    if (from.isNotEmpty()) append(" · ").append(from)
                }
            }
            Stage.TIMES -> {
                val s = stops.getOrNull(stopAt)
                vHead.text = "◆ " + Bus.clip(s?.name.orEmpty(), 22) +
                    (if (s != null && s.ars.isNotBlank()) "  ${s.ars}" else "")
                vTitle.text = if (loading) "받는 중…" else "오는 버스 ${lines.size}개"
                vBody.text = Bus.page(lines, lineAt).joinToString("\n")
                vFoot.text = when {
                    reason.isNotEmpty() -> reason
                    else -> Bus.foot(lines.getOrNull(lineAt)).ifBlank { "탭: 새로 받기" }
                }
            }
            Stage.FAILED -> {
                vHead.text = "▲ 버스"
                vTitle.text = "받지 못했습니다"
                vBody.text = reason
                vFoot.text = "탭: 다시"
            }
        }
    }
}

/** 열쇠를 안경 안 금고에 둡니다. 공개 API 열쇠라도 남이 쓰면 내 몫이 깎입니다. */
class Store(private val ctx: Context) {

    private val sp by lazy {
        try {
            val key = androidx.security.crypto.MasterKeys.getOrCreate(
                androidx.security.crypto.MasterKeys.AES256_GCM_SPEC)
            androidx.security.crypto.EncryptedSharedPreferences.create(
                "glim-bus", key, ctx,
                androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Throwable) {
            ctx.getSharedPreferences("glim-bus-plain", Context.MODE_PRIVATE)
        }
    }

    fun load(): Setup.Conf? {
        val key = sp.getString("key", null)?.takeIf { it.isNotBlank() } ?: return null
        val where = if (sp.getString("where", "seoul") == "tago") Setup.Where.TAGO else Setup.Where.SEOUL
        return Setup.Conf(key, where, sp.getString("city", "").orEmpty())
    }

    fun save(c: Setup.Conf) {
        sp.edit()
            .putString("key", c.key)
            .putString("where", if (c.where == Setup.Where.TAGO) "tago" else "seoul")
            .putString("city", c.city)
            .apply()
    }
}
