package com.glim.relay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.glim.hud.Note
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * 휴대폰의 자리를 안경에 빌려 줍니다.
 *
 * 로키드 안경에는 GPS 가 없어서 길 안내·버스·별 같은 앱이 자리를 알 길이 없습니다.
 * 그래서 안경이 물을 때에만 휴대폰이 GPS 를 켜서 알려 줍니다. 안경의 어느 앱도 자리를
 * 묻지 않으면 삼 초에 한 번 "필요한가요?" 만 묻고 GPS 는 꺼 둡니다.
 *
 * 자리는 같은 Wi-Fi 안의 짝지은 안경으로만 가고, 이 앱에도 안경에도 적어 두지 않습니다.
 */
class Where : Service() {

    companion object {
        private const val CHANNEL = "where"
        private const val ID = 7
        private const val ASK_MS = 3000L
        /** 안경이 마지막으로 물은 뒤 이만큼은 계속 보냅니다. */
        private const val KEEP_MS = 20_000L

        @Volatile var on = false
            private set
        /** 마지막으로 자리를 보낸 시각. 한 번도 없으면 0. */
        @Volatile var sent = 0L
            private set
        /** 지금 GPS 를 켜 두고 있는지. */
        @Volatile var tracking = false
            private set

        fun start(ctx: Context) {
            try { ctx.startForegroundService(Intent(ctx, Where::class.java)) } catch (e: Exception) {}
        }
        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, Where::class.java)) } catch (e: Exception) {}
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private val net = Executors.newSingleThreadExecutor()
    private val peer by lazy { Peer(this) }
    private var lm: LocationManager? = null
    private var worker: Thread? = null
    @Volatile private var alive = false
    @Volatile private var wantUntil = 0L

    private val listener = LocationListener { l -> net.execute { send(l) } }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "안경에 자리 빌려주기", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("안경에 자리 빌려주는 중")
            .setContentText("안경이 물을 때만 GPS 를 켭니다")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            // 위치 권한이 없으면 여기서 막힙니다. 조용히 내려갑니다.
            stopSelf(); return
        }
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        on = true; alive = true
        worker = thread(name = "glim-where") { loop() }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int = START_STICKY

    private fun loop() {
        while (alive) {
            try {
                val now = SystemClock.elapsedRealtime()
                if (Note.wantsLoc(call("/want", null).orEmpty())) wantUntil = now + KEEP_MS
                val want = now < wantUntil
                ui.post { gps(want) }
                Thread.sleep(ASK_MS)
            } catch (e: InterruptedException) {
                return
            } catch (e: Throwable) {
                try { Thread.sleep(ASK_MS) } catch (x: InterruptedException) { return }
            }
        }
    }

    @Suppress("MissingPermission")
    private fun gps(want: Boolean) {
        if (want == tracking) return
        val m = lm ?: return
        try {
            if (want) {
                val all = m.allProviders
                // 합쳐 주는 것이 있으면 그것 하나, 없으면 위성과 통신망 둘 다.
                val use = if (all.contains(LocationManager.FUSED_PROVIDER)) listOf(LocationManager.FUSED_PROVIDER)
                    else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { all.contains(it) }
                for (p in use) m.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
                tracking = use.isNotEmpty()
            } else {
                m.removeUpdates(listener)
                tracking = false
            }
        } catch (e: Exception) {
            tracking = false
        }
    }

    private fun send(l: Location) {
        val age = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        val acc = if (l.hasAccuracy()) l.accuracy.toDouble() else 50.0
        val back = call("/loc", Note.writeLoc(l.latitude, l.longitude, acc, age)) ?: return
        sent = System.currentTimeMillis()
        if (Note.wantsLoc(back)) wantUntil = SystemClock.elapsedRealtime() + KEEP_MS
    }

    private fun call(path: String, body: String?): String? {
        val base = peer.url() ?: return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(base.trimEnd('/') + path + "?k=" + peer.key()).openConnection() as HttpURLConnection).apply {
                requestMethod = if (body == null) "GET" else "POST"
                connectTimeout = 3000; readTimeout = 5000
                setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                if (body != null) doOutput = true
            }
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) null else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    override fun onDestroy() {
        alive = false
        worker?.interrupt(); worker = null
        try { lm?.removeUpdates(listener) } catch (e: Exception) {}
        net.shutdownNow()
        on = false; tracking = false
        super.onDestroy()
    }
}
