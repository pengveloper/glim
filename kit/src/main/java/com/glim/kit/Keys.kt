package com.glim.kit

import android.view.KeyEvent

/**
 * 관자놀이 터치패드와 휴대폰(안경 조작)에서 오는 키를 뜻으로 옮깁니다.
 *
 * 로키드 안경이 어떤 키코드를 보내는지는 공개된 표가 없고 펌웨어마다 다릅니다.
 * 흔한 코드를 넓게 받아 두고, 모르는 코드는 '입력 배우기' 화면에 쌓습니다.
 */
object Keys {

    enum class Act { TAP, NEXT, PREV }

    val TAP = setOf(
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    )
    val NEXT = setOf(
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT,
        // 안경·손목 기기의 쓸기가 이 코드들로 오기도 합니다.
        KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_NAVIGATE_NEXT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN,
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_FORWARD,
    )
    val PREV = setOf(
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP,
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_NAVIGATE_PREVIOUS, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP,
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND,
    )

    /** Shift+Tab 은 뒤로. */
    fun meaning(e: KeyEvent): Act? = if (e.keyCode == KeyEvent.KEYCODE_TAB && e.isShiftPressed) Act.PREV else meaning(e.keyCode)

    fun meaning(code: Int): Act? = when (code) {
        in TAP -> Act.TAP
        in NEXT -> Act.NEXT
        in PREV -> Act.PREV
        else -> null
    }

    /** 로키드 안경은 손가락이 닿을 때마다 이 키를 먼저 보냅니다(손짓의 시작 표시). 뜻은 없습니다. */
    const val TOUCH_MARK = KeyEvent.KEYCODE_NOTIFICATION

    /**
     * 쓸기 한 번에 방향 키가 여러 개 오는 기기를 한 번으로 줄입니다.
     * 로키드 글래스 2(실기기 기록): 앞으로 쓸기 = 알림, →, →, ↓ / 뒤로 쓸기 = 알림, ←, ←, ↑ / 톡 = 알림, Enter.
     * 그래서 알림 키 하나부터 다음 알림 키 전까지 온 방향 키는 처음 것만 씁니다. 표시가 없는 기기는 짧은 시간 안의 같은 방향을 묶습니다.
     * 안드로이드에 기대지 않아 시험할 수 있습니다.
     */
    class Burst(private val windowMs: Long = 260L, private val markMs: Long = 1500L) {
        private var touch = 0
        private var markAt = -1L
        private var usedTouch = -1
        private var lastAt = -1L
        private var lastAct: Act? = null
        private val dropped = HashSet<Int>()

        /** @return false 면 이 키는 버립니다(앱에 넘기지 않음). */
        fun accept(code: Int, down: Boolean, repeat: Int, time: Long): Boolean {
            if (code == TOUCH_MARK) { if (down && repeat == 0) { touch++; markAt = time }; return false }
            val act = meaning(code)
            if (act != Act.NEXT && act != Act.PREV) return true
            if (!down) return !dropped.remove(code)
            if (repeat > 0) return false
            val marked = markAt >= 0 && time - markAt <= markMs
            val dup = if (marked) usedTouch == touch else (act == lastAct && lastAt >= 0 && time - lastAt <= windowMs)
            if (dup) { dropped.add(code); return false }
            usedTouch = touch; lastAt = time; lastAct = act
            return true
        }
    }

    /**
     * 톡을 잠깐 미뤘다가 냅니다. 로키드 패드는 쓸려고 손가락을 대는 순간 확인(ENTER)을 먼저 보내고
     * 이어서 방향 키를 보낼 때가 있습니다(실기기 기록). 그대로 내면 쓸기 전에 골라져 버리므로,
     * 톡 뒤 [waitMs] 안에 쓸기가 오면 그 톡은 버리고, 쓸기 바로 뒤 [afterMs] 안에 오는 톡도 버립니다.
     */
    class TapGate(val waitMs: Long = 380L, private val afterMs: Long = 300L) {
        private var pendingAt = -1L
        private var swipeAt = -1L

        /** 톡이 들어옴. true 면 [waitMs] 뒤에 [due] 로 확인하고 내면 됩니다. */
        fun tap(time: Long): Boolean {
            if (swipeAt >= 0 && time - swipeAt in 0..afterMs) return false
            pendingAt = time
            return true
        }

        /**
         * 기다리던 톡 위에 또 톡이 왔는지(두 번 톡). 그렇다면 기다리던 톡은 버리고 true.
         * 로키드 패드는 길게 누르기가 안경 비서로 가서 앱에 오지 않으므로, 두 번 톡을 길게 누르기로 씁니다.
         */
        fun double(time: Long): Boolean {
            if (pendingAt >= 0 && time - pendingAt in 0..waitMs) { pendingAt = -1; return true }
            return false
        }

        /** 쓸기가 들어옴. true 면 기다리던 톡을 버렸다는 뜻. */
        fun swipe(time: Long): Boolean {
            swipeAt = time
            val had = pendingAt >= 0
            pendingAt = -1
            return had
        }

        /** 기다린 끝에 낼지. 그사이 쓸기가 왔으면 false. */
        fun due(): Boolean { val ok = pendingAt >= 0; pendingAt = -1; return ok }
    }

    /** 안내 글의 "길게" 를 "톡톡"(두 번 톡)으로: 길게 누르기가 앱에 오지 않는 안경에서도 할 수 있는 손짓으로 알려 줍니다. */
    fun holdWords(s: String): String = s.replace("길게 누르기: ", "톡톡: ").replace("길게: ", "톡톡: ").replace("길게 ", "톡톡 ")

    fun digit(code: Int): Int? = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }
}
