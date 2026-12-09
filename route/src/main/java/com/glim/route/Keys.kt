package com.glim.route

import android.view.KeyEvent

/**
 * 관자놀이 터치패드와 휴대폰에서 오는 키를 뜻으로 옮깁니다.
 *
 * 로키드 안경이 어떤 키코드를 보내는지는 공개된 표가 없고 기기·펌웨어마다 다릅니다.
 * 흔한 코드를 넓게 받아 두고, 모르는 코드는 앱 안 '입력 배우기' 화면에 쌓습니다.
 * 안경 조작(Glim Pad)에서 오는 방향 키도 같은 길로 들어옵니다.
 */
object Keys {

    enum class Act { TAP, NEXT, BACK, HOLD }

    val TAP = setOf(
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK,
    )
    val NEXT = setOf(
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT,
        // 안경·손목 기기의 쓸기가 이 코드들로 오기도 합니다.
        KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_NAVIGATE_NEXT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN,
        KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_FORWARD,
    )
    val BACK = setOf(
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
        in BACK -> Act.BACK
        else -> null
    }

    /** 숫자 키. 길 안내에서는 쓰지 않지만 '입력 배우기' 에서 받아 둡니다. */
    fun digit(code: Int): Int? = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }
}
