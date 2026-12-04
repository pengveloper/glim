package com.glim.ask

import android.view.KeyEvent
import android.view.MotionEvent

/**
 * 관자놀이 터치패드와 키를 [Flow.Act]로 옮깁니다.
 *
 * 로키드 안경이 어떤 키코드를 보내는지는 기기와 펌웨어마다 다르고 공개된 표가 없습니다.
 * 그래서 흔한 코드를 넓게 받아 두고, 모르는 코드는 [learn]에 쌓아 둡니다.
 * 앱 안 "입력 배우기" 화면에서 그 목록을 볼 수 있으므로, 실제 안경에서 한 번 눌러 보면
 * 어떤 코드가 오는지 바로 알 수 있고 그 값을 아래 표에 넣으면 됩니다.
 */
class Input(private val onAct: (Flow.Act) -> Unit) {

    /** 아직 표에 없는 입력. (무엇, 몇 번) */
    val learn = LinkedHashMap<String, Int>()
    var learning = false

    private var downAt = 0L
    private var longFired = false
    private var touchX = 0f
    private var touchT = 0L

    companion object {
        private const val LONG_MS = 600L
        private const val SWIPE_PX = 60f
        private const val SWIPE_MS = 700L

        /** 탭으로 받는 키. 가운데 누름·엔터 종류를 넓게 받습니다. */
        val TAP = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK,
        )
        /** 앞으로 쓸기. */
        val FWD = setOf(
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT,
        )
        /** 뒤로 쓸기. 뒤로 가기 키도 여기로 받습니다. */
        val BACK = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_BACK,
        )

        /** 키코드를 뜻으로. 모르면 null. 단위 시험이 이 표를 봅니다. */
        fun meaning(code: Int): Flow.Act? = when (code) {
            in TAP -> Flow.Act.TAP
            in FWD -> Flow.Act.SWIPE_F
            in BACK -> Flow.Act.SWIPE_B
            else -> null
        }
    }

    /** @return 이 이벤트를 썼으면 true. */
    fun key(e: KeyEvent): Boolean {
        val act = meaning(e.keyCode)
        if (act == null) {
            if (e.action == KeyEvent.ACTION_DOWN) note("키 ${e.keyCode} ${KeyEvent.keyCodeToString(e.keyCode)}")
            return false
        }
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount == 0) { downAt = e.eventTime; longFired = false }
                // 가운데 키를 오래 누르면 길게로 봅니다.
                if (act == Flow.Act.TAP && !longFired && e.eventTime - downAt >= LONG_MS) {
                    longFired = true
                    fire(Flow.Act.HOLD, "길게 (키 ${e.keyCode})")
                }
            }
            KeyEvent.ACTION_UP -> {
                if (!longFired) fire(act, "키 ${e.keyCode} ${KeyEvent.keyCodeToString(e.keyCode)}")
                longFired = false
            }
        }
        return true
    }

    /** 터치패드가 키가 아니라 손가락 움직임으로 올 때. */
    fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touchX = e.x; touchT = e.eventTime; longFired = false; return true }
            MotionEvent.ACTION_MOVE -> {
                if (!longFired && e.eventTime - touchT >= LONG_MS && kotlin.math.abs(e.x - touchX) < SWIPE_PX) {
                    longFired = true
                    fire(Flow.Act.HOLD, "손가락 길게")
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (longFired) { longFired = false; return true }
                val dx = e.x - touchX
                val dt = e.eventTime - touchT
                when {
                    dx > SWIPE_PX && dt < SWIPE_MS -> fire(Flow.Act.SWIPE_F, "앞으로 쓸기 ${dx.toInt()}px")
                    dx < -SWIPE_PX && dt < SWIPE_MS -> fire(Flow.Act.SWIPE_B, "뒤로 쓸기 ${dx.toInt()}px")
                    dt >= LONG_MS -> fire(Flow.Act.HOLD, "손가락 길게 ${dt}ms")
                    else -> fire(Flow.Act.TAP, "탭")
                }
                return true
            }
        }
        return false
    }

    private fun fire(a: Flow.Act, what: String) {
        note(what)
        if (!learning) onAct(a)
    }

    private fun note(what: String) {
        learn[what] = (learn[what] ?: 0) + 1
        while (learn.size > 24) learn.remove(learn.keys.first())
    }

    /** 배우기 화면에 띄울 줄들. 최근 것이 위로. */
    fun seen(): List<String> = learn.entries.reversed().map { "${it.key} × ${it.value}" }
}
