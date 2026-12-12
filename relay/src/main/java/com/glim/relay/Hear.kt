package com.glim.relay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * 소리 번역 화면. 이음 휴대폰 화면의 "휴대폰 소리 번역 켜기"가 glim://live?base=…&key=… 로 이 화면을 엽니다.
 * 여기서 안드로이드의 공유 허락을 받고 [Capture] 를 켭니다.
 */
class Hear : AppCompatActivity() {

    private companion object { const val ASK_SHARE = 81; const val ASK_MIC = 82 }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var vState: TextView
    private lateinit var vLast: TextView
    private lateinit var vKey: TextView
    private lateinit var bGo: Button

    private val tick = object : Runnable { override fun run() { paint(); ui.postDelayed(this, 1000) } }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        title = "소리 번역"
        val pad = (20 * resources.displayMetrics.density).toInt()
        fun text(size: Float, bold: Boolean = false) = TextView(this).apply {
            textSize = size; setPadding(0, pad / 2, 0, pad / 2)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad); gravity = Gravity.TOP }
        col.addView(text(22f, true).apply { setText("휴대폰 소리를 안경 자막으로") })
        col.addView(text(15f).apply {
            setText("휴대폰에서 트는 영상·통화 소리를 몇 초씩 받아 적어 한국어로 옮기고, 안경 이음 렌즈에 자막으로 띄웁니다.\n\n" +
                "① 이음 웹사이트 › 안경 화면에서 \"휴대폰 소리 번역 켜기\"를 누르면 이 화면이 열립니다(처음이면 꼭 거기서 열어 주세요).\n" +
                "② 마이크 권한을 허용합니다. 다른 앱 소리를 받으려면 안드로이드가 이 권한을 요구합니다.\n" +
                "③ \"화면 녹화·전송\" 창에서 전체 화면을 고르고 시작. 화면은 쓰지 않고 소리만 씁니다(앱 하나를 고르면 그 앱 소리만 받습니다).\n" +
                "④ 영상을 틉니다. 아래 \"N토막 보냄\"이 늘면 잘 되고 있는 것입니다.\n" +
                "⑤ 안경: 이음 메뉴(뒤로 쓸기·톡톡) › 휴대폰 소리 자막.\n\n" +
                "토막이 늘지 않으면 영상 앱이 소리를 내주지 않는 것일 수 있습니다. 유튜브 앱 대신 Chrome 에서 틀어 보세요.")
        })
        vKey = text(14f); col.addView(vKey)
        vState = text(17f, true); col.addView(vState)
        vLast = text(18f); col.addView(vLast)
        bGo = Button(this).apply { setOnClickListener { if (Capture.running) stop() else ask() } }
        col.addView(bGo)
        setContentView(col)
        take(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

    /** glim://live?base=…&key=…&lang=… 를 받아 둡니다. */
    private fun take(i: Intent?) {
        val u: Uri = i?.data ?: return
        if (u.scheme != "glim" || u.host != "live") return
        val base = u.getQueryParameter("base") ?: return
        val key = u.getQueryParameter("key") ?: return
        if (!base.startsWith("https://") || !key.startsWith("glv_")) return
        Capture.prefs(this).edit().putString("base", base.trimEnd('/')).putString("key", key)
            .putString("lang", u.getQueryParameter("lang") ?: "").apply()
        if (!Capture.running) ask()
    }

    private fun ask() {
        val pr = Capture.prefs(this)
        if ((pr.getString("key", "") ?: "").isEmpty()) { Capture.state = "아직 이음 서버와 잇지 않았습니다 · ① 처럼 이음 웹사이트 › 안경 화면에서 \"휴대폰 소리 번역 켜기\"로 열어 주세요"; paint(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), ASK_MIC); return
        }
        val pm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(pm.createScreenCaptureIntent(), ASK_SHARE)
    }

    private fun stop() { startService(Intent(this, Capture::class.java).setAction(Capture.ACTION_STOP)) }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == ASK_MIC) {
            if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) ask()
            else { Capture.state = "소리를 들으려면 마이크 권한이 있어야 합니다(안드로이드 규칙)"; paint() }
        }
    }

    @Deprecated("startActivityForResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != ASK_SHARE) return
        if (result != RESULT_OK || data == null) { Capture.state = "공유를 허락하지 않아 켜지 않았습니다"; paint(); return }
        ContextCompat.startForegroundService(this, Intent(this, Capture::class.java)
            .putExtra(Capture.EXTRA_CODE, result).putExtra(Capture.EXTRA_DATA, data))
    }

    private fun paint() {
        val pr = Capture.prefs(this)
        val base = pr.getString("base", "") ?: ""
        vKey.text = if (base.isEmpty()) "아직 이음 서버와 잇지 않았습니다" else "보내는 곳: " + base.removePrefix("https://")
        vState.text = Capture.state
        vLast.text = if (Capture.last.isEmpty()) "" else "방금: " + Capture.last
        bGo.text = if (Capture.running) "끄기" else "켜기"
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(tick) }
}
