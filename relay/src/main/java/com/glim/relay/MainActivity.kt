package com.glim.relay

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * 휴대폰 쪽 화면 — 한 장뿐입니다.
 *
 * 이 앱이 하는 일은 알림을 안경에 넘기는 것뿐이라, 볼 것도 그만큼만 둡니다.
 * 짝지었는지, 알림을 읽을 수 있는지, 지금 안경에 닿는지. 설정 화면도 목록도 없습니다 —
 * 어떤 알림을 띄울지는 **안경에서** 고릅니다. 걸으면서 고치는 쪽이 훨씬 빠릅니다.
 */
class MainActivity : AppCompatActivity() {

    private companion object { const val ASK_CAM = 71; const val ASK_LOC = 72; const val ASK_ACT = 73 }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var peer: Peer
    private var scan: Scan? = null

    private lateinit var vState: TextView
    private lateinit var vWhere: TextView
    private lateinit var vHow: TextView
    private lateinit var bPair: Button
    private lateinit var bAccess: Button
    private lateinit var bForget: Button
    private lateinit var bLoc: Button
    private lateinit var bAct: Button
    private lateinit var bDirect: Button
    private lateinit var vAct: TextView
    private lateinit var vLoc: TextView

    private val tick = object : Runnable {
        override fun run() { paint(); ui.postDelayed(this, 2000) }
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.relay)
        peer = Peer(this)

        vState = findViewById(R.id.state); vWhere = findViewById(R.id.where)
        vHow = findViewById(R.id.how)
        bPair = findViewById(R.id.pair); bAccess = findViewById(R.id.access)
        bForget = findViewById(R.id.forget)
        bLoc = findViewById(R.id.loc); vLoc = findViewById(R.id.locState)
        bAct = findViewById(R.id.act); bDirect = findViewById(R.id.direct); vAct = findViewById(R.id.actState)
        // 소리 번역 화면으로 가는 단추(화면 배치 파일을 건드리지 않고 덧붙입니다).
        (vHow.parent as? android.widget.LinearLayout)?.addView(Button(this).apply {
            text = "휴대폰 소리 → 안경 자막"
            setOnClickListener { startActivity(Intent(this@MainActivity, Hear::class.java)) }
        })

        bPair.setOnClickListener { startScan() }
        bAccess.setOnClickListener { openAccess() }
        bForget.setOnClickListener { peer.clear(); paint() }
        bAct.setOnClickListener {
            val ask = arrayListOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.WRITE_CONTACTS)
            if (android.os.Build.VERSION.SDK_INT >= 33) ask.add(Manifest.permission.POST_NOTIFICATIONS)
            ActivityCompat.requestPermissions(this, ask.toTypedArray(), ASK_ACT)
        }
        bDirect.setOnClickListener {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) }
            catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } catch (x: Exception) {} }
        }
        bLoc.setOnClickListener { if (Where.on) { Where.stop(this); ui.postDelayed({ paint() }, 300) } else shareWhere() }
        paint()
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }

    override fun onDestroy() {
        scan?.stop()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- 짝짓기 ----

    private fun startScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), ASK_CAM)
            return
        }
        vState.text = "안경 화면의 QR 을 비추세요"
        val s = Scan(this, this)
        scan = s
        s.start(
            found = { text ->
                if (peer.take(text)) {
                    vState.text = "짝지었습니다"
                    restartListener()
                } else {
                    vState.text = "안경이 띄운 QR 이 아닙니다"
                }
                paint()
            },
            bad = { why -> vState.text = why },
        )
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == ASK_CAM && res.firstOrNull() == PackageManager.PERMISSION_GRANTED) startScan()
        if (req == ASK_ACT) paint()
        if (req == ASK_LOC) {
            if (hasWhere()) shareWhere() else vLoc.text = "위치 권한이 없으면 안경에 자리를 빌려줄 수 없습니다"
        }
    }

    // ---- 자리 빌려주기 ----

    private fun hasWhere(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** 안경에는 GPS 가 없습니다. 이 휴대폰의 자리를, 안경이 물을 때만 알려 줍니다. */
    private fun shareWhere() {
        if (!hasWhere()) {
            val ask = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (android.os.Build.VERSION.SDK_INT >= 33) ask.add(Manifest.permission.POST_NOTIFICATIONS)
            ActivityCompat.requestPermissions(this, ask.toTypedArray(), ASK_LOC)
            return
        }
        Where.start(this)
        ui.postDelayed({ paint() }, 400)
    }

    /** 알림 읽기 권한을 주는 화면으로 보냅니다. 이 권한은 사람이 직접 켜야 합니다. */
    private fun openAccess() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (x: Exception) {}
        }
    }

    /**
     * 짝을 바꾸면 듣기 서비스가 옛 주소를 들고 있습니다. 껐다 켜서 새 주소를 잡게 합니다.
     */
    private fun restartListener() {
        val c = ComponentName(this, Listen::class.java)
        try {
            packageManager.setComponentEnabledSetting(
                c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            packageManager.setComponentEnabledSetting(
                c, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        } catch (e: Exception) {}
    }

    private fun allowed(): Boolean {
        val set = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        return set.contains(packageName)
    }

    // ---- 그리기 ----

    private fun paint() {
        val url = peer.url()
        val okAccess = allowed()

        vWhere.text = url ?: "아직 짝짓지 않았습니다"
        bForget.visibility = if (url == null) View.GONE else View.VISIBLE
        bPair.text = if (url == null) "안경 QR 찍기" else "다시 짝짓기"
        bAccess.visibility = if (okAccess) View.GONE else View.VISIBLE

        vState.text = when {
            !okAccess -> "알림 읽기를 켜야 합니다"
            url == null -> "안경 화면의 QR 을 찍어 주세요"
            Listen.ready() -> "보내는 중"
            else -> "알림 읽기를 켠 뒤 잠시 기다려 주세요"
        }

        bLoc.text = if (Where.on) "자리 빌려주기 끄기" else "자리 빌려주기 켜기"
        vLoc.text = when {
            !Where.on -> "안경에는 GPS 가 없습니다. 켜 두면 길 안내·버스·별 같은 앱이 이 휴대폰의 자리를 씁니다."
            url == null -> "먼저 안경과 짝지어 주세요"
            Where.tracking && Where.sent > 0 -> "안경에 보내는 중 · ${(System.currentTimeMillis() - Where.sent) / 1000}초 전"
            Where.tracking -> "자리를 잡는 중…"
            else -> "켜 둠 · 안경이 물을 때만 GPS 를 켭니다"
        }

        bAct.visibility = if (Act.calendarOk(this) && Act.contactsOk(this)) View.GONE else View.VISIBLE
        bDirect.visibility = if (Act.direct(this)) View.GONE else View.VISIBLE
        vAct.text = buildString {
            append("안경에서 보고 끄덕인 일을 이 휴대폰이 합니다.\n")
            append("일정 ").append(if (Act.calendarOk(this@MainActivity)) "바로 넣음" else "달력 앱을 열어 줌")
            append(" · 연락처 ").append(if (Act.contactsOk(this@MainActivity)) "바로 넣음" else "연락처 앱을 열어 줌").append('\n')
            append("알람·지도·링크 ").append(if (Act.direct(this@MainActivity)) "바로 엶" else "알림을 한 번 눌러야 열림").append('\n')
            append("돈 보내기, 메시지 보내기, 전화 걸기는 하지 않습니다.")
        }

        vHow.text = buildString {
            append("1. 안경에서 HUD 커넥터를 엽니다\n")
            append("2. 렌즈에 뜬 QR 을 이 앱으로 찍습니다\n")
            append("3. 알림 읽기를 켭니다\n\n")
            append("어떤 알림을 띄울지는 안경에서 고릅니다.\n")
            append("알림은 이 앱에 적히지 않고 안경으로만 갑니다.\n")
            append("같은 Wi-Fi 안에서만 오갑니다.\n\n")
            append("자리 빌려주기는 휴대폰을 껐다 켠 뒤에는 한 번 다시 눌러 주세요.")
        }
    }
}
