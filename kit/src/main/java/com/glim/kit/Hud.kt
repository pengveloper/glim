package com.glim.kit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 렌즈 HUD 의 그림 도구. 모든 Glim 앱이 같은 모양말을 씁니다.
 *
 * 로키드 렌즈는 초록 한 색이고 검정은 비칩니다. 그래서 색이 아니라 밝기 네 단계(L1~L4),
 * 모양, 움직임으로만 뜻을 나눕니다. 경고도 색이 아니라 겹 괄호와 깜박임, 세모 표지로 알립니다.
 *
 * 모양말: 꺾인 머리줄(표지·이름·배터리·시각), 모서리 괄호, 훑는 빛,
 * 손짓 표식이 달린 아래 독, 가운데 원자로 고리, 번호 목록, 쪽 레일.
 */
object Hud {

    const val L1 = 55
    const val L2 = 120
    const val L3 = 215
    const val L4 = 255

    fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    private val G get() = LensActivity.LENS
    fun g(a: Int) = alpha(G, a)

    // ---- 글꼴 ----

    private var techFace: Typeface? = null
    /** 숫자·시각·작은 영문 표지에 쓰는 기술 글꼴(Chakra Petch, OFL). 한글은 기기 글꼴로 이어 그립니다. */
    fun tech(ctx: Context): Typeface {
        techFace?.let { return it }
        val f = try {
            val id = ctx.resources.getIdentifier("chakra_petch", "font", ctx.packageName)
            if (id != 0) ctx.resources.getFont(id) else null
        } catch (_: Throwable) { null } ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        techFace = f
        return f
    }
    val sans: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    val medium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val bold: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }

    /** 렌즈 크기에 맞춘 단위. 480×380(로키드 2)·480×398(로키드 1) 모두 1 입니다. */
    fun unit(w: Int, h: Int): Float = min(w / 480f, h / 360f).coerceAtLeast(0.6f)

    // ---- 손짓 반응 ----

    /** 화면이 손짓에 바로 반응하게 하는 공용 상태. 손짓을 받는 쪽이 알리고, 그리는 쪽이 읽습니다. */
    interface Live { fun kick() }

    object Touch {
        var holdMs = 550L
        private var g = HudText.Gesture.NONE
        private var at = 0L
        private var holdFrom = 0L
        private val views = java.util.WeakHashMap<View, Boolean>()

        fun watch(v: View) { views[v] = true }
        /** 누르기 시작(길게 누르기 차오름이 시작됩니다). */
        fun press() { holdFrom = System.currentTimeMillis(); ping() }
        fun release() { holdFrom = 0L; ping() }
        /** 손짓 하나가 들어왔습니다. 맞는 단추가 번쩍입니다. */
        fun fire(gesture: HudText.Gesture) { g = gesture; at = System.currentTimeMillis(); holdFrom = 0L; ping() }

        /** 이 표식의 단추가 번쩍일 세기 0..1. 앞·뒤 쓸기는 "쓸기" 단추에도 맞습니다. */
        fun flash(chip: HudText.Gesture, now: Long): Float {
            val d = now - at
            if (d !in 0..FLASH_MS) return 0f
            val hit = chip == g || (chip == HudText.Gesture.SWIPE && (g == HudText.Gesture.FWD || g == HudText.Gesture.PREV))
            return if (hit) 1f - d / FLASH_MS.toFloat() else 0f
        }
        /** 길게 누르기가 얼마나 찼는지 0..1. 짧은 톡에 깜박이지 않게 잠깐 기다렸다 보입니다. */
        fun hold(now: Long): Float {
            val f = holdFrom; if (f == 0L) return 0f
            val d = now - f
            return if (d < 110) 0f else (d / holdMs.toFloat()).coerceIn(0f, 1f)
        }
        fun busy(now: Long) = holdFrom != 0L || now - at < FLASH_MS + 40

        /** 다른 스레드에서 불러도 됩니다. 지켜보는 화면을 깨워 빠르게 다시 그리게 합니다. */
        fun nudge() { android.os.Handler(android.os.Looper.getMainLooper()).post { ping() } }

        private fun ping() { for (v in views.keys.toList()) { v.invalidate(); (v as? Live)?.kick() } }
        private const val FLASH_MS = 380L
    }

    /**
     * 앱이 무엇을 하는 중인지: 모델에 묻는 중이면 머리줄에 '일하는 중' 움직임, 듣는 중이면 표지 둘레 고리가 소리에 맞춰 커집니다.
     * kit 의 [Mind] 와 [Ears] 가 알리므로 앱은 따로 할 일이 없습니다.
     */
    object Work {
        @Volatile private var jobs = 0
        @Volatile var level = 0f; private set
        @Volatile private var heardAt = 0L
        fun begin() { jobs++; Touch.nudge() }
        /** 오래 걸리는 일(받아 오기 같은)을 감쌉니다. 그동안 머리줄에 '일하는 중' 움직임이 돕니다. */
        inline fun <T> job(block: () -> T): T { begin(); try { return block() } finally { end() } }
        fun end() { jobs = (jobs - 1).coerceAtLeast(0); Touch.nudge() }
        val busy get() = jobs > 0
        fun hear(v: Float) { level = v; val first = heardAt == 0L; heardAt = System.currentTimeMillis(); if (first) Touch.nudge() }
        fun quiet() { heardAt = 0L; level = 0f; Touch.nudge() }
        /** 듣는 중이면 0..1 소리 크기, 아니면 -1. */
        fun live(now: Long): Float = if (heardAt != 0L && now - heardAt < 1500) level else -1f
    }

    /** 화면 양옆의 옅은 눈금 레일. */
    fun rails(c: Canvas, w: Float, u: Float, top: Float, bottom: Float, p: Paint) {
        val m = 8f * u
        p.shader = null; noGlow(p); p.style = Paint.Style.FILL; p.color = g(34)
        for (left in booleanArrayOf(true, false)) {
            var y = top + 6f * u; var i = 0
            while (y < bottom - 4f * u) {
                val ln = if (i % 4 == 0) 4f * u else 2f * u
                val x = if (left) m + u else w - m - u - ln
                c.drawRect(x, y, x + ln, y + max(1f, 0.8f * u), p)
                y += 10f * u; i++
            }
        }
    }

    /** 듣기·생각 고리 양옆의 읽음표: 왼쪽 경과 시간, 오른쪽 마이크 막대(듣기)·연결 표시(생각). */
    fun readouts(c: Canvas, cx: Float, cy: Float, r: Float, u: Float, mode: CoreMode, seconds: Float, level: Float, t: Float, p: Paint, tp: TextPaint, techFace: Typeface) {
        val listen = mode == CoreMode.LISTEN
        val ext = if (listen) r * 1.51f + 10f * u else r * 1.32f + 4f * u
        val lx = cx - ext - 16f * u; val rx = cx + ext + 16f * u
        if (lx < 50f * u) return
        tp.clearShadowLayer(); tp.shader = null; tp.typeface = techFace
        tp.textSize = 9.5f * u; tp.letterSpacing = 0.2f; tp.color = g(L2)
        val l1 = if (listen) "TIME" else "SEC"
        c.drawText(l1, lx - tp.measureText(l1), cy - 10f * u, tp)
        c.drawText(if (listen) "MIC" else "LINK", rx, cy - 10f * u, tp)
        tp.letterSpacing = 0f; tp.textSize = 17f * u; tp.color = g(L3)
        val s = seconds.coerceAtLeast(0f)
        val v = if (listen) "%02d:%02d".format((s / 60).toInt(), (s % 60).toInt()) else "%.1f".format(s)
        c.drawText(v, lx - tp.measureText(v), cy + 9f * u, tp)
        p.shader = null; noGlow(p); p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = g(L1)
        c.drawLine(lx - 44f * u, cy + 15f * u, lx, cy + 15f * u, p)
        c.drawLine(rx, cy + 15f * u, rx + 44f * u, cy + 15f * u, p)
        p.style = Paint.Style.FILL
        if (listen) {
            for (i in 0 until 7) {
                val on = level.coerceIn(0f, 1f) * 7f > i
                val hh = (4f + i * 1.6f) * u
                p.color = g(if (on) L4 else L1 + 10)
                c.drawRect(rx + i * 5f * u, cy + 10f * u - hh, rx + i * 5f * u + 3f * u, cy + 10f * u, p)
            }
        } else {
            val k = floor(t * 5f).toInt() % 4
            for (i in 0 until 4) { p.color = g(if (i == k) L4 else L1 + 10); c.drawRect(rx + i * 8f * u, cy + 2f * u, rx + i * 8f * u + 5f * u, cy + 8f * u, p) }
        }
    }

    // ---- 기기 상태(배터리·연결) ----

    object Status {
        var battery = -1f; private set
        var charging = false; private set
        /** null 이면 알 수 없음(권한 없음). */
        var net: Boolean? = null; private set
        private var at = 0L

        fun update(ctx: Context, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - at < 20_000L) return
            at = now
            try {
                val i: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (i != null) {
                    val lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    battery = if (lv >= 0 && sc > 0) lv / sc.toFloat() else -1f
                    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                }
            } catch (_: Throwable) {}
            net = try {
                if (ctx.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) null
                else {
                    val cm = ctx.getSystemService(ConnectivityManager::class.java)
                    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
                    caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                }
            } catch (_: Throwable) { null }
        }
    }

    // 머리줄 낱말과 손짓 낱말 풀기는 안드로이드 없이 시험할 수 있게 [HudText] 에 둡니다.
    fun head(h: String) = HudText.head(h)
    fun chips(foot: String) = HudText.chips(foot)
    fun chip(raw: String) = HudText.chip(raw)
    /** 손짓 표식 하나. [s] 는 표식의 지름. */
    fun glyph(c: Canvas, g: HudText.Gesture, cx: Float, cy: Float, s: Float, color: Int, p: Paint) {
        val k = s / 2f
        p.shader = null; p.maskFilter = null
        p.color = color; p.strokeWidth = max(1.2f, s * 0.11f); p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        fun chev(x: Float, dir: Float) {
            p.style = Paint.Style.STROKE
            val path = Path().apply { moveTo(x - dir * k * 0.28f, cy - k * 0.5f); lineTo(x + dir * k * 0.22f, cy); lineTo(x - dir * k * 0.28f, cy + k * 0.5f) }
            c.drawPath(path, p)
        }
        when (g) {
            HudText.Gesture.TAP -> { p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, k * 0.82f, p); p.style = Paint.Style.FILL; c.drawCircle(cx, cy, k * 0.36f, p) }
            HudText.Gesture.HOLD -> {
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy, k * 0.28f, p)
                p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, k * 0.6f, p)
                c.drawArc(RectF(cx - k * 0.95f, cy - k * 0.95f, cx + k * 0.95f, cy + k * 0.95f), -90f, 270f, false, p)
            }
            HudText.Gesture.FWD -> { chev(cx - k * 0.3f, 1f); chev(cx + k * 0.35f, 1f) }
            HudText.Gesture.PREV -> { chev(cx + k * 0.3f, -1f); chev(cx - k * 0.35f, -1f) }
            HudText.Gesture.SWIPE -> { chev(cx - k * 0.55f, -1f); chev(cx + k * 0.55f, 1f); p.style = Paint.Style.FILL; c.drawCircle(cx, cy, k * 0.16f, p) }
            HudText.Gesture.BACK -> {
                p.style = Paint.Style.STROKE
                val a = Path().apply {
                    moveTo(cx + k * 0.75f, cy + k * 0.55f); lineTo(cx + k * 0.75f, cy)
                    quadTo(cx + k * 0.75f, cy - k * 0.45f, cx + k * 0.25f, cy - k * 0.45f); lineTo(cx - k * 0.75f, cy - k * 0.45f)
                }
                c.drawPath(a, p)
                c.drawPath(Path().apply { moveTo(cx - k * 0.4f, cy - k * 0.85f); lineTo(cx - k * 0.8f, cy - k * 0.45f); lineTo(cx - k * 0.4f, cy - k * 0.05f) }, p)
            }
            HudText.Gesture.NOD -> {
                // 위아래로 까딱: 머리(고리) 위아래에 꺾쇠
                p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, k * 0.32f, p)
                c.drawPath(Path().apply { moveTo(cx - k * 0.45f, cy - k * 0.55f); lineTo(cx, cy - k * 0.9f); lineTo(cx + k * 0.45f, cy - k * 0.55f) }, p)
                c.drawPath(Path().apply { moveTo(cx - k * 0.45f, cy + k * 0.55f); lineTo(cx, cy + k * 0.9f); lineTo(cx + k * 0.45f, cy + k * 0.55f) }, p)
            }
            HudText.Gesture.SHAKE -> {
                // 좌우로 가로젓기: 머리(고리) 양옆에 꺾쇠
                p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, k * 0.32f, p)
                c.drawPath(Path().apply { moveTo(cx - k * 0.55f, cy - k * 0.45f); lineTo(cx - k * 0.9f, cy); lineTo(cx - k * 0.55f, cy + k * 0.45f) }, p)
                c.drawPath(Path().apply { moveTo(cx + k * 0.55f, cy - k * 0.45f); lineTo(cx + k * 0.9f, cy); lineTo(cx + k * 0.55f, cy + k * 0.45f) }, p)
            }
            HudText.Gesture.NONE -> {}
        }
    }

    // ---- 작은 부품 ----

    fun hex(cx: Float, cy: Float, r: Float, rot: Float = -90f): Path = Path().apply {
        for (i in 0 until 6) {
            val a = Math.toRadians((60.0 * i) + rot)
            val x = cx + r * cos(a).toFloat(); val y = cy + r * sin(a).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    /** 빛 번짐. 투명 렌즈에서 선이 또렷하게 떠 보이게 합니다. */
    fun glow(p: Paint, radius: Float, a: Int = 150) { p.setShadowLayer(radius, 0f, 0f, g(a)) }
    fun noGlow(p: Paint) { p.clearShadowLayer() }

    /** 육각 표지. [spin] 이 0 이상이면 바깥에 도는 호(일하는 중), [live] 면 숨 쉬는 고리(듣는 중). */
    fun emblem(c: Canvas, cx: Float, cy: Float, r: Float, p: Paint, spin: Float = -1f, live: Float = -1f) {
        p.shader = null; p.maskFilter = null
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, r * 0.18f); p.color = g(L4); p.strokeJoin = Paint.Join.ROUND
        c.drawPath(hex(cx, cy, r), p)
        p.style = Paint.Style.FILL; c.drawCircle(cx, cy, r * 0.34f, p)
        if (spin >= 0f) {
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, r * 0.14f); p.color = g(220)
            val o = RectF(cx - r * 1.6f, cy - r * 1.6f, cx + r * 1.6f, cy + r * 1.6f)
            c.drawArc(o, spin * 360f, 70f, false, p); c.drawArc(o, spin * 360f + 180f, 70f, false, p)
        }
        if (live >= 0f) {
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, r * 0.14f)
            p.color = g((90 + 165 * live.coerceIn(0f, 1f)).toInt())
            c.drawCircle(cx, cy, r * (1.45f + 0.35f * live.coerceIn(0f, 1f)), p)
        }
    }

    private fun battery(c: Canvas, x: Float, cy: Float, u: Float, level: Float, charging: Boolean, color: Int, p: Paint): Float {
        val w = 19f * u; val h = 9f * u
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.1f * u); p.color = color
        c.drawRect(x, cy - h / 2f, x + w, cy + h / 2f, p)
        p.style = Paint.Style.FILL; c.drawRect(x + w, cy - h * 0.22f, x + w + 2f * u, cy + h * 0.22f, p)
        val n = (Math.ceil(level * 4.0).toInt()).coerceIn(0, 4)
        val cw = (w - 2f * u - 3 * 1.4f * u) / 4f
        for (i in 0 until 4) {
            p.color = if (i < n) color else g(30)
            val cx0 = x + 1.5f * u + i * (cw + 1.4f * u)
            c.drawRect(cx0, cy - h / 2f + 2f * u, cx0 + cw, cy + h / 2f - 2f * u, p)
        }
        if (charging) {
            p.color = g(L4)
            val b = Path().apply { moveTo(x + w * 0.55f, cy - h * 0.75f); lineTo(x + w * 0.38f, cy + h * 0.05f); lineTo(x + w * 0.52f, cy + h * 0.05f); lineTo(x + w * 0.45f, cy + h * 0.75f); lineTo(x + w * 0.66f, cy - h * 0.12f); lineTo(x + w * 0.52f, cy - h * 0.12f); close() }
            c.drawPath(b, p)
        }
        return w + 2f * u
    }

    private fun wifi(c: Canvas, cx: Float, cy: Float, u: Float, ok: Boolean, color: Int, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.3f * u); p.color = color; p.strokeCap = Paint.Cap.ROUND
        val b = cy + 4f * u
        for (r in floatArrayOf(4f, 7.5f)) c.drawArc(RectF(cx - r * u, b - r * u, cx + r * u, b + r * u), -140f, 100f, false, p)
        p.style = Paint.Style.FILL; c.drawCircle(cx, b - 0.5f * u, 1.4f * u, p)
        if (!ok) { p.style = Paint.Style.STROKE; p.color = g(L4); c.drawLine(cx - 6f * u, cy - 5f * u, cx + 6f * u, cy + 5f * u, p) }
    }

    private fun slashes(c: Canvas, x: Float, cy: Float, u: Float, n: Int, color: Int, p: Paint, h: Float = 9f) {
        p.style = Paint.Style.FILL; p.color = color
        for (i in 0 until n) {
            val hx = x + i * 5.5f * u
            c.drawPath(Path().apply { moveTo(hx + 3f * u, cy - h / 2f * u); lineTo(hx + 5.5f * u, cy - h / 2f * u); lineTo(hx + 2.5f * u, cy + h / 2f * u); lineTo(hx, cy + h / 2f * u); close() }, p)
        }
    }

    private fun bracket(c: Canvas, x: Float, y: Float, dx: Float, dy: Float, arm: Float, p: Paint) {
        c.drawLine(x, y, x + dx * arm, y, p); c.drawLine(x, y, x, y + dy * arm, p)
    }

    /** 사각 자리의 네 모서리에 작은 괄호(큰 숫자를 감쌀 때). */
    fun corners(c: Canvas, r: RectF, arm: Float, u: Float, color: Int, p: Paint) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.4f * u); p.color = color; p.strokeCap = Paint.Cap.SQUARE
        bracket(c, r.left, r.top, 1f, 1f, arm, p); bracket(c, r.right, r.top, -1f, 1f, arm, p)
        bracket(c, r.left, r.bottom, 1f, -1f, arm, p); bracket(c, r.right, r.bottom, -1f, -1f, arm, p)
    }

    // ---- 머리줄 ----

    /** 머리줄이 차지하는 높이(글자 자리가 시작하는 y). */
    fun topH(u: Float) = 58f * u

    /**
     * 테두리 위쪽: 모서리 괄호, 표지·이름, 배터리·연결·시각, 꺾인 머리줄과 훑는 빛.
     * @param t 초 단위 시각(움직임용) @param boot 0..1 처음 열 때 펼쳐짐 @param scan 0..1 훑는 빛 자리(없으면 -1)
     * @param live 0..1 듣는 중이면 표지 둘레 고리
     */
    fun frameTop(
        c: Canvas, w: Float, h: Float, u: Float, head: String, alert: Boolean, working: Boolean,
        t: Float, boot: Float, scan: Float, p: Paint, tp: TextPaint, techFace: Typeface, live: Float = -1f,
    ) {
        val m = 8f * u; val ly = 38f * u; val cy = 21f * u
        val hp = head(head)
        val al = alert || hp.alert
        val pulse = if (al) 0.55f + 0.45f * abs(sin(t * PI.toFloat() * 1.2f)) else 1f
        p.shader = null; p.maskFilter = null; noGlow(p)

        // 모서리 괄호(처음 열 때 가운데서 펼쳐짐)
        val gr = 0.4f + 0.6f * boot
        val arm = 14f * u * gr; val bm = 5f * u
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.SQUARE; p.strokeWidth = max(1.2f, 1.8f * u)
        p.color = g(if (al) (L4 * pulse).toInt() else L2)
        val cx0 = w / 2f; val cy0 = h / 2f
        val l = cx0 + (bm - cx0) * gr; val r = cx0 + (w - bm - cx0) * gr; val tt = cy0 + (bm - cy0) * gr; val b = cy0 + (h - bm - cy0) * gr
        bracket(c, l, tt, 1f, 1f, arm, p); bracket(c, r, tt, -1f, 1f, arm, p); bracket(c, l, b, 1f, -1f, arm, p); bracket(c, r, b, -1f, -1f, arm, p)
        if (al) {
            val n = 4f * u; val a2 = arm * 0.6f; p.strokeWidth = max(1f, 1.2f * u)
            bracket(c, l + n, tt + n, 1f, 1f, a2, p); bracket(c, r - n, tt + n, -1f, 1f, a2, p); bracket(c, l + n, b - n, 1f, -1f, a2, p); bracket(c, r - n, b - n, -1f, -1f, a2, p)
        }

        // 표지
        emblem(c, m + 14f * u, cy, 7.5f * u, p, if (working) (t % 1.2f) / 1.2f else -1f, live)
        var x = m + 30f * u
        if (al) {
            p.style = Paint.Style.FILL; p.color = g((L4 * pulse).toInt())
            c.drawPath(Path().apply { moveTo(x + 7f * u, cy - 7f * u); lineTo(x + 14f * u, cy + 6f * u); lineTo(x, cy + 6f * u); close() }, p)
            p.color = 0xFF000000.toInt(); c.drawRect(x + 6.2f * u, cy - 2.5f * u, x + 7.8f * u, cy + 2f * u, p)
            x += 20f * u
        }

        // 오른쪽: 배터리 · 연결 · 시각
        tp.shader = null; tp.clearShadowLayer()
        tp.typeface = techFace; tp.textSize = 18f * u; tp.color = g(L3)
        val time = clock.format(Date())
        val tw = tp.measureText(time)
        var rx = w - m - 6f * u - tw
        c.drawText(time, rx, cy + 5.6f * u, tp)
        rx -= 9f * u
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = g(L1); c.drawLine(rx, cy - 7f * u, rx, cy + 7f * u, p)
        rx -= 7f * u
        if (Status.battery >= 0f) {
            val bw = 21f * u
            val low = Status.battery < 0.2f && !Status.charging
            val lp = if (low) 0.6f + 0.4f * abs(sin(t * PI.toFloat())) else 1f
            battery(c, rx - bw, cy, u, Status.battery, Status.charging, g(if (low) (L4 * lp).toInt() else L2 + 40), p)
            rx -= bw + 5f * u
            if (low) {
                // 배터리가 적으면 숫자로도 알립니다.
                tp.typeface = techFace; tp.textSize = 13f * u; tp.color = g(L4)
                val pt = "${(Status.battery * 100).toInt()}%"
                val pw = tp.measureText(pt)
                c.drawText(pt, rx - pw, cy + 4.5f * u, tp)
                rx -= pw + 4f * u
            }
            rx -= 4f * u
        }
        Status.net?.let { wifi(c, rx - 6f * u, cy, u, it, g(L2 + 40), p); rx -= 16f * u }

        // 이름
        tp.typeface = medium; tp.textSize = 17f * u; tp.color = g(L4)
        val name = TextUtils.ellipsize(hp.text, tp, max(10f, rx - x - 60f * u), TextUtils.TruncateAt.END).toString()
        tp.setShadowLayer(6f * u, 0f, 0f, g(90))
        c.drawText(name, x, cy + 6f * u, tp)
        tp.clearShadowLayer()
        val ne = x + tp.measureText(name)
        slashes(c, ne + 12f * u, cy, u, 4, g(if (al) (L4 * pulse).toInt() else L1 + 10), p)

        // 꺾인 머리줄과 눈금
        val sx = min(max(ne + 44f * u, w * 0.36f), w * 0.6f)
        val line = Path().apply { moveTo(m, ly); lineTo(sx, ly); lineTo(sx + 7f * u, ly + 7f * u); lineTo(w - m, ly + 7f * u) }
        val reveal = boot.coerceIn(0f, 1f)
        c.save(); c.clipRect(0f, 0f, m + (w - 2 * m) * reveal, h)
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(L2); c.drawPath(line, p)
        p.style = Paint.Style.FILL; p.color = g(L1)
        var tx = sx + 18f * u; var i = 0
        while (tx < w - m - 2f * u) { val th = if (i % 5 == 0) 4f * u else 2f * u; c.drawRect(tx, ly + 9f * u, tx + max(1f, u), ly + 9f * u + th, p); tx += 8f * u; i++ }
        c.restore()
        // 훑는 빛
        if (scan in 0f..1f) {
            val px = m + (w - 2 * m) * scan
            val py = if (px < sx) ly else if (px < sx + 7f * u) ly + (px - sx) else ly + 7f * u
            p.shader = android.graphics.RadialGradient(px, py, 40f * u, intArrayOf(g(255), g(0)), null, Shader.TileMode.CLAMP)
            p.style = Paint.Style.STROKE; p.strokeWidth = max(2f, 2.4f * u); c.drawPath(line, p); p.shader = null
        }
        // 일하는 중: 눈금 위를 오가는 막대
        if (working) {
            val ph = (t % 1.6f) / 1.6f
            val x0 = sx + 18f * u + (w - m - sx - 60f * u) * ph
            p.style = Paint.Style.FILL; p.color = g(L4); glow(p, 6f * u)
            c.drawRect(x0, ly + 6f * u, x0 + 36f * u, ly + 8.2f * u, p); noGlow(p)
        }
    }

    // ---- 아래 독 ----

    class DockRow(val chips: List<Pair<HudText.Chip, Float>>)
    class Dock(val rows: List<DockRow>, val fs: Float, val top: Float, private val u: Float) {
        /** 글자 자리가 끝나는 y. */
        val contentBottom get() = top - 10f * u
    }

    private const val DOCK_H = 32f

    private fun rowsFor(list: List<HudText.Chip>, maxW: Float, u: Float, fs: Float, tp: TextPaint): List<DockRow> {
        tp.textSize = fs
        val rows = ArrayList<ArrayList<Pair<HudText.Chip, Float>>>().apply { add(ArrayList()) }
        var used = 0f; val gap = 8f * u
        for (ch in list) {
            tp.typeface = if (ch.g == HudText.Gesture.NONE) sans else medium
            val w0 = if (ch.g == HudText.Gesture.NONE) tp.measureText(ch.label) + 18f * u else tp.measureText(ch.label) + fs * 0.95f + 30f * u
            val w = min(w0, maxW)
            if (rows.last().isNotEmpty() && used + gap + w > maxW) {
                if (rows.size >= 2) break
                rows.add(ArrayList()); used = 0f
            }
            if (rows.last().isNotEmpty()) used += gap
            rows.last().add(ch to w); used += w
        }
        return rows.filter { it.isNotEmpty() }.map { DockRow(it) }
    }

    /** 독의 줄 나눔과 위치를 잽니다. 그리기와 글자 자리 재기가 같은 셈을 씁니다. */
    fun dock(w: Float, h: Float, u: Float, foot: String, scale: Float, tp: TextPaint): Dock {
        val list = chips(foot)
        if (list.isEmpty()) return Dock(emptyList(), 0f, h - 4f * u, u)
        val m = 8f * u; val maxW = w - 2 * (m + 20f * u)
        var fs = 16.5f * u * min(scale, 1.15f)
        var rows = rowsFor(list, maxW, u, fs, tp)
        if (rows.size > 1) { val r2 = rowsFor(list, maxW, u, fs * 0.88f, tp); if (r2.size == 1) { rows = r2; fs *= 0.88f } }
        val hh = DOCK_H * u
        val top = h - 12f * u - rows.size * hh - (rows.size - 1) * 6f * u
        return Dock(rows, fs, top, u)
    }

    fun drawDock(c: Canvas, w: Float, u: Float, d: Dock, alert: Boolean, t: Float, boot: Float, p: Paint, tp: TextPaint) {
        if (d.rows.isEmpty()) return
        val now = System.currentTimeMillis()
        val m = 8f * u; val hh = DOCK_H * u; val gap = 8f * u
        val pulse = if (alert) 0.6f + 0.4f * abs(sin(t * PI.toFloat() * 1.2f)) else 1f
        var y = d.top + (1f - boot.coerceIn(0f, 1f)) * 14f * u
        var first = true
        p.shader = null; noGlow(p)
        for ((ri, row) in d.rows.withIndex()) {
            val tot = row.chips.sumOf { it.second.toDouble() }.toFloat() + gap * (row.chips.size - 1)
            var x = (w - tot) / 2f
            val cy = y + hh / 2f
            if (ri == d.rows.size - 1) {
                p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, u); p.color = g(L1)
                c.drawLine(m + 4f * u, cy, x - 7f * u, cy, p); c.drawLine(x + tot + 7f * u, cy, w - m - 4f * u, cy, p)
                slashes(c, m + 6f * u, cy, u, 3, g(L1 + 20), p, 8f)
                slashes(c, w - m - 20f * u, cy, u, 3, g(L1 + 20), p, 8f)
            }
            for ((ch, cw) in row.chips) {
                if (ch.g == HudText.Gesture.NONE) {
                    p.style = Paint.Style.FILL; p.color = g(L2 + 20)
                    c.drawPath(Path().apply { moveTo(x + 4f * u, cy - 3.5f * u); lineTo(x + 7.5f * u, cy); lineTo(x + 4f * u, cy + 3.5f * u); lineTo(x + 0.5f * u, cy); close() }, p)
                    tp.typeface = sans; tp.textSize = d.fs; tp.color = g(L2 + 60)
                    c.drawText(TextUtils.ellipsize(ch.label, tp, cw - 14f * u, TextUtils.TruncateAt.END).toString(), x + 14f * u, cy + d.fs * 0.36f, tp)
                    x += cw + gap; continue
                }
                val prim = first
                val pt = 7f * u
                val shape = Path().apply {
                    moveTo(x + pt, y); lineTo(x + cw - pt, y); lineTo(x + cw, cy); lineTo(x + cw - pt, y + hh); lineTo(x + pt, y + hh); lineTo(x, cy); close()
                }
                // 길게 누르는 동안: 이 단추가 왼쪽부터 차오릅니다.
                val hp = if (ch.g == HudText.Gesture.HOLD) Touch.hold(now) else 0f
                if (hp > 0f) {
                    c.save(); c.clipPath(shape)
                    p.style = Paint.Style.FILL; p.color = g(55); c.drawRect(x, y, x + cw * hp, y + hh, p)
                    p.color = g(L4); glow(p, 8f * u); c.drawRect(x + cw * hp - 1.5f * u, y, x + cw * hp + 1.5f * u, y + hh, p); noGlow(p)
                    c.restore()
                }
                // 손짓이 들어오면: 맞는 단추가 번쩍입니다.
                val fl = Touch.flash(ch.g, now)
                if (fl > 0f) {
                    p.style = Paint.Style.FILL; p.color = g((90 * fl).toInt()); c.drawPath(shape, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2f * u; p.color = g(L4); glow(p, 14f * u * fl, 230)
                    c.drawPath(shape, p); noGlow(p)
                }
                if (prim) {
                    p.style = Paint.Style.FILL; p.color = g((30 * pulse).toInt()); c.drawPath(shape, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.6f * u); p.color = g((L4 * pulse).toInt()); glow(p, 8f * u, (140 * pulse).toInt())
                    c.drawPath(shape, p); noGlow(p)
                } else {
                    p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(L2); c.drawPath(shape, p)
                }
                val gs = d.fs * 0.95f; val gx = x + pt + 5f * u + gs / 2f
                val tone = if (prim) L4 else L3 - 25
                glyph(c, ch.g, gx, cy, gs, g(tone), p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = g(if (prim) L2 + 20 else L1)
                val dx = gx + gs / 2f + 6f * u
                c.drawLine(dx, cy - gs * 0.45f, dx, cy + gs * 0.45f, p)
                tp.typeface = medium; tp.textSize = d.fs; tp.color = g(tone)
                c.drawText(TextUtils.ellipsize(ch.label, tp, max(4f, cw - (gs + 30f * u)), TextUtils.TruncateAt.END).toString(), dx + 6f * u, cy + d.fs * 0.36f, tp)
                first = false
                x += cw + gap
            }
            y += hh + 6f * u
        }
    }

    // ---- 원자로 고리 ----

    enum class CoreMode { IDLE, LISTEN, THINK }

    /** 가운데 고리. 기다릴 때는 숨 쉬고, 들을 때는 소리 막대가 바깥으로 자라고, 생각할 때는 조각이 차례로 밝아집니다. */
    fun core(c: Canvas, cx: Float, cy: Float, r: Float, u: Float, mode: CoreMode, t: Float, level: Float, p: Paint) {
        p.shader = null; p.maskFilter = null; noGlow(p); p.pathEffect = null
        p.strokeCap = Paint.Cap.BUTT
        val breathe = 0.5f + 0.5f * sin(t * 2f * PI.toFloat() / 3.6f)
        val lv = level.coerceIn(0f, 1f)
        // 기다릴 때는 레이더가 훑고, 생각할 때는 점 셋이 궤도를 돕니다.
        if (mode != CoreMode.LISTEN) {
            val rr = r * 1.32f
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, u); p.color = g(40)
            p.pathEffect = DashPathEffect(floatArrayOf(2f * u, 4f * u), 0f); c.drawCircle(cx, cy, rr, p); p.pathEffect = null
            if (mode == CoreMode.IDLE) {
                val a = (t * 360f / 4.5f) % 360f
                val sg = android.graphics.SweepGradient(cx, cy, intArrayOf(g(0), g(0), g(46), g(0)), floatArrayOf(0f, 0.86f, 0.995f, 1f))
                val mx = android.graphics.Matrix(); mx.setRotate(a, cx, cy); sg.setLocalMatrix(mx)
                p.style = Paint.Style.FILL; p.shader = sg; c.drawCircle(cx, cy, rr, p); p.shader = null
                val ar = Math.toRadians(a.toDouble())
                p.style = Paint.Style.STROKE; p.color = g(150)
                c.drawLine(cx + cos(ar).toFloat() * r * 1.02f, cy + sin(ar).toFloat() * r * 1.02f, cx + cos(ar).toFloat() * rr, cy + sin(ar).toFloat() * rr, p)
            } else {
                p.style = Paint.Style.FILL; p.color = g(L4); glow(p, 6f * u)
                for (k in 0 until 3) { val a = t * 2.2f + k * 2f * PI.toFloat() / 3f; c.drawCircle(cx + cos(a) * rr, cy + sin(a) * rr, 2.2f * u, p) }
                noGlow(p)
            }
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(L2)
        c.drawCircle(cx, cy, r, p)
        val out = (if (mode == CoreMode.LISTEN) 3f else 8f) * u
        p.color = g(L3); p.strokeWidth = max(1f, 1.4f * u)
        for (k in 0 until 4) {
            val a = k * PI.toFloat() / 2f; val co = cos(a); val si = sin(a)
            c.drawLine(cx + co * (r - 5f * u), cy + si * (r - 5f * u), cx + co * (r + out), cy + si * (r + out), p)
        }
        p.strokeWidth = max(1f, 0.9f * u)
        for (i in 0 until 60) {
            val a = i * PI.toFloat() / 30f; val ln = if (i % 5 == 0) 5f * u else 2.5f * u
            p.color = g(if (i % 5 == 0) L2 else L1)
            val co = cos(a); val si = sin(a)
            c.drawLine(cx + co * r * 0.86f, cy + si * r * 0.86f, cx + co * (r * 0.86f - ln), cy + si * (r * 0.86f - ln), p)
        }
        // 도는 호 두 개
        val spd = when (mode) { CoreMode.THINK -> 1.1f; CoreMode.LISTEN -> 0.35f; else -> 0.08f }
        val rot = t * spd * 360f
        p.color = g(L4); p.strokeWidth = max(1.6f, 2.6f * u); glow(p, 6f * u, 140)
        val ro = RectF(cx - r - 5f * u, cy - r - 5f * u, cx + r + 5f * u, cy + r + 5f * u)
        c.drawArc(ro, rot, 49f, false, p); c.drawArc(ro, rot + 180f, 49f, false, p)
        noGlow(p)
        // 안쪽 조각 고리
        val r0 = r * 0.48f; val r1 = r * 0.68f
        val o1 = RectF(cx - r1, cy - r1, cx + r1, cy + r1); val o0 = RectF(cx - r0, cy - r0, cx + r0, cy + r0)
        val spinIn = if (mode == CoreMode.THINK) -t * 1.6f * 180f / PI.toFloat() else 0f
        for (k in 0 until 6) {
            val a0 = k * 60f - 90f + 6f + spinIn
            val on = when (mode) {
                CoreMode.THINK -> if (floor(t * 6f).toInt() % 6 == k) 1f else 0.3f
                CoreMode.LISTEN -> 0.45f + 0.55f * lv
                else -> 0.35f + 0.35f * breathe
            }
            val seg = Path().apply { arcTo(o1, a0, 48f, true); arcTo(o0, a0 + 48f, -48f); close() }
            p.style = Paint.Style.FILL; p.color = g((60 * on).toInt()); c.drawPath(seg, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.1f * u); p.color = g((L2 + 100 * on).toInt()); c.drawPath(seg, p)
        }
        // 가운데 육각과 표식
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.8f * u); p.color = g(L4); glow(p, 8f * u, 170)
        c.drawPath(hex(cx, cy, r * 0.32f), p); noGlow(p)
        p.color = g(L4)
        when (mode) {
            CoreMode.LISTEN -> {
                val k = r * 0.32f
                p.style = Paint.Style.FILL
                c.drawRoundRect(RectF(cx - k * 0.2f, cy - k * 0.55f, cx + k * 0.2f, cy + k * 0.15f), k * 0.2f, k * 0.2f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.6f * u); p.strokeCap = Paint.Cap.ROUND
                c.drawArc(RectF(cx - k * 0.38f, cy - k * 0.48f, cx + k * 0.38f, cy + k * 0.28f), 18f, 144f, false, p)
                c.drawLine(cx, cy + k * 0.3f, cx, cy + k * 0.52f, p)
            }
            CoreMode.THINK -> {
                val k = r * 0.16f; val a = t * 3f
                val tri = Path()
                for (i in 0 until 3) { val bb = a + i * 2f * PI.toFloat() / 3f; val x = cx + k * cos(bb); val y = cy + k * sin(bb); if (i == 0) tri.moveTo(x, y) else tri.lineTo(x, y) }
                tri.close(); p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.6f * u); c.drawPath(tri, p)
            }
            else -> { p.style = Paint.Style.FILL; c.drawCircle(cx, cy, r * 0.1f * (0.85f + 0.3f * breathe), p) }
        }
        // 듣는 중: 소리 막대
        if (mode == CoreMode.LISTEN) {
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = max(1f, 1.5f * u)
            val n = 72; val base = r + 10f * u
            for (i in 0 until n) {
                val a = i * 2f * PI.toFloat() / n
                val wv = 0.5f + 0.5f * sin(i * 0.47f + t * 9f) * sin(i * 0.19f - t * 5f)
                val ln = r * (0.05f + 0.42f * lv * wv * wv + 0.04f)
                p.color = g((110 + 145 * wv).toInt())
                val co = cos(a); val si = sin(a)
                c.drawLine(cx + co * base, cy + si * base, cx + co * (base + ln), cy + si * (base + ln), p)
            }
        }
        // 생각 중: 거꾸로 도는 점선
        if (mode == CoreMode.THINK) {
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(L2 + 40)
            p.pathEffect = DashPathEffect(floatArrayOf(3f * u, 5f * u), -t * 40f * u)
            c.drawCircle(cx, cy, r * 0.78f, p); p.pathEffect = null
        }
        p.strokeCap = Paint.Cap.BUTT
    }

    /** 고리가 그려지는 반지름(바깥 막대·호까지). 자리 셈에 씁니다. */
    fun coreExtent(r: Float, u: Float, mode: CoreMode) = if (mode == CoreMode.LISTEN) r * 1.51f + 10f * u else r * 1.32f + 3f * u

    /** 작은 영문 표지(READY, LISTENING …). */
    fun kicker(c: Canvas, x: Float, y: Float, text: String, u: Float, center: Boolean, tp: TextPaint, techFace: Typeface) {
        tp.clearShadowLayer(); tp.shader = null
        tp.typeface = techFace; tp.textSize = 13f * u; tp.letterSpacing = 0.25f; tp.color = g(L2 + 30)
        val tw = tp.measureText(text)
        c.drawText(text, if (center) x - tw / 2f else x, y, tp)
        tp.letterSpacing = 0f
    }

    /** 쪽 레일: 세로 마디마다 한 쪽, 지금 쪽만 굵고 밝게. */
    fun rail(c: Canvas, x: Float, top: Float, bottom: Float, u: Float, at: Int, of: Int, p: Paint) {
        if (of < 2) return
        val gap = 4f * u
        val seg = (bottom - top - gap * (of - 1)) / of
        if (seg < 3f * u) return
        p.shader = null; p.style = Paint.Style.FILL
        for (i in 0 until of) {
            val y = top + i * (seg + gap)
            if (i == at) { p.color = g(L4); glow(p, 6f * u); c.drawRect(x - 1.5f * u, y, x + 1.5f * u, y + seg, p); noGlow(p) }
            else { p.color = g(if (i < at) L2 else L1); c.drawRect(x - 0.6f * u, y, x + 0.6f * u, y + seg, p) }
        }
    }

    /** 가로 그라데이션 띠(고른 줄). */
    fun band(c: Canvas, r: RectF, u: Float, p: Paint, marker: Boolean = true) {
        val cut = r.height() * 0.32f
        val path = Path().apply { moveTo(r.left + cut, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom - cut); lineTo(r.right - cut, r.bottom); lineTo(r.left, r.bottom); lineTo(r.left, r.top + cut); close() }
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(g(64), g(6)), null, Shader.TileMode.CLAMP)
        c.drawPath(path, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.5f * u); p.color = g(L4); glow(p, 7f * u, 130)
        c.drawPath(path, p); noGlow(p)
        if (!marker) return
        p.style = Paint.Style.FILL
        val cy = r.centerY()
        c.drawPath(Path().apply { moveTo(r.left - 12f * u, cy - 5f * u); lineTo(r.left - 5f * u, cy); lineTo(r.left - 12f * u, cy + 5f * u); close() }, p)
    }


    // ---- 연결 사슬과 이어짐 ----

    /** 사슬이 차지하는 높이. */
    fun chainH(u: Float) = 46f * u

    /**
     * 연결 단계 사슬: 마디마다 육각, 끝난 마디는 채워져 ✓, 지금 마디는 호가 돌고, 막힌 마디는 깜박이며 !.
     * 지금 마디로 가는 줄 위로는 점이 흘러갑니다(이어 보는 중).
     */
    fun chain(c: Canvas, x0: Float, x1: Float, y: Float, labels: List<String>, at: Int, bad: Int, u: Float, t: Float, p: Paint, tp: TextPaint) {
        val n = labels.size; if (n < 2) return
        val inset = 26f * u
        val r = 8.5f * u
        val cy = y + 12f * u
        val xs = FloatArray(n) { x0 + inset + (x1 - x0 - 2 * inset) * it / (n - 1) }
        p.shader = null; noGlow(p); p.pathEffect = null; p.strokeCap = Paint.Cap.ROUND
        for (i in 1 until n) {
            val a = xs[i - 1] + r + 3f * u; val b = xs[i] - r - 3f * u
            p.style = Paint.Style.STROKE
            when {
                i < at && (bad < 0 || i <= bad - 1) -> { p.strokeWidth = max(1.2f, 1.6f * u); p.color = g(L3); c.drawLine(a, cy, b, cy, p) }
                i == at && bad < 0 -> {
                    p.strokeWidth = max(1f, u); p.color = g(L1); c.drawLine(a, cy, b, cy, p)
                    p.style = Paint.Style.FILL; p.color = g(L4); glow(p, 5f * u)
                    for (k in 0 until 3) { val ph = ((t * 0.9f + k / 3f) % 1f); c.drawCircle(a + (b - a) * ph, cy, 1.8f * u, p) }
                    noGlow(p)
                }
                else -> {
                    p.strokeWidth = max(1f, u); p.color = g(L1)
                    p.pathEffect = DashPathEffect(floatArrayOf(3f * u, 4f * u), 0f); c.drawLine(a, cy, b, cy, p); p.pathEffect = null
                }
            }
        }
        val pulse = 0.5f + 0.5f * abs(sin(t * PI.toFloat() * 1.4f))
        for (i in 0 until n) {
            val x = xs[i]
            val hx = hex(x, cy, r)
            val done = i < at && (bad < 0 || i < bad)
            val now = i == at && bad < 0
            val broke = i == bad
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1.2f, 1.5f * u)
            when {
                done -> {
                    p.style = Paint.Style.FILL; p.color = g(225); c.drawPath(hx, p)
                    p.style = Paint.Style.STROKE; p.color = 0xFF000000.toInt(); p.strokeWidth = max(1.4f, 1.8f * u)
                    c.drawPath(Path().apply { moveTo(x - r * 0.42f, cy); lineTo(x - r * 0.1f, cy + r * 0.32f); lineTo(x + r * 0.45f, cy - r * 0.34f) }, p)
                }
                now -> {
                    p.color = g(L4); glow(p, 7f * u, 160); c.drawPath(hx, p); noGlow(p)
                    p.style = Paint.Style.FILL; c.drawCircle(x, cy, r * 0.28f * (0.7f + 0.5f * pulse), p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(200)
                    val o = RectF(x - r * 1.6f, cy - r * 1.6f, x + r * 1.6f, cy + r * 1.6f)
                    c.drawArc(o, t * 300f, 80f, false, p); c.drawArc(o, t * 300f + 180f, 80f, false, p)
                }
                broke -> {
                    p.color = g((L4 * (0.45f + 0.55f * pulse)).toInt()); c.drawPath(hx, p)
                    p.style = Paint.Style.FILL; c.drawRect(x - 0.9f * u, cy - r * 0.5f, x + 0.9f * u, cy + r * 0.12f, p); c.drawCircle(x, cy + r * 0.38f, 1.1f * u, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, u)
                    c.drawCircle(x, cy, r * (1.4f + 0.3f * pulse), p)
                }
                else -> { p.color = g(L1 + 20); c.drawPath(hx, p) }
            }
            tp.clearShadowLayer(); tp.typeface = if (now || broke) medium else sans; tp.textSize = 12.5f * u
            tp.color = g(when { broke -> L4; now -> L4; done -> L3 - 20; else -> L2 })
            val lw = tp.measureText(labels[i])
            c.drawText(labels[i], x - lw / 2f, y + 40f * u, tp)
        }
        p.strokeCap = Paint.Cap.BUTT
    }

    /** 이어짐: 고리 셋이 퍼지고, 육각 안에 ✓ 이 그려집니다. [age] 는 이 화면이 뜬 뒤 지난 밀리초. */
    fun success(c: Canvas, cx: Float, cy: Float, r: Float, u: Float, age: Float, t: Float, p: Paint) {
        p.shader = null; noGlow(p); p.pathEffect = null
        for (k in 0 until 3) {
            val ph = ((age / 1400f) - k * 0.22f)
            val e = ((ph % 1f) + 1f) % 1f
            if (ph < 0f) continue
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.4f * u * (1f - e)); p.color = g((200 * (1f - e)).toInt())
            c.drawCircle(cx, cy, r * (0.9f + 0.9f * e), p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 1.2f * u); p.color = g(L2)
        c.drawCircle(cx, cy, r, p)
        p.color = g(L1)
        for (i in 0 until 48) { val a = i * PI.toFloat() / 24f; val co = cos(a); val si = sin(a); c.drawLine(cx + co * r * 0.86f, cy + si * r * 0.86f, cx + co * (r * 0.86f - 3f * u), cy + si * (r * 0.86f - 3f * u), p) }
        p.color = g(L4); p.strokeWidth = max(1.6f, 2.6f * u); glow(p, 6f * u, 150)
        val ro = RectF(cx - r - 5f * u, cy - r - 5f * u, cx + r + 5f * u, cy + r + 5f * u)
        val grow = ease(age / 600f) * 360f
        c.drawArc(ro, -90f, grow, false, p)
        noGlow(p)
        val hr = r * 0.52f
        p.style = Paint.Style.FILL; p.color = g(36); c.drawPath(hex(cx, cy, hr), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1.4f, 2f * u); p.color = g(L4); glow(p, 9f * u, 180); c.drawPath(hex(cx, cy, hr), p)
        // ✓ 를 왼쪽부터 그립니다.
        val k = ease((age - 250f) / 380f)
        if (k > 0f) {
            val ax = cx - hr * 0.42f; val ay = cy + hr * 0.02f; val bx = cx - hr * 0.1f; val by = cy + hr * 0.34f; val ex = cx + hr * 0.46f; val ey = cy - hr * 0.32f
            val l1 = 0.35f
            p.strokeWidth = max(2f, 3.2f * u); p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            val path = Path().apply {
                moveTo(ax, ay)
                if (k < l1) lineTo(ax + (bx - ax) * (k / l1), ay + (by - ay) * (k / l1))
                else { lineTo(bx, by); val q = (k - l1) / (1f - l1); lineTo(bx + (ex - bx) * q, by + (ey - by) * q) }
            }
            c.drawPath(path, p); p.strokeCap = Paint.Cap.BUTT
        }
        noGlow(p)
    }

    val clock by lazy { SimpleDateFormat("HH:mm", Locale.KOREA) }

    /** 처음 열 때 0→1 로 차오르는 값(감속). */
    fun ease(x: Float): Float { val k = x.coerceIn(0f, 1f); return 1f - (1f - k) * (1f - k) }
}

/**
 * 모든 Glim 앱의 렌즈 테두리. 머리줄·괄호·옆 레일·아래 독을 그리고, 글자 자리는 [LensActivity] 의 글자들이 씁니다.
 * [track] 한 글자에 "▸ 고른 줄"이 있으면 그 줄 뒤에 빛 띠를 깔고, 고른 줄이 바뀌면 띠가 미끄러져 따라갑니다.
 */
class HudFrame(ctx: Context) : View(ctx), Hud.Live {

    var head = ""; set(v) { if (field != v) { field = v; invalidate() } }
    var foot = ""; set(v) { if (field != v) { field = v; relayout(); invalidate() } }
    var hot = false; set(v) { if (field != v) { field = v; invalidate(); kick() } }
    /** 일하는 중이면 표지 둘레에 호가 돌고, 머리줄 눈금 위로 막대가 오갑니다. */
    var working = false; set(v) { if (field != v) { field = v; invalidate(); kick() } }
    /** 위·아래 테두리가 차지하는 높이가 바뀌면(독 줄 수) 글자 자리를 맞추라고 알립니다. */
    var onInsets: ((top: Int, bottom: Int) -> Unit)? = null
    /** 글자 크기 배율(독 글자). */
    var scale = 1f; set(v) { if (field != v) { field = v; relayout(); invalidate() } }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val techFace = Hud.tech(ctx)
    private val born = System.currentTimeMillis()
    private var lastInsets = -1 to -1

    private class Band(val tv: android.widget.TextView) { var y = Float.NaN; var h = 0f; var target = Float.NaN }
    private val bands = ArrayList<Band>()
    private val here = IntArray(2)
    private val there = IntArray(2)

    private val u get() = Hud.unit(width, height)

    private val tick = object : Runnable {
        override fun run() {
            Hud.Status.update(context)
            invalidate()
            postDelayed(this, if (animating()) 33L else 1000L)
        }
    }

    override fun kick() { removeCallbacks(tick); if (isAttachedToWindow) post(tick) }

    /** 이 글자에 "▸ " 로 시작하는 고른 줄이 있으면 그 줄에 빛 띠를 깝니다. */
    fun track(tv: android.widget.TextView) { if (bands.none { it.tv === tv }) bands.add(Band(tv)) }

    private fun moving() = bands.any { !it.y.isNaN() && !it.target.isNaN() && abs(it.y - it.target) > 0.5f }

    private fun animating(): Boolean {
        val now = System.currentTimeMillis()
        val t = now - born
        return t < 900 || working || Hud.Work.busy || Hud.Work.live(now) >= 0f || hot || Hud.head(head).alert ||
            (t % SWEEP_EVERY) < SWEEP_MS || Hud.Touch.busy(now) || moving()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Hud.Status.update(context, force = true); Hud.Touch.watch(this); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); relayout() }

    private fun dock() = Hud.dock(width.toFloat(), height.toFloat(), u, foot, scale, tp)

    private fun relayout() {
        if (width <= 0) return
        val top = Hud.topH(u).toInt()
        val bottom = (height - dock().contentBottom).toInt().coerceAtLeast((14f * u).toInt())
        if (lastInsets != top to bottom) { lastInsets = top to bottom; onInsets?.invoke(top, bottom) }
    }

    /** 고른 줄의 글자 위치. 목록 꼴(고른 줄 하나 + 빈칸 두 개로 시작하는 줄)일 때만. */
    private fun picked(text: String): Int {
        var at = -1; var marks = 0; var plain = false; var start = 0
        for (line in text.split('\n')) {
            if (line.startsWith("▸ ")) { marks++; at = start }
            else if (line.startsWith("  ")) plain = true
            start += line.length + 1
        }
        return if (marks == 1 && plain) at else -1
    }

    private fun drawBands(c: Canvas, u: Float) {
        if (bands.isEmpty()) return
        getLocationInWindow(here)
        for (b in bands) {
            val tv = b.tv
            val lay = tv.layout
            val at = if (tv.isShown && lay != null) picked(tv.text.toString()) else -1
            if (at < 0 || lay == null) { b.y = Float.NaN; b.target = Float.NaN; continue }
            tv.getLocationInWindow(there)
            val ox = (there[0] - here[0]).toFloat() + tv.totalPaddingLeft
            val oy = (there[1] - here[1]).toFloat() + tv.totalPaddingTop
            val ln = lay.getLineForOffset(at)
            val base = lay.getLineBaseline(ln).toFloat()
            val ts = tv.textSize
            val top = oy + base - ts * 1.02f
            b.h = ts * 1.42f
            b.target = top
            b.y = if (b.y.isNaN()) top else b.y + (top - b.y) * 0.38f
            val right = min(ox + tv.width - tv.totalPaddingLeft - tv.totalPaddingRight + 6f * u, width - 12f * u)
            Hud.band(c, RectF(ox - 6f * u, b.y, right, b.y + b.h), u, p, marker = false)
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val u = u
        val now = System.currentTimeMillis()
        val age = (now - born).toFloat()
        val t = (now % 3_600_000L) / 1000f
        val boot = Hud.ease(age / 600f)
        val phase = (now % SWEEP_EVERY).toFloat()
        val scan = if (age < 800) age / 800f else if (phase < SWEEP_MS) phase / SWEEP_MS else -1f
        val alert = hot || Hud.head(head).alert
        val d = dock()
        Hud.frameTop(c, w, h, u, head, alert, working || Hud.Work.busy, t, boot, scan, p, tp, techFace, live = Hud.Work.live(now))
        Hud.rails(c, w, u, Hud.topH(u), d.contentBottom, p)
        drawBands(c, u)
        Hud.drawDock(c, w, u, d, alert, t, Hud.ease((age - 150f) / 500f), p, tp)
    }

    companion object {
        private const val SWEEP_EVERY = 8000L
        private const val SWEEP_MS = 1000L
    }
}
