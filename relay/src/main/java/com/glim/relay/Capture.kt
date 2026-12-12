package com.glim.relay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.glim.kit.Clip
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 휴대폰에서 나는 소리(영상·통화 앱 소리)를 잠깐씩 잘라 이음 서버로 보내, 안경 렌즈에 옮긴 글로 띄우게 합니다.
 * 안드로이드가 "화면 녹화·전송" 허락을 받아야만 다른 앱 소리를 들려줍니다. 허락은 켤 때마다 묻습니다.
 * 소리는 몇 초짜리 토막으로만 보내고 휴대폰에도 서버에도 남기지 않습니다(서버는 옮긴 글만 최근 20줄 둡니다).
 */
class Capture : Service() {

    companion object {
        const val CHANNEL = "glim-live"
        const val ID = 4207
        const val RATE = 16000
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.glim.relay.LIVE_STOP"

        /** 화면에서 보는 지금 상태. */
        @Volatile var state: String = "꺼짐"
        @Volatile var running = false
        @Volatile var sent = 0
        @Volatile var last: String = ""

        fun prefs(ctx: Context) = ctx.getSharedPreferences("glim.live", Context.MODE_PRIVATE)
    }

    private val ui = Handler(Looper.getMainLooper())
    private val net = Executors.newSingleThreadExecutor()
    private var projection: MediaProjection? = null
    @Volatile private var on = false
    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { finish("껐습니다", tellServer = true); return START_NOT_STICKY }
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        foreground("휴대폰 소리를 안경 자막으로 옮기는 중")
        if (data == null) { finish("허락을 받지 못했습니다", false); return START_NOT_STICKY }
        val pm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = try { pm.getMediaProjection(code, data) } catch (e: Exception) { null }
        if (p == null) { finish("허락을 받지 못했습니다", false); return START_NOT_STICKY }
        projection = p
        // 안드로이드 14 부터는 듣기 전에 꼭 걸어 두어야 합니다. 사용자가 알림에서 끄면 여기로 옵니다.
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { ui.post { finish("휴대폰에서 공유를 멈췄습니다", true) } }
        }, ui)
        start(p)
        return START_NOT_STICKY
    }

    private fun foreground(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "소리 번역", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, Capture::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, Hear::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("소리 번역")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "끄기", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(ID, n)
    }

    @SuppressLint("MissingPermission")
    private fun start(p: MediaProjection) {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(maxOf(min, RATE)).setAudioPlaybackCaptureConfig(cfg).build()
        } catch (e: Exception) { null }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { finish("소리를 열지 못했습니다 (마이크 권한을 확인해 주세요)", false); return }
        on = true; running = true; sent = 0; last = ""; state = "● 듣는 중 · 이제 휴대폰에서 영상을 틀어 보세요"
        val step = RATE / 10
        thread = Thread({
            val frame = ShortArray(step)
            val buf = ShortArray(RATE * 8)
            var n = 0
            val cut = Cut()
            try {
                rec.startRecording()
                while (on) {
                    var k = 0
                    while (on && k < step) { val r = rec.read(frame, k, step - k); if (r <= 0) break; k += r }
                    if (!on || k != step) continue
                    if (n + step <= buf.size) { System.arraycopy(frame, 0, buf, n, step); n += step }
                    when (cut.feed(Clip.rms(frame))) {
                        Cut.Say.SEND -> { send(Clip.wav(buf, n, RATE)); n = 0 }
                        Cut.Say.DROP -> n = 0
                        Cut.Say.KEEP -> {}
                    }
                }
            } catch (e: Exception) {
                ui.post { finish("소리를 듣다가 멈췄습니다", true) }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                try { rec.release() } catch (_: Exception) {}
            }
        }, "glim-live").apply { isDaemon = true; start() }
    }

    private fun send(wav: ByteArray) {
        val pr = prefs(this)
        val base = pr.getString("base", "") ?: ""
        val key = pr.getString("key", "") ?: ""
        val lang = pr.getString("lang", "") ?: ""
        if (base.isEmpty() || key.isEmpty()) { ui.post { finish("이음 휴대폰 화면에서 다시 켜 주세요", false) }; return }
        net.execute {
            try {
                val c = URL("$base/live/chunk").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 8000; c.readTimeout = 25000
                c.setRequestProperty("authorization", "Bearer $key")
                c.setRequestProperty("content-type", "audio/wav")
                if (lang.isNotEmpty()) c.setRequestProperty("x-lang", lang)
                c.setRequestProperty("x-to", "ko")
                c.outputStream.use { it.write(wav) }
                val code = c.responseCode
                val body = try { (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
                c.disconnect()
                when {
                    code == 401 -> ui.post { finish("열쇠가 끝났습니다. 이음 휴대폰 화면에서 다시 켜 주세요", false) }
                    code in 200..299 -> {
                        sent++
                        val to = Regex("\"to\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1) ?: ""
                        if (to.isNotEmpty()) last = to.replace("\\n", " ").replace("\\\"", "\"")
                        state = "듣는 중 · ${sent}토막 보냄"
                    }
                    else -> state = "서버가 받지 못했습니다 ($code) · 계속 듣는 중"
                }
            } catch (e: Exception) {
                state = "서버에 닿지 못했습니다 · 계속 듣는 중"
            }
        }
    }

    private fun finish(why: String, tellServer: Boolean) {
        on = false; running = false; state = why
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        if (tellServer) {
            val pr = prefs(this)
            val base = pr.getString("base", "") ?: ""; val key = pr.getString("key", "") ?: ""
            if (base.isNotEmpty() && key.isNotEmpty()) net.execute {
                try {
                    val c = URL("$base/live/stop").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.connectTimeout = 5000; c.readTimeout = 5000
                    c.setRequestProperty("authorization", "Bearer $key")
                    c.responseCode; c.disconnect()
                } catch (_: Exception) {}
            }
        }
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf()
    }

    override fun onDestroy() {
        on = false; running = false
        try { projection?.stop() } catch (_: Exception) {}
        net.shutdown()
        super.onDestroy()
    }
}
