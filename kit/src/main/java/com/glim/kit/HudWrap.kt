package com.glim.kit

import android.app.Activity
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * 자기 레이아웃을 쓰는 앱(LensActivity 를 잇지 않는 앱)에 같은 HUD 를 입힙니다. setContentView 다음에 한 줄:
 *
 *     HudWrap.attach(this)
 *
 * 하는 일:
 *  - 레이아웃 뒤에 [HudFrame] 을 깔고, id 가 head·foot·clock 인 글자와 1dp 가로줄은 감춥니다.
 *  - head·foot 글자가 바뀌면 HUD 머리줄과 아래 독으로 옮깁니다("▲ " 로 시작하면 경고 모양).
 *  - id 가 title 인 글자는 굵은 산세리프에 빛을 줍니다.
 *  - 나머지 글자는 줄을 맞춘 표(빈칸 둘 이상·탭·선 글자)일 때만 고정폭, 아니면 산세리프로 바꿉니다.
 *  - 글자 자리의 위아래 여백을 HUD 테두리에 맞춥니다.
 */
object HudWrap {

    private val ALIGNED = Regex("  |\\t|[│┃─━]")

    fun attach(a: Activity): HudFrame? {
        LensActivity.guard(a)
        // 지난번에 멈춘 까닭이 있으면 짧게 알립니다.
        LensActivity.crashNote(a).takeIf { it.isNotEmpty() }?.let { n ->
            android.widget.Toast.makeText(a, "지난번에 멈췄습니다: $n", android.widget.Toast.LENGTH_LONG).show()
        }
        val content = a.findViewById<FrameLayout>(android.R.id.content) ?: return null
        val root = content.getChildAt(0) ?: return null
        fun id(name: String): View? {
            val i = a.resources.getIdentifier(name, "id", a.packageName)
            return if (i != 0) root.findViewById(i) else null
        }
        val head = id("head") as? TextView
        val foot = id("foot") as? TextView
        val title = id("title") as? TextView
        val clock = id("clock")

        content.setBackgroundColor(0xFF000000.toInt())
        root.setBackgroundColor(0)
        val frame = HudFrame(a)
        content.addView(frame, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val label = try { a.packageManager.getApplicationLabel(a.applicationInfo).toString() } catch (_: Throwable) { "" }
        frame.head = head?.text?.toString()?.ifBlank { null } ?: label
        frame.foot = Keys.holdWords(foot?.text?.toString().orEmpty())

        head?.let { v -> v.visibility = View.GONE; v.addTextChangedListener(watch { frame.head = it.ifBlank { label }; frame.hot = it.trimStart().startsWith("▲") }) }
        foot?.let { v -> v.visibility = View.GONE; v.addTextChangedListener(watch { frame.foot = Keys.holdWords(it) }) }
        clock?.visibility = View.GONE
        // 감춘 글자를 앱이 다시 보이게 하더라도 HUD 가 그리므로 계속 감춥니다.
        for (v in listOfNotNull(head, foot, clock)) v.viewTreeObserver.addOnGlobalLayoutListener { if (v.visibility != View.GONE) v.visibility = View.GONE }

        val density = a.resources.displayMetrics.density
        walk(root) { v ->
            val lp = v.layoutParams
            if (v.javaClass == View::class.java && lp != null && lp.height in 1..(4 * density).toInt()) v.visibility = View.GONE
            if (v is TextView && v !== head && v !== foot && v !== clock) {
                val sp = v.textSize / (a.resources.displayMetrics.density * a.resources.configuration.fontScale)
                if (v === title) {
                    v.typeface = Hud.bold
                    if (sp < 20f) v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
                    v.setShadowLayer(10f, 0f, 0f, 0x666EF7A0)
                } else if (sp >= 28f) {
                    // 큰 숫자(거리·시각 같은)는 기술 글꼴로 빛나게
                    v.typeface = Hud.tech(a); v.letterSpacing = 0.04f
                    v.setShadowLayer(14f, 0f, 0f, 0x996EF7A0.toInt())
                } else {
                    face(v)
                    frame.track(v)
                    v.addTextChangedListener(watch { face(v); frame.invalidate() })
                }
            }
        }

        try { feel(a) } catch (_: Throwable) {}

        val side0 = root.paddingLeft
        frame.onInsets = { t, b ->
            val side = maxOf(side0, (Hud.unit(frame.width, frame.height) * 24f).toInt())
            root.setPadding(side, t, side, b)
        }
        return frame
    }

    /**
     * 손짓 반응: 앱의 손짓 처리는 그대로 두고, 창으로 들어오는 키만 엿봐 아래 단추를 번쩍이게 합니다.
     * 길게 누르기는 앱마다 기준이 달라 차오름만 보이고, 뗄 때 길었으면 메뉴 단추를 번쩍입니다.
     */
    private fun feel(a: Activity) {
        val w = a.window ?: return
        val inner = w.callback ?: return
        var downAt = 0L
        val burst = Keys.Burst()
        val gate = Keys.TapGate()
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        var tapCode = 0
        var swallowing = false
        var px = 0f; var py = 0f; var pt = 0L
        // 화면 밖 패드(터치패드·터치 내비게이션)의 움직임을 앱이 알아듣는 방향키로 바꿔 넘깁니다.
        fun key(code: Int) {
            val t = android.os.SystemClock.uptimeMillis()
            inner.dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, code, 0))
            inner.dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_UP, code, 0))
        }
        fun pad(e: android.view.MotionEvent): Boolean {
            val src = e.source
            val isPad = (src and android.view.InputDevice.SOURCE_TOUCHPAD) == android.view.InputDevice.SOURCE_TOUCHPAD ||
                (src and android.view.InputDevice.SOURCE_TOUCH_NAVIGATION) == android.view.InputDevice.SOURCE_TOUCH_NAVIGATION
            if (!isPad) return false
            fun min(axis: Int): Float { val r = try { e.device?.getMotionRange(axis, src)?.range ?: 0f } catch (_: Throwable) { 0f }; return if (r > 0f) r * 0.14f else 60f }
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { px = e.x; py = e.y; pt = e.eventTime; Hud.Touch.press() }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = e.x - px; val dy = e.y - py
                    val horiz = kotlin.math.abs(dx) / min(android.view.MotionEvent.AXIS_X) >= kotlin.math.abs(dy) / min(android.view.MotionEvent.AXIS_Y)
                    val d = if (horiz) dx else dy; val m = min(if (horiz) android.view.MotionEvent.AXIS_X else android.view.MotionEvent.AXIS_Y)
                    val quick = e.eventTime - pt < 700
                    when {
                        quick && d > m -> { Hud.Touch.fire(HudText.Gesture.FWD); key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
                        quick && d < -m -> { Hud.Touch.fire(HudText.Gesture.PREV); key(android.view.KeyEvent.KEYCODE_DPAD_LEFT) }
                        else -> { Hud.Touch.fire(HudText.Gesture.TAP); key(android.view.KeyEvent.KEYCODE_DPAD_CENTER) }
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> Hud.Touch.release()
            }
            return true
        }
        w.callback = java.lang.reflect.Proxy.newProxyInstance(
            android.view.Window.Callback::class.java.classLoader, arrayOf(android.view.Window.Callback::class.java)
        ) { _, m, args ->
            if (m.name == "dispatchGenericMotionEvent" && args != null && args[0] is android.view.MotionEvent) {
                val handled = try { pad(args[0] as android.view.MotionEvent) } catch (_: Throwable) { false }
                if (handled) return@newProxyInstance true
            }
            if (m.name == "dispatchKeyEvent" && args != null && args[0] is android.view.KeyEvent) {
                val e = args[0] as android.view.KeyEvent
                // 쓸기 한 번에 오는 여러 방향 키는 한 번만 앱에 넘깁니다(로키드).
                if (!burst.accept(e.keyCode, e.action == android.view.KeyEvent.ACTION_DOWN, e.repeatCount, e.eventTime)) return@newProxyInstance true
                val down = e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0
                val up = e.action == android.view.KeyEvent.ACTION_UP
                val act = try { Keys.meaning(e) } catch (_: Throwable) { null }
                // 톡은 잠깐 미뤘다가 넘깁니다: 쓸려고 손을 대는 순간 오는 확인 키에 바로 골라지지 않게(로키드).
                if (act == Keys.Act.TAP && e.keyCode != android.view.KeyEvent.KEYCODE_BACK) {
                    if (down) { downAt = e.eventTime; Hud.Touch.press(); swallowing = true }
                    if (up && swallowing) {
                        swallowing = false
                        if (e.eventTime - downAt >= Hud.Touch.holdMs) { Hud.Touch.fire(HudText.Gesture.HOLD); key(e.keyCode) }
                        else if (gate.double(e.eventTime)) {
                            // 두 번 톡 = 길게 누르기: 앱에는 확인 키를 0.65초 누른 것으로 넘깁니다(로키드는 길게 누르기가 앱에 오지 않음).
                            Hud.Touch.fire(HudText.Gesture.HOLD)
                            val code = e.keyCode; val t = android.os.SystemClock.uptimeMillis()
                            try { inner.dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, code, 0)) } catch (_: Throwable) {}
                            ui.postDelayed({ try { inner.dispatchKeyEvent(android.view.KeyEvent(t, t + 650, android.view.KeyEvent.ACTION_UP, code, 0)) } catch (_: Throwable) {} }, 650)
                        }
                        else if (gate.tap(e.eventTime)) {
                            tapCode = e.keyCode
                            ui.postDelayed({ if (gate.due()) { Hud.Touch.fire(HudText.Gesture.TAP); try { key(tapCode) } catch (_: Throwable) {} } }, gate.waitMs)
                        } else Hud.Touch.release()
                    }
                    return@newProxyInstance true
                }
                if ((act == Keys.Act.NEXT || act == Keys.Act.PREV) && down && gate.swipe(e.eventTime)) Hud.Touch.release()
                try {
                    if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (up) Hud.Touch.fire(HudText.Gesture.BACK) }
                    else when (Keys.meaning(e)) {
                        Keys.Act.TAP -> {
                            if (down) { downAt = e.eventTime; Hud.Touch.press() }
                            if (up) Hud.Touch.fire(if (e.eventTime - downAt >= Hud.Touch.holdMs) HudText.Gesture.HOLD else HudText.Gesture.TAP)
                        }
                        Keys.Act.NEXT -> if (down) Hud.Touch.fire(HudText.Gesture.FWD)
                        Keys.Act.PREV -> if (down) Hud.Touch.fire(HudText.Gesture.PREV)
                        null -> {}
                    }
                } catch (_: Throwable) {}
            }
            try {
                if (args == null) m.invoke(inner) else m.invoke(inner, *args)
            } catch (e: java.lang.reflect.InvocationTargetException) {
                val cause = e.targetException ?: e
                // 손짓 처리에서 난 문제는 그 한 번만 버리고 앱은 둡니다(까닭은 적어 두어 다음에 열 때 보입니다).
                if (m.name.startsWith("dispatch") && m.returnType == java.lang.Boolean.TYPE) {
                    android.util.Log.e("glim", "손짓 처리에서 문제", cause)
                    try {
                        a.getSharedPreferences("glim.crash", android.content.Context.MODE_PRIVATE).edit()
                            .putString("last", "손짓 처리 · ${cause.javaClass.simpleName}: ${(cause.message ?: "").take(90)}").apply()
                    } catch (_: Throwable) {}
                    true
                } else throw cause
            }
        } as android.view.Window.Callback
    }

    private fun face(v: TextView) {
        val mono = ALIGNED.containsMatchIn(v.text ?: "")
        val want = if (mono) Typeface.MONOSPACE else Hud.sans
        if (v.typeface != want) v.typeface = want
    }

    private fun walk(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f)
    }

    private fun watch(f: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { f(s?.toString().orEmpty()) }
    }
}
