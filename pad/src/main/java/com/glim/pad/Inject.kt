package com.glim.pad

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 휴대폰에서 온 조작을 안경 화면에 실제로 넣습니다.
 *
 * 접근성 서비스로 하는 이유는 하나입니다. 이 길로 넣으면 Glim 앱뿐 아니라 로키드 기본 화면과
 * 다른 사람이 만든 앱까지 똑같이 조작됩니다. 앱마다 따로 붙일 필요가 없습니다.
 *
 * 사람이 안경의 설정에서 직접 켜야 하고, 꺼져 있으면 조작 쪽이 그 사실을 알려 줍니다.
 * 화면에 보이는 것을 읽지 않고, 어디에도 보내지 않습니다. 하는 일은 누르기·쓸기·글자 넣기뿐입니다.
 */
class Inject : AccessibilityService() {

    companion object {
        @Volatile private var live: Inject? = null

        /** 사람이 설정에서 켜 두었고 지금 붙어 있는지. */
        fun ready(): Boolean = live != null

        fun run(acts: List<Wire.Act>) {
            val s = live ?: return
            for (a in acts) s.one(a)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        live = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        live = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        live = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* 읽지 않습니다 */ }

    override fun onInterrupt() { /* 할 일 없음 */ }

    private fun one(a: Wire.Act) {
        when (a) {
            is Wire.Act.Tap -> stroke(a.x.toFloat(), a.y.toFloat(), a.x.toFloat(), a.y.toFloat(), 40)
            is Wire.Act.Swipe -> stroke(a.x1.toFloat(), a.y1.toFloat(), a.x2.toFloat(), a.y2.toFloat(), a.ms)
            is Wire.Act.Global -> performGlobalAction(
                when (a.name) {
                    "back" -> GLOBAL_ACTION_BACK
                    "home" -> GLOBAL_ACTION_HOME
                    "recents" -> GLOBAL_ACTION_RECENTS
                    else -> GLOBAL_ACTION_NOTIFICATIONS
                }
            )
            is Wire.Act.Pad -> pad(a.dir)
            is Wire.Act.Text -> setText(a.text)
            Wire.Act.Clear -> setText("")
            Wire.Act.Enter -> enter()
        }
    }

    /** 한 점을 누르거나, 한 점에서 다른 점으로 끕니다. */
    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val p = Path().apply {
            moveTo(x1, y1)
            if (x1 != x2 || y1 != y2) lineTo(x2, y2)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, ms.coerceAtLeast(1)))
            .build()
        try { dispatchGesture(g, null, null) } catch (e: Exception) {}
    }

    /** 초점을 옮기거나 누릅니다. 터치가 안 먹는 목록에서 쓸모가 있습니다. */
    private fun pad(dir: String) {
        val root = rootInActiveWindow ?: return
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (dir == "ok") {
            (focused ?: root).performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return
        }
        val d = when (dir) {
            "up" -> android.view.View.FOCUS_UP
            "down" -> android.view.View.FOCUS_DOWN
            "left" -> android.view.View.FOCUS_LEFT
            else -> android.view.View.FOCUS_RIGHT
        }
        val next = (focused ?: root).focusSearch(d)
        if (next != null) next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        else {
            // 옮길 데가 없으면 그 방향으로 굴립니다.
            val scroll = if (d == android.view.View.FOCUS_UP || d == android.view.View.FOCUS_LEFT)
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            scrollable(root)?.performAction(scroll)
        }
    }

    private fun scrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) scrollable(node.getChild(i))?.let { return it }
        return null
    }

    /** 지금 글을 받고 있는 칸에 넣습니다. 받는 칸이 없으면 아무 일도 하지 않습니다. */
    private fun setText(s: String) {
        val root = rootInActiveWindow ?: return
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: editable(root) ?: return
        val b = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun editable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) editable(node.getChild(i))?.let { return it }
        return null
    }

    private fun enter() {
        val root = rootInActiveWindow ?: return
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (node != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 글 칸에서는 키보드의 확인과 같은 것을 보냅니다. 검색·주소 칸이 이걸로 움직입니다.
            if (node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return
        }
        (node ?: root).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
}
