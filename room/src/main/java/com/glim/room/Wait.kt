package com.glim.room

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL

/**
 * 앱을 닫아 둔 동안에도 밖(Claude·ChatGPT)의 부탁을 기다립니다. 메뉴에서 켰을 때만 돕니다.
 *
 * 20초마다 내 대화방 서버의 편지함을 보고, 새 부탁이 오면 알림을 띄웁니다. 알림은 대화방 앱을 앞으로 불러오고,
 * 앱이 열리면 부탁이 렌즈에 뜹니다. 앱이 열려 있는 동안에는 앱이 직접 보므로 여기서는 쉽니다.
 */
class Wait : Service() {

    companion object {
        @Volatile var appOpen = false
        const val ACTION_BOX = "com.glim.room.BOX"
        private const val CH_RUN = "wait"
        private const val CH_ASK = "ask"
        private const val EVERY = 20_000L

        fun start(ctx: Context) { try { ctx.startForegroundService(Intent(ctx, Wait::class.java)) } catch (e: Exception) {} }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, Wait::class.java)) } catch (e: Exception) {} }
    }

    private val ui = Handler(Looper.getMainLooper())
    private val seen = HashSet<String>()
    @Volatile private var busy = false
    private val tick = object : Runnable { override fun run() { poll(); ui.postDelayed(this, EVERY) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CH_RUN, "부탁 기다리기", NotificationManager.IMPORTANCE_MIN))
        nm?.createNotificationChannel(NotificationChannel(CH_ASK, "밖에서 온 부탁", NotificationManager.IMPORTANCE_HIGH))
        val n = Notification.Builder(this, CH_RUN).setSmallIcon(applicationInfo.icon).setContentTitle("대화방")
            .setContentText("Claude 의 부탁을 기다리는 중").setOngoing(true).setContentIntent(open()).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, n)
        } catch (e: Exception) { stopSelf() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ui.removeCallbacks(tick); ui.postDelayed(tick, 3000)
        return START_STICKY
    }

    override fun onDestroy() { ui.removeCallbacks(tick); super.onDestroy() }

    private fun open(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).setAction(ACTION_BOX).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun poll() {
        if (appOpen || busy) return
        val keep = getSharedPreferences("room", Context.MODE_PRIVATE)
        if (!keep.getBoolean("waitBg", false)) { stopSelf(); return }
        val key = keep.getString("key", "").orEmpty()
        if (key.isEmpty()) return
        val base = Talk.base(keep.getString("base", null)) ?: Talk.DEFAULT_BASE
        busy = true
        Thread({
            try {
                val c = URL("$base/agent/inbox").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 10000
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("x-app", "wait")
                val body = if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
                c.disconnect()
                val items = Talk.inbox(body) ?: return@Thread
                val note = Talk.waitNotice(items, seen)
                seen.addAll(items.map { it.id })
                if (note != null && !appOpen) ui.post { tell(note.first, note.second) }
            } catch (e: Exception) {
            } finally { busy = false }
        }, "room-wait").start()
    }

    private fun tell(title: String, text: String) {
        val pi = open()
        val n = Notification.Builder(this, CH_ASK).setSmallIcon(applicationInfo.icon).setContentTitle(title).setContentText(text)
            .setCategory(Notification.CATEGORY_MESSAGE).setAutoCancel(true).setContentIntent(pi).setFullScreenIntent(pi, true).build()
        try { getSystemService(NotificationManager::class.java)?.notify(2, n) } catch (e: Exception) {}
    }
}
