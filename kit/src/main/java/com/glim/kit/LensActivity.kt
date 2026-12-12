package com.glim.kit

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 렌즈 한 장과 그 위의 손짓. 모든 Glim 앱이 이것을 이어받습니다.
 *
 * 화면은 다섯 자리뿐입니다: 머리줄, 제목, 큰 글자, 본문, 발줄. 검은색은 도파관에서
 * 투명하므로 바탕을 채우지 않고, 바뀐 글자만 다시 그립니다.
 *
 * 손짓은 넷입니다: 탭, 앞으로 쓸기, 뒤로 쓸기, 길게. 로키드 안경이 어떤 키를 보내는지
 * 공개된 표가 없어서, 모르는 입력이 세 번 이어지면 '입력 배우기'가 저절로 열립니다.
 * 길게 누르기는 키를 뗄 때가 아니라 누르고 있는 동안 스스로 잽니다 — 기기가 반복 키를
 * 보내든 말든 똑같이 동작합니다.
 */
abstract class LensActivity : Activity() {

    companion object {
        const val LENS = 0xFF6EF7A0.toInt()
        const val DIM = 0xFF3F9E68.toInt()
        const val HOT = 0xFFFFF0AD.toInt()
        const val RULE = 0xFF1E4F34.toInt()
        const val HOLD_MS = 550L

        @Volatile private var guarded = false
        /** 지금 떠 있는 렌즈 화면. 뒷일에서 난 문제를 렌즈에 알립니다. */
        @Volatile private var onBackground: ((String) -> Unit)? = null

        /**
         * 앱이 멈추면 그 까닭을 적어 두고(다음에 열 때 렌즈에 한 번 보여 줌), 화면 밖 일에서 난 문제는 앱을 끄지 않습니다.
         */
        fun guard(ctx: Context) {
            if (guarded) return
            guarded = true
            val app = ctx.applicationContext
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try {
                    val top = e.stackTrace.firstOrNull { it.className.startsWith("com.glim") }?.let { " @ ${it.fileName}:${it.lineNumber}" }.orEmpty()
                    app.getSharedPreferences("glim.crash", Context.MODE_PRIVATE).edit()
                        .putString("last", "${e.javaClass.simpleName}: ${(e.message ?: "").take(90)}$top (${t.name})").commit()
                } catch (_: Throwable) {}
                // 화면 스레드가 아닌 곳(받아 오기·녹음 같은)에서 난 문제는 그 일만 멈추고 앱은 둡니다.
                if (t !== android.os.Looper.getMainLooper().thread) {
                    android.util.Log.e("glim", "뒷일 ${t.name} 멈춤", e)
                    try { app.getSharedPreferences("glim.crash", Context.MODE_PRIVATE).edit().remove("last").apply() } catch (_: Throwable) {}
                    val say = onBackground
                    if (say != null) android.os.Handler(android.os.Looper.getMainLooper()).post { say("${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}") }
                    return@setDefaultUncaughtExceptionHandler
                }
                prev?.uncaughtException(t, e)
            }
        }

        fun crashNote(ctx: Context): String {
            val sp = ctx.getSharedPreferences("glim.crash", Context.MODE_PRIVATE)
            val s = sp.getString("last", "").orEmpty()
            if (s.isNotEmpty()) sp.edit().remove("last").apply()
            return s
        }
        private val ALIGNED = Regex("  |\t|[│┃─━]")
        private const val SWIPE_PX = 60f
        private const val SWIPE_MS = 700L
        private const val RAW_MAX = 60
        private const val ASK_PERMS = 4711
    }

    protected val ui = Handler(Looper.getMainLooper())

    private lateinit var vHead: TextView
    private lateinit var vTitle: TextView
    private lateinit var vBig: TextView
    private lateinit var vBody: TextView
    private lateinit var vFoot: TextView
    /** 본문 자리. 그림을 그리는 앱은 여기에 자기 View 를 얹습니다. */
    protected lateinit var canvas: FrameLayout

    // ---- 앱이 채우는 것 ----

    /** 지금 상태를 렌즈에 그립니다. */
    protected abstract fun draw()
    protected open fun tap() {}
    protected open fun next() {}
    protected open fun prev() {}
    protected open fun hold() {}
    protected open fun digit(d: Int) {}
    /** 뒤로 가기 키. 앱 안에서 처리했으면 true, 아니면 앱을 닫습니다. */
    protected open fun back(): Boolean = false

    // ---- 화면 ----

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        guard(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(build())
        onBackground = { d -> if (!isFinishing) oops("하던 일이 멈췄습니다", "$d\n뒤로 가서 다시 해 보세요.") }
        Nod.onSign = { s -> ui.post { Hud.Touch.fire(if (s == Nod.Sign.YES) HudText.Gesture.NOD else HudText.Gesture.SHAKE) } }
        // 지난번에 앱이 멈췄다면 까닭을 한 번 보여 줍니다(사진으로 알려 주면 바로 고칠 수 있게).
        val last = crashNote(this)
        if (last.isNotEmpty()) ui.postDelayed({ if (modal == null) oops("지난번에 앱이 멈췄습니다", last) }, 900)
        // 처음 연 앱이면 쓰는 법을 한 번 보여 줍니다(톡톡 › 도구 › 쓰는 법에서 다시 봅니다).
        else if (guide != null) try {
            val p = getSharedPreferences("glim.guide", MODE_PRIVATE)
            if (!p.getBoolean("seen", false)) { p.edit().putBoolean("seen", true).apply(); ui.postDelayed({ if (modal == null && !isFinishing) howTo() }, 1200) }
        } catch (_: Throwable) {}
    }

    /** 이 앱의 쓰는 법(소개 사이트의 앱 설명과 같은 글). 없으면 null. */
    private val guide: Guides.Guide? by lazy { Guides.of(packageName.substringAfterLast('.')) }

    /** 쓰는 법: 무엇을 하는 앱인지 · 처음 준비 · 손짓 · 문제가 생기면. 쓸기로 넘기고 톡이나 뒤로로 닫습니다. */
    protected fun howTo() {
        val g = guide
        val pages = ArrayList<Triple<String, String, String>>()
        if (g != null) pages.add(Triple(g.name, "무엇을 하나요", g.what + if (g.need.isNotEmpty()) "\n\n준비: " + g.need else ""))
        pages.add(Triple("손짓", "모든 Glim 앱이 같습니다",
            "톡: 시작·고르기\n쓸기: 옮기기·넘기기\n두 번 톡(톡톡): 길게 누르기 대신 — 도구·더 보기\n뒤로: 닫기·그만\n\n렌즈 아래 단추 줄이 지금 할 수 있는 일입니다."))
        pages.add(Triple("잘 안 되면", "이렇게 해 보세요",
            "톡톡 › 손짓 확인: 손짓이 어떻게 들어오는지\n톡톡 › 마이크 맞추기: 말이 빈 글로 받아 적힐 때\nAI 설정: 휴대폰으로 glim.oddunit.co.kr/setup\n\n렌즈 화면을 사진으로 찍어 pengbase.team@gmail.com 으로 보내 주시면 고칩니다."))
        var at = 0
        open(object : Modal {
            override fun draw() {
                val (t, sub, body) = pages[at]
                paint("◆ 쓰는 법 · ${at + 1}/${pages.size} · $t", sub, body, if (at < pages.size - 1) "쓸기: 다음 · 톡: 닫기" else "톡: 닫기 · 뒤로 쓸기: 앞")
            }
            override fun next() { if (at < pages.size - 1) { at++; draw() } }
            override fun prev() { if (at > 0) { at--; draw() } }
            override fun tap() { close() }
        })
    }

    // ---- 문제가 생겼을 때 ----

    /** 손짓·되풀이 일에서 생긴 문제를 받아 앱이 꺼지지 않게 합니다. 렌즈에 까닭을 띄우고, 톡 하면 원래 화면으로. */
    protected fun safe(where: String, run: () -> Unit) {
        try { run() } catch (e: Throwable) {
            android.util.Log.e("glim", "$where 에서 문제", e)
            oopsN++
            if (oopsN > 6) throw e
            oops("잠깐 문제가 생겼습니다", "${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}\n($where)")
        }
    }
    private var oopsN = 0

    private fun oops(title: String, detail: String) {
        try {
            open(object : Modal {
                override fun draw() = paint("▲ ${appName()}", title, detail + "\n\n앱은 계속 씁니다.", "탭: 계속하기 · 뒤로: 닫기", hot = true)
                override fun tap() { close() }
            })
        } catch (_: Throwable) {}
    }

    private fun appName(): String = try { packageManager.getApplicationLabel(applicationInfo).toString() } catch (_: Throwable) { "Glim" }

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun text(size: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false
    }


    private lateinit var root: LinearLayout
    /** 렌즈 테두리(머리줄·괄호·단추). 모든 앱이 같은 HUD 를 씁니다. */
    protected lateinit var frame: HudFrame
    private var insetTop = 0
    private var insetBottom = 0
    private val chrome = ArrayList<View>()
    private var wantBare = false

    /**
     * 글자 자리를 걷어 내고 렌즈 전체를 그림판([canvas])에 내어 줍니다. 세상에 그림을 겹쳐 그리는 앱이 씁니다.
     * 고르기나 입력 배우기가 뜨는 동안에는 글자 자리가 잠깐 돌아옵니다.
     */
    protected fun bare(on: Boolean) { wantBare = on; applyBare(on && modal == null) }

    private fun applyBare(on: Boolean) {
        for (v in chrome) v.visibility = if (on) View.GONE else View.VISIBLE
        vBody.visibility = if (on) View.GONE else View.VISIBLE
        frame.visibility = if (on) View.GONE else View.VISIBLE
        pad(on)
        (canvas.layoutParams as LinearLayout.LayoutParams).topMargin = if (on) 0 else dp(4f)
        canvas.requestLayout()
    }

    private fun pad(bare: Boolean) {
        if (bare) root.setPadding(0, 0, 0, 0)
        else { val side = maxOf(dp(18f), (Hud.unit(frame.width, frame.height) * 24f).toInt()); root.setPadding(side, insetTop, side, insetBottom) }
    }

    /** 오래 걸리는 일을 하는 동안 머리줄 표지 둘레에 호를 돌립니다. */
    protected fun working(on: Boolean) { frame.working = on }

    private fun build(): View {
        val holder = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        frame = HudFrame(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(48f), dp(18f), dp(44f))
            isFocusable = true; isFocusableInTouchMode = true
        }
        frame.onInsets = { t, b -> insetTop = t; insetBottom = b; pad(wantBare && modal == null) }
        Hud.Touch.holdMs = HOLD_MS
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val fill = LinearLayout.LayoutParams.MATCH_PARENT

        // 머리줄과 발줄은 HUD 테두리가 그립니다. 글자 자리는 남겨 두되 보이지 않게 둡니다(앱이 읽어 갈 수 있게).
        vHead = text(13f, DIM).apply { isSingleLine = true; visibility = View.GONE }
        vTitle = text(20f, LENS, bold = true).apply { maxLines = 2; typeface = Hud.bold; setShadowLayer(10f, 0f, 0f, 0x666EF7A0) }
        vBig = BigText().apply { gravity = Gravity.CENTER; isSingleLine = true; visibility = View.GONE }
        vBody = text(17f, Hud.alpha(LENS, Hud.L3)).apply { setLineSpacing(0f, 1.32f); typeface = Hud.sans }
        // 본문을 만든 다음에 띠가 따라가게 겁니다(만들기 전에 걸면 앱이 켜지자마자 멈춥니다).
        frame.track(vBody)
        vFoot = text(13f, DIM).apply { maxLines = 2; visibility = View.GONE }
        canvas = FrameLayout(this)
        canvas.addView(vBody, FrameLayout.LayoutParams(fill, fill))

        root.addView(vTitle, LinearLayout.LayoutParams(fill, wrap))
        root.addView(vBig, LinearLayout.LayoutParams(fill, wrap).apply { topMargin = dp(4f); bottomMargin = dp(6f) })
        root.addView(canvas, LinearLayout.LayoutParams(fill, 0, 1f).apply { topMargin = dp(4f) })
        holder.addView(frame, FrameLayout.LayoutParams(fill, fill))
        holder.addView(root, FrameLayout.LayoutParams(fill, fill))
        return holder
    }

    private fun put(v: TextView, s: String) { if (v.text.toString() != s) v.text = s }

    /** 큰 숫자: 기술 글꼴로 빛나게, 네 모서리에 작은 괄호. */
    private inner class BigText : TextView(this@LensActivity) {
        private val bp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        init {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 54f); setTextColor(LENS); includeFontPadding = false
            typeface = Hud.tech(this@LensActivity); letterSpacing = 0.05f
            setShadowLayer(14f, 0f, 0f, 0x996EF7A0.toInt())
            setPadding(0, dp(6f), 0, dp(6f))
        }
        override fun onDraw(c: android.graphics.Canvas) {
            super.onDraw(c)
            val tw = paint.measureText(text.toString()); if (tw <= 0f) return
            val u = Hud.unit(rootView.width, rootView.height)
            val l = (width - tw) / 2f - 14f * u; val r = (width + tw) / 2f + 10f * u
            Hud.corners(c, android.graphics.RectF(l, 2f, r, height - 2f), 10f * u, u, Hud.alpha(LENS, Hud.L2 + 40), bp)
        }
    }

    /**
     * 렌즈를 채웁니다. 바뀐 자리만 다시 그립니다.
     * @param big 숫자 하나처럼 크게 보여 줄 것. 비우면 그 자리는 접힙니다.
     * @param hot 머리줄을 주의 색으로.
     */
    protected fun paint(
        head: String, title: String = "", body: String = "", foot: String = "",
        big: String = "", hot: Boolean = false,
    ) {
        val screenChanged = vTitle.text.toString() != title || frame.head != head
        // 아래 단추가 하나도 없는 화면에도 나가는 길은 늘 보입니다.
        val foot = Keys.holdWords(foot.ifBlank { "뒤로: 닫기" })
        put(vHead, head); put(vTitle, title); put(vFoot, foot)
        if (vBody.text.toString() != body) {
            // 줄을 맞춘 표(빈칸 둘 이상, 탭, 선 글자)는 고정폭으로, 나머지 글은 읽기 쉬운 산세리프로.
            val tf = if (ALIGNED.containsMatchIn(body)) Typeface.MONOSPACE else Hud.sans
            if (vBody.typeface != tf) vBody.typeface = tf
            vBody.text = body
        }
        frame.head = head; frame.foot = foot; frame.hot = hot
        frame.invalidate()
        if (screenChanged && root.isAttachedToWindow && !(wantBare && modal == null)) {
            // 화면이 바뀌면 글자가 살짝 아래에서 떠오릅니다(숫자만 바뀌는 매초 갱신에는 움직이지 않음).
            root.animate().cancel(); root.alpha = 0.25f; root.translationY = dp(6f).toFloat()
            root.animate().alpha(1f).translationY(0f).setDuration(170).start()
        }
        val tc = if (hot) HOT else LENS
        if (vTitle.currentTextColor != tc) vTitle.setTextColor(tc)
        // 제목이 없으면 그 줄을 접어 본문에 한 줄을 더 줍니다.
        val shown = !(wantBare && modal == null)
        val tv = if (title.isEmpty() || !shown) View.GONE else View.VISIBLE
        if (vTitle.visibility != tv) vTitle.visibility = tv
        val vis = if (big.isEmpty() || !shown) View.GONE else View.VISIBLE
        if (vBig.visibility != vis) vBig.visibility = vis
        if (big.isNotEmpty()) {
            // 글자가 많으면 줄여서 한 줄에 넣습니다.
            val size = when { Lens.width(big) <= 7 -> 54f; Lens.width(big) <= 11 -> 40f; else -> 28f }
            vBig.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            put(vBig, big)
        }
    }

    /** 줄들을 본문으로. */
    protected fun paint(head: String, title: String, lines: List<String>, foot: String = "", hot: Boolean = false, big: String = "") =
        paint(head, title, lines.joinToString("\n"), foot, big = big, hot = hot)

    /** 모달이 떠 있지 않을 때만 앱 화면을 다시 그립니다. */
    protected fun redraw() { val m = modal; if (m != null) m.draw() else draw() }

    // ---- 잠깐 화면을 차지하는 것들: 입력 배우기, 고르기 ----

    protected interface Modal {
        fun draw()
        fun tap() {}
        fun next() {}
        fun prev() {}
        fun hold() {}
        /** 닫힐 때. */
        fun gone() {}
    }

    private var modal: Modal? = null
    protected val busy: Boolean get() = modal != null

    protected fun open(m: Modal) { modal?.gone(); modal = m; if (wantBare) applyBare(false); m.draw() }
    protected fun close() {
        val m = modal ?: return
        modal = null; m.gone()
        if (wantBare) { paint(""); applyBare(true) }
        draw()
    }

    /** 몇 가지 중에 고르기. 쓸어서 옮기고 탭으로 고릅니다. */
    protected fun choose(title: String, items: List<Pair<String, () -> Unit>>, foot: String = "쓸기: 옮김 · 탭: 고름") {
        if (items.isEmpty()) return
        open(object : Modal {
            var at = 0
            override fun draw() {
                val from = (at / Lens.LINES) * Lens.LINES
                val rows = items.drop(from).take(Lens.LINES).mapIndexed { i, it ->
                    (if (from + i == at) "▸ " else "  ") + Lens.clip(it.first, Lens.COLS - 2)
                }
                paint("◆ $title", "", rows, Lens.pageNo(at, items.size).let { if (it.isEmpty()) foot else "$it · $foot" })
            }
            override fun tap() { val run = items[at].second; close(); run() }
            override fun next() { at = (at + 1) % items.size; draw() }
            override fun prev() { at = (at - 1 + items.size) % items.size; draw() }
        })
    }

    /**
     * 센서 축을 머리에 맞춥니다. 끄덕임이 거꾸로 읽히거나 엉뚱하게 읽힐 때 한 번 합니다.
     * 똑바로 볼 때와 숙였을 때의 중력 방향 둘이면 축이 정해집니다.
     */
    protected fun fitHead(head: Head) {
        open(object : Modal {
            var step = 0
            var upright: Pose.V? = null
            var said = ""
            override fun draw() = paint(
                "◆ 머리 맞추기",
                when (step) { 0 -> "똑바로 앞을 보고 탭"; 1 -> "고개를 숙여 바닥을 보고 탭"; else -> said },
                when (step) {
                    0 -> "끄덕임이 거꾸로 읽히거나 엉뚱할 때\n한 번만 하면 됩니다."
                    1 -> "턱을 당겨 발끝을 보는 만큼 숙이세요."
                    else -> ""
                },
                if (step < 2) "길게: 처음 값으로 · 뒤로 가기: 그만" else "탭: 닫기",
            )
            override fun tap() {
                when (step) {
                    0 -> { upright = head.up; step = 1 }
                    1 -> {
                        val ok = head.learn(upright ?: head.up, head.up)
                        said = if (ok) "맞췄습니다" else "두 자세가 너무 비슷합니다"
                        step = if (ok) 2 else 0
                        if (!ok) { paint("▲ 머리 맞추기", said, "더 깊이 숙여서 다시 해 주세요.", "탭: 처음부터", hot = true); return }
                    }
                    else -> { close(); return }
                }
                draw()
            }
            override fun hold() { head.forget(); said = "처음 값으로 되돌렸습니다"; step = 2; draw() }
        })
    }

    /** 이 앱이 마이크를 쓰는지(매니페스트에 녹음 권한이 있는지). */
    private val usesMic: Boolean by lazy {
        try {
            packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(android.Manifest.permission.RECORD_AUDIO) == true
        } catch (_: Throwable) { false }
    }

    /**
     * 마이크 맞추기: 사용자가 숫자를 세는 동안 마이크 여는 방법마다 잠깐씩 들어 보고, 말소리가 가장 크고 또렷한 것을 골라 둡니다.
     * 이 앱의 받아 적기가 그 방법을 씁니다. 결과는 [micTuned] 로도 알립니다(이음은 서버 기록에 남깁니다).
     */
    protected fun tuneMic() {
        need(android.Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { oops("마이크 권한이 없습니다", "설정에서 이 앱의 마이크를 허용해 주세요."); return@need }
            val ways = MicTune.WAYS
            val scores = ArrayList<MicTune.Score>()
            var at = -1
            var done = false
            var stopped = false
            var mic: Mic? = null
            lateinit var step: () -> Unit
            val m = object : Modal {
                override fun draw() {
                    if (done) {
                        val best = MicTune.best(scores)
                        val lines = scores.sortedByDescending { it.points }.take(6).map { (if (it === best) "▸ " else "  ") + it.line }
                        paint("◆ 마이크 맞추기", if (best != null) "골랐습니다: ${best.way.name}" else "쓸 만한 방법이 없었습니다", lines,
                            "탭: 닫기 · 길게: 처음 값으로")
                    } else {
                        val w = ways.getOrNull(at)
                        paint("◆ 마이크 맞추기 · ${(at + 1).coerceAtLeast(0)}/${ways.size}",
                            "\"하나, 둘, 셋…\" 천천히 세어 주세요",
                            "평소 목소리로 계속 세면 됩니다.\n방법마다 ${MicTune.LISTEN_MS / 1000.0}초씩 들어 봅니다." + (w?.let { "\n\n지금: ${it.name}" } ?: ""),
                            "뒤로: 그만")
                    }
                }
                override fun tap() { if (done) close() }
                override fun hold() { if (done) { MicTune.save(this@LensActivity, null); close() } }
                override fun gone() { stopped = true; mic?.stop() }
            }
            step = {
                at++
                if (stopped) Unit
                else if (at >= ways.size) {
                    done = true
                    val best = MicTune.best(scores)
                    MicTune.save(this, best?.way)
                    try { micTuned(scores.joinToString(" | ") { it.line } + " → " + (best?.way?.name ?: "없음")) } catch (_: Throwable) {}
                    m.draw()
                } else {
                    m.draw()
                    val w = ways[at]
                    val levels = java.util.Collections.synchronizedList(ArrayList<Double>())
                    val mm = Mic(); mic = mm
                    val opened = mm.startWay(w) { buf, _ -> levels.add(Clip.rms(buf)) }
                    later(if (opened) MicTune.LISTEN_MS else 50L) {
                        mm.stop()
                        // 처음 0.3초는 마이크가 깨어나는 동안이라 뺍니다.
                        val got = synchronized(levels) { levels.drop(2) }
                        scores.add(if (opened) MicTune.score(w, got) else MicTune.Score(w, false, -99.0, -99.0))
                        later(150) { step() }
                    }
                }
            }
            open(m)
            later(600) { step() }
        }
    }

    /** 마이크 맞추기 결과(한 줄). 서버에 기록을 남기는 앱이 받습니다. */
    protected open fun micTuned(summary: String) {}

    /** 어느 앱에나 있는 도구 차림. 앱이 자기 것을 앞에 더합니다. */
    protected fun tools(title: String, head: Head? = null, extra: List<Pair<String, () -> Unit>> = emptyList()) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("쓰는 법" to { howTo() })
        items.addAll(extra)
        if (usesMic) items.add("마이크 맞추기" to { tuneMic() })
        if (head != null) items.add("머리 맞추기" to { fitHead(head) })
        items.add("손짓 확인" to { learn() })
        choose(title, items)
    }

    private val seen = LinkedHashMap<String, Int>()
    private var strange = 0
    private val learnOff: Runnable = Runnable { if (modal === learner) close() }

    private val learner: Modal = object : Modal {
        override fun draw() {
            val rows = if (seen.isEmpty()) listOf("관자놀이를 톡 두드리거나 쓸어 보세요.", "알아들은 것은 ✓, 모르는 것은 ? 로 뜹니다.")
                else seen.entries.reversed().take(Lens.LINES - 1).map { Lens.clip("${it.key}  ${it.value}번") }
            paint("◆ 손짓 확인", "어떤 손짓이 들어오는지 봅니다", rows, "20초 동안 아무것도 안 하면 닫힙니다")
        }
        override fun gone() { ui.removeCallbacks(learnOff) }
    }

    /** 이 안경이 어떤 입력을 보내는지 보여 주는 화면. */
    protected fun learn() { strange = 0; open(learner); ui.removeCallbacks(learnOff); ui.postDelayed(learnOff, 20_000) }
    private val learning: Boolean get() = modal === learner

    private fun note(what: String, known: Boolean) {
        seen[what] = (seen.remove(what) ?: 0) + 1
        while (seen.size > 24) seen.remove(seen.keys.first())
        if (learning) { learner.draw(); ui.removeCallbacks(learnOff); ui.postDelayed(learnOff, 20_000); return }
        if (known) strange = 0 else if (++strange >= 3) learn()
    }

    // ---- 손짓을 뜻으로 ----

    private fun fire(a: Int) {
        if (learning) return
        val m = modal
        safe("손짓") {
            when (a) {
                0 -> if (m != null) m.tap() else tap()
                1 -> if (m != null) m.next() else next()
                2 -> if (m != null) m.prev() else prev()
                3 -> if (m != null) m.hold() else hold()
            }
        }
    }

    private var held = false
    private var holdKey = 0
    private val burst = Keys.Burst()
    private val holdRun = Runnable { held = true; note("✓ 길게 누르기", true); Hud.Touch.fire(HudText.Gesture.HOLD); fire(3) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        // 쓸기 한 번에 방향 키가 여러 개 오는 기기(로키드)는 한 번으로. 손짓 시작 표시 키는 조용히 버립니다.
        if (!burst.accept(code, down, e.repeatCount, e.eventTime)) {
            if (first && code != Keys.TOUCH_MARK) raw("키 ${KeyEvent.keyCodeToString(code)}(${code}) 겹침 버림")
            return true
        }
        val act = Keys.meaning(e)
        if (first || e.action == KeyEvent.ACTION_UP) raw("키 ${KeyEvent.keyCodeToString(code)}(${code}) ${if (first) "누름" else "뗌"}" + if (e.repeatCount > 0) " 반복" else "")
        val name = when (act) {
            Keys.Act.TAP -> "✓ 톡 (누르기)"
            Keys.Act.NEXT -> "✓ 앞으로 쓸기"
            Keys.Act.PREV -> "✓ 뒤로 쓸기"
            null -> if (Keys.digit(code) != null) "✓ 숫자 ${Keys.digit(code)}" else "? 모르는 손짓 (번호 $code)"
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action != KeyEvent.ACTION_UP) return true
            Hud.Touch.fire(HudText.Gesture.BACK)
            when {
                modal != null -> close()
                else -> { var done = false; safe("뒤로") { done = back() }; if (!done) finish() }
            }
            return true
        }
        if (act == Keys.Act.TAP) {
            if (first) { held = false; holdKey = code; ui.removeCallbacks(holdRun); ui.postDelayed(holdRun, HOLD_MS); Hud.Touch.press() }
            if (e.action == KeyEvent.ACTION_UP) {
                ui.removeCallbacks(holdRun)
                // 바로 내지 않고 잠깐 기다립니다: 쓸려고 손을 댄 것이면 곧 방향 키가 따라옵니다.
                if (!held) {
                    if (gate.double(e.eventTime)) { ui.removeCallbacks(tapRun); raw("두 번 톡 → 길게 누르기"); note("✓ 두 번 톡 (길게 누르기)", true); Hud.Touch.fire(HudText.Gesture.HOLD); fire(3) }
                    else if (gate.tap(e.eventTime)) { ui.removeCallbacks(tapRun); ui.postDelayed(tapRun, gate.waitMs) }
                    else raw("톡 버림: 쓸기 바로 뒤")
                }
                held = false
            }
            return true
        }
        if (act != null) {
            if (first) {
                if (gate.swipe(e.eventTime)) { ui.removeCallbacks(tapRun); raw("톡 버림: 쓸기가 이어짐"); Hud.Touch.release() }
                note(name, true); Hud.Touch.fire(if (act == Keys.Act.NEXT) HudText.Gesture.FWD else HudText.Gesture.PREV); fire(if (act == Keys.Act.NEXT) 1 else 2)
            }
            return true
        }
        val d = Keys.digit(code)
        if (d != null) {
            if (first) { note(name, true); if (modal == null) digit(d) }
            return true
        }
        if (first) note(name, false)
        return super.dispatchKeyEvent(e)
    }

    private val gate = Keys.TapGate()
    private val tapRun = Runnable { if (gate.due()) { note("✓ 톡 (누르기)", true); Hud.Touch.fire(HudText.Gesture.TAP); fire(0) } }

    private var touchX = 0f
    private var touchY = 0f
    private var touchT = 0L
    private val touchHold = Runnable { held = true; note("✓ 길게 누르기", true); Hud.Touch.fire(HudText.Gesture.HOLD); fire(3) }

    /**
     * 쓸기로 칠 거리. 화면에 붙은 터치는 화면 픽셀로, 화면 밖 패드(터치 내비게이션 같은)는 그 패드 크기에 비례해서 셉니다.
     * 패드 좌표는 기기마다 단위가 달라 픽셀로 고정하면 쓸어도 톡으로 읽히거나 아예 안 읽힙니다.
     */
    private fun swipeMin(e: MotionEvent, axis: Int): Float {
        if (e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return SWIPE_PX
        val r = try { e.device?.getMotionRange(axis, e.source)?.range ?: 0f } catch (_: Throwable) { 0f }
        return if (r > 0f) r * 0.14f else SWIPE_PX
    }

    private fun motion(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_UP)
            raw("움직임 ${srcName(e.source)} ${MotionEvent.actionToString(e.actionMasked)} x=${e.x.toInt()} y=${e.y.toInt()}" +
                (if (e.actionMasked == MotionEvent.ACTION_UP) " dx=${(e.x - touchX).toInt()} dy=${(e.y - touchY).toInt()} ${e.eventTime - touchT}ms 기준=${swipeMin(e, MotionEvent.AXIS_X).toInt()}" else ""))
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = e.x; touchY = e.y; touchT = e.eventTime; held = false
                ui.removeCallbacks(touchHold); ui.postDelayed(touchHold, HOLD_MS); Hud.Touch.press()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(e.x - touchX) > swipeMin(e, MotionEvent.AXIS_X) / 2 || abs(e.y - touchY) > swipeMin(e, MotionEvent.AXIS_Y) / 2) { ui.removeCallbacks(touchHold); Hud.Touch.release() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { ui.removeCallbacks(touchHold); held = false; Hud.Touch.release(); return true }
            MotionEvent.ACTION_UP -> {
                ui.removeCallbacks(touchHold)
                if (held) { held = false; return true }
                val dx = e.x - touchX; val dy = e.y - touchY
                val quick = e.eventTime - touchT < SWIPE_MS
                // 관자놀이 패드는 앞뒤로 쓸지만, 위아래로 오는 기기도 있어 큰 쪽을 봅니다.
                val horiz = abs(dx) / swipeMin(e, MotionEvent.AXIS_X) >= abs(dy) / swipeMin(e, MotionEvent.AXIS_Y)
                val d = if (horiz) dx else dy
                val min = swipeMin(e, if (horiz) MotionEvent.AXIS_X else MotionEvent.AXIS_Y)
                when {
                    quick && d > min -> { note("✓ 앞으로 쓸기", true); Hud.Touch.fire(HudText.Gesture.FWD); fire(1) }
                    quick && d < -min -> { note("✓ 뒤로 쓸기", true); Hud.Touch.fire(HudText.Gesture.PREV); fire(2) }
                    else -> { note("✓ 톡 (누르기)", true); Hud.Touch.fire(HudText.Gesture.TAP); fire(0) }
                }
                return true
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = motion(e) || super.onTouchEvent(e)

    /** 화면에 붙지 않은 터치패드와 휠은 이 길로 옵니다. */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) {
            raw("굴림 ${srcName(e.source)} h=${e.getAxisValue(MotionEvent.AXIS_HSCROLL)} v=${e.getAxisValue(MotionEvent.AXIS_VSCROLL)} s=${e.getAxisValue(MotionEvent.AXIS_SCROLL)}")
            val v = e.getAxisValue(MotionEvent.AXIS_HSCROLL).let { if (it != 0f) it else -e.getAxisValue(MotionEvent.AXIS_VSCROLL) }
                .let { if (it != 0f) it else e.getAxisValue(MotionEvent.AXIS_SCROLL) }
            if (v != 0f) { note(if (v > 0) "굴림 앞" else "굴림 뒤", true); Hud.Touch.fire(if (v > 0) HudText.Gesture.FWD else HudText.Gesture.PREV); fire(if (v > 0) 1 else 2); return true }
        }
        // 관자놀이 패드는 기기에 따라 '터치패드'나 '터치 내비게이션'으로 옵니다(화면에 붙지 않은 패드).
        if ((e.isFromSource(InputDevice.SOURCE_TOUCHPAD) || e.isFromSource(InputDevice.SOURCE_TOUCH_NAVIGATION)) && motion(e)) return true
        if (e.actionMasked != MotionEvent.ACTION_HOVER_MOVE) raw("모르는 움직임 ${srcName(e.source)} ${MotionEvent.actionToString(e.actionMasked)}")
        return super.onGenericMotionEvent(e)
    }

    private fun srcName(src: Int): String = when {
        src and InputDevice.SOURCE_TOUCHSCREEN == InputDevice.SOURCE_TOUCHSCREEN -> "화면터치"
        src and InputDevice.SOURCE_TOUCH_NAVIGATION == InputDevice.SOURCE_TOUCH_NAVIGATION -> "터치내비"
        src and InputDevice.SOURCE_TOUCHPAD == InputDevice.SOURCE_TOUCHPAD -> "터치패드"
        src and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE -> "마우스"
        src and InputDevice.SOURCE_ROTARY_ENCODER == InputDevice.SOURCE_ROTARY_ENCODER -> "휠"
        else -> "src=0x" + Integer.toHexString(src)
    }

    private var rawN = 0
    /** 들어온 손짓 신호(키 코드·움직임)를 앱에 알려 줍니다. 처음 [RAW_MAX] 개만. 이음은 서버 기록에 남깁니다. */
    private var rawAt = 0L
    private fun raw(s: String) {
        if (rawN++ >= RAW_MAX) return
        val now = android.os.SystemClock.uptimeMillis()
        val gap = if (rawAt == 0L || now - rawAt > 5000) "" else " +${now - rawAt}ms"
        rawAt = now
        try { rawInput(s + gap) } catch (_: Throwable) {}
    }
    protected open fun rawInput(desc: String) {}

    // ---- 시간 ----

    /** [ms] 마다 되풀이합니다. 앱이 닫히면 저절로 멈춥니다. 돌려준 것을 [stop] 에 주면 그만둡니다. */
    protected fun every(ms: Long, run: () -> Unit): Runnable {
        val r = object : Runnable { override fun run() { safe("되풀이") { run() }; ui.postDelayed(this, ms) } }
        ui.postDelayed(r, ms)
        return r
    }
    protected fun later(ms: Long, run: () -> Unit): Runnable { val r = Runnable { safe("기다린 뒤") { run() } }; ui.postDelayed(r, ms); return r }
    protected fun stop(r: Runnable?) { if (r != null) ui.removeCallbacks(r) }

    // ---- 권한 ----

    private var asked: ((Boolean) -> Unit)? = null

    protected fun has(perm: String): Boolean = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /** 권한을 받고 나서 이어 갑니다. 이미 있으면 바로. */
    protected fun need(vararg perms: String, then: (Boolean) -> Unit) {
        val lack = perms.filter { !has(it) }
        if (lack.isEmpty()) { then(true); return }
        asked = then
        try { requestPermissions(lack.toTypedArray(), ASK_PERMS) } catch (e: Exception) { asked = null; then(false) }
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req != ASK_PERMS) return
        val then = asked ?: return
        asked = null
        then(res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED })
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        onBackground = null
        super.onDestroy()
    }
}
