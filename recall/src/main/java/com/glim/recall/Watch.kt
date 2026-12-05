package com.glim.recall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.glim.kit.Eye
import com.glim.kit.Fix
import com.glim.kit.Head
import com.glim.kit.Mind
import com.glim.kit.Spot

/**
 * 보는 일을 맡은 서비스. 다른 앱이 앞에 있어도 눈길이 머문 것을 적습니다.
 *
 * 카메라는 여기 하나만 엽니다. 평소에는 [Gaze] 가 "지금 볼 때" 라고 할 때만 한 장을 보고,
 * 찾는 중에는 고개가 멈출 때마다 봅니다. 사진은 모델에 보내고 나면 들고 있지 않습니다.
 * 다른 앱이 카메라를 가져가면 물러났다가 조금 뒤에 다시 엽니다.
 */
class Watch : Service() {

    companion object {
        private const val CHANNEL = "watch"
        private const val ID = 11

        @Volatile var on = false
            private set

        fun start(ctx: Context) { try { ctx.startForegroundService(Intent(ctx, Watch::class.java)) } catch (e: Exception) {} }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, Watch::class.java)) } catch (e: Exception) {} }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var eye: Eye
    private lateinit var head: Head
    private lateinit var mind: Mind
    private lateinit var spot: Spot
    private var tone: ToneGenerator? = null
    private var gaze = Gaze.State()
    private var busy = false
    private var fails = 0
    private var restUntil = 0L
    private var lastFind = 0L
    private var place: Fix? = null
    private var placeAt = 0L
    private val reopen = Runnable { open() }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "기억 — 보는 중", NotificationManager.IMPORTANCE_LOW))
        val tap = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("기억 — 보는 중")
            .setContentText("눈길이 머문 것을 글로 적습니다. 사진은 남기지 않습니다")
            .setSmallIcon(android.R.drawable.ic_menu_view).setContentIntent(tap).setOngoing(true).build()
        try {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } catch (e: Exception) {
            // 카메라 권한이 없으면 여기서 막힙니다.
            Mem.status = "카메라 권한이 없어 볼 수 없습니다"; Mem.changed()
            stopSelf(); return
        }
        Mem.load(this)
        eye = Eye(this); head = Head(this); mind = Mind(this); spot = Spot(this)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) } catch (e: Exception) { null }
        head.start(fast = false) { look, t -> gaze = Gaze.feed(gaze, look.yaw, look.pitch, t) }
        on = true
        open()
    }

    private fun open() {
        if (!on) return
        ui.removeCallbacks(reopen)
        eye.start(
            onFrame = { tick(it) },
            lost = { Mem.status = "다른 앱이 카메라를 쓰는 중입니다"; Mem.changed(); ui.postDelayed(reopen, 8000) },
            ready = { if (Mem.status.contains("카메라")) { Mem.status = ""; Mem.changed() } },
            fail = { why -> Mem.status = why; Mem.changed(); ui.postDelayed(reopen, 15_000) },
        )
    }

    private fun tick(f: Eye.Frame) {
        if (busy) return
        val now = SystemClock.elapsedRealtime()
        val target = Mem.findTarget
        if (target != null) {
            // 찾는 중: 고개가 멈출 때마다 한 장. 찾았으면 사람이 닫을 때까지 쉽니다.
            if (Mem.findSeen == null && f.luma >= Gaze.DARK && Gaze.steady(gaze, now, Find.STEADY_MS) && now - lastFind >= Find.GAP_MS) look(target, now)
            return
        }
        if (Mem.paused || now < restUntil) return
        if (Gaze.due(gaze, f.sig, f.luma, now)) { gaze = Gaze.shot(gaze, f.sig, now); note() }
    }

    /** 지금 어디인지. 휴대폰에 이 분에 한 번만 물어서 GPS 를 오래 켜 두지 않습니다. */
    private fun where(): Fix? {
        val now = SystemClock.elapsedRealtime()
        if (placeAt == 0L || now - placeAt > 120_000) { place = spot.peek(); placeAt = now }
        return place
    }

    private fun rest(reason: String) {
        fails++
        restUntil = SystemClock.elapsedRealtime() + minOf(120_000L, 5000L shl minOf(fails, 5))
        Mem.status = reason; Mem.changed()
    }

    /** 평소: 한 장을 보고 한 줄로 적습니다. */
    private fun note() {
        busy = true
        eye.shot(ok = { jpeg ->
            mind.ask(Journal.SYSTEM, Journal.ASK, jpeg, tokens = 110, max = 160, to = object : Mind.To {
                override fun done(whole: String) {
                    busy = false; fails = 0; Mem.looks++
                    if (Mem.status.isNotEmpty()) Mem.status = ""
                    val line = Journal.line(whole)
                    if (line == null) { Mem.changed(); return }
                    val at = where()
                    Mem.add(this@Watch, line, System.currentTimeMillis(), at?.at?.lat, at?.at?.lon)
                }
                override fun failed(reason: String) { busy = false; rest(reason) }
            })
        }, fail = { busy = false })
    }

    /** 찾는 중: 한 장을 보고 그것이 있는지만 묻습니다. */
    private fun look(target: String, now: Long) {
        busy = true; lastFind = now
        eye.shot(ok = { jpeg ->
            mind.ask(Find.system(target), Find.ASK, jpeg, tokens = 40, max = 80, to = object : Mind.To {
                override fun done(whole: String) {
                    busy = false
                    if (Mem.findTarget != target) return
                    Mem.findLooks++
                    val seen = Find.parse(whole)
                    if (seen != null) {
                        Mem.findSeen = seen
                        try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300) } catch (e: Exception) {}
                        // 찾은 자리를 적어 둡니다. 다음에 물으면 기록에서 바로 나옵니다.
                        val at = where()
                        Mem.add(this@Watch, Find.note(target, seen), System.currentTimeMillis(), at?.at?.lat, at?.at?.lon)
                    } else {
                        try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 25) } catch (e: Exception) {}
                        Mem.changed()
                    }
                }
                override fun failed(reason: String) { busy = false; Mem.status = reason; Mem.changed() }
            })
        }, fail = { busy = false })
    }

    override fun onDestroy() {
        on = false
        ui.removeCallbacksAndMessages(null)
        try { eye.stop(); head.stop(); mind.cancel() } catch (e: Exception) {}
        tone?.release()
        Mem.save(this)
        super.onDestroy()
    }
}
