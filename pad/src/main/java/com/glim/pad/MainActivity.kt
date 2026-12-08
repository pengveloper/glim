package com.glim.pad

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.NetworkInterface

/**
 * 안경 조작 — 휴대폰을 안경의 터치패드와 키보드로 씁니다.
 *
 * 안경이 작은 서버를 띄우고, 렌즈에 그 주소를 QR 로 보여 줍니다. 휴대폰 카메라로 찍으면
 * 브라우저에 조작 쪽이 열립니다. 휴대폰에 앱을 깔지 않아도 되고 아이폰도 됩니다.
 *
 * 들어온 조작은 접근성 서비스가 화면에 넣습니다. 그래서 Glim 앱뿐 아니라 로키드 기본 화면과
 * 다른 앱까지 그대로 조작됩니다.
 */
class MainActivity : AppCompatActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private var server: Server? = null
    private var key = ""
    private var host: String? = null
    private var peer: String? = null
    private var last: String = ""
    private var lastAt = 0L
    private var count = 0

    private lateinit var vTitle: TextView
    private lateinit var vUrl: TextView
    private lateinit var vKey: TextView
    private lateinit var vState: TextView
    private lateinit var vFoot: TextView
    private lateinit var vQr: ImageView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.lens)
        com.glim.kit.HudWrap.attach(this)

        vTitle = findViewById(R.id.title); vUrl = findViewById(R.id.url); vKey = findViewById(R.id.key)
        vState = findViewById(R.id.state); vFoot = findViewById(R.id.foot); vQr = findViewById(R.id.qr)

        key = Pairing.newKey()
        host = wifiAddress()

        server = Server(
            ctx = this,
            key = key,
            screen = { screen() },
            injectReady = { Inject.ready() },
            onActs = { acts ->
                Inject.run(acts)
                count += acts.size
                last = Wire.describe(acts.last())
                lastAt = System.currentTimeMillis()
                ui.post { draw() }
            },
            onPeer = { p -> if (peer != p) { peer = p; ui.post { draw() } } },
        )
        val up = server?.start() == true
        if (!up) host = null

        draw()
        tick()
    }

    override fun onDestroy() {
        server?.stop()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** 관자놀이를 누르면 접근성 설정으로 갑니다. 권한을 켜러 가는 길이 여기 하나뿐이라 그렇습니다. */
    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            openAccessibility()
            return true
        }
        return super.onKeyDown(code, e)
    }

    private fun openAccessibility() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) {}
    }

    private fun screen(): Pair<Int, Int> {
        val m = resources.displayMetrics
        return m.widthPixels to m.heightPixels
    }

    /** 휴대폰이 찾아올 수 있는 주소. 고르는 규칙은 Net 에 떼어 두었습니다. */
    private fun wifiAddress(): String? = try {
        val all = ArrayList<Net.Addr>()
        for (ni in NetworkInterface.getNetworkInterfaces()) {
            val up = try { ni.isUp } catch (e: Exception) { false }
            val lo = try { ni.isLoopback } catch (e: Exception) { false }
            for (a in ni.inetAddresses) {
                a.hostAddress?.let { all.add(Net.Addr(ni.name, it.substringBefore('%'), up, lo)) }
            }
        }
        Net.pick(all)
    } catch (e: Exception) { null }

    private fun tick() {
        // 주소는 Wi-Fi 가 붙었다 끊겼다 하면 바뀝니다. 조용할 때만 다시 봅니다.
        if (peer == null) {
            val now = wifiAddress()
            if (now != host) { host = now; draw() }
        }
        if (last.isNotEmpty() && System.currentTimeMillis() - lastAt > 6000) { last = ""; draw() }
        ui.postDelayed({ tick() }, 2000)
    }

    private var drawn = ""

    private fun draw() {
        val h = host
        val on = Inject.ready()
        val url = if (h == null) "" else Pairing.url(h, Server.PORT, key)

        val sig = listOf(h, on, peer, last, count).joinToString("|")
        if (sig == drawn) return
        drawn = sig

        if (h == null) {
            vTitle.text = "Wi-Fi 를 켜 주세요"
            vUrl.text = "안경과 휴대폰이 같은 Wi-Fi 에 있어야 합니다."
            vKey.visibility = View.GONE
            vQr.visibility = View.GONE
            vState.text = ""
            vFoot.text = "주소를 받으면 QR 이 뜹니다"
            return
        }

        vKey.visibility = View.VISIBLE
        vQr.visibility = View.VISIBLE
        vTitle.text = if (peer == null) "휴대폰으로 이 QR 을 찍으세요" else "휴대폰과 이어졌습니다"
        vUrl.text = url.removePrefix("http://").substringBefore("/?")
        vKey.text = Pairing.pretty(key)
        vQr.setImageBitmap(qrBitmap(url))

        vState.text = when {
            !on -> "▲ 입력 권한 꺼짐 · 관자놀이를 눌러 설정으로"
            peer == null -> "입력 권한 켜짐 · 휴대폰을 기다리는 중"
            else -> "입력 권한 켜짐 · $peer"
        }

        vFoot.text = when {
            last.isNotEmpty() -> "$last · 모두 ${count}번"
            peer != null -> "조작을 기다리는 중 · 모두 ${count}번"
            else -> "열쇠는 앱을 끄면 사라집니다"
        }
    }

    /** 렌즈는 초록 한 색이라 QR 도 초록과 검정으로 그립니다. 카메라는 이걸 읽습니다. */
    private fun qrBitmap(text: String): Bitmap {
        val m = try { Qr.make(text) } catch (e: Exception) { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        val n = m.size
        val quiet = 2
        val side = n + quiet * 2
        val scale = 6
        val px = IntArray(side * scale * side * scale)
        val on = Color.rgb(0x6e, 0xf7, 0xa0)
        val off = Color.BLACK
        for (y in 0 until side * scale) {
            val my = y / scale - quiet
            for (x in 0 until side * scale) {
                val mx = x / scale - quiet
                val dark = my in 0 until n && mx in 0 until n && m[my][mx]
                px[y * side * scale + x] = if (dark) on else off
            }
        }
        return Bitmap.createBitmap(px, side * scale, side * scale, Bitmap.Config.ARGB_8888)
    }
}
