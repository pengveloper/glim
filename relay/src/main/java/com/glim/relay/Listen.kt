package com.glim.relay

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.glim.hud.Note

/**
 * 휴대폰 쪽 — 알림을 읽어 안경으로 보내고, 안경이 시킨 답장을 대신 보냅니다.
 *
 * 알림은 휴대폰에 옵니다. 안경은 다른 안드로이드 기기라 스스로 알 길이 없어, 이 작은
 * 앱이 휴대폰에 있어야 합니다. 하는 일은 그것뿐입니다 — 화면도 짝짓기 한 장뿐이고,
 * 알림을 어디에도 적지 않고 안경에만 보냅니다.
 *
 * 답장이 이 앱의 값어치입니다. 안드로이드 알림에는 답장 칸(RemoteInput)이 붙어 있는
 * 것이 있습니다. 그 칸에 안경에서 받아 적은 말을 넣어 보내면, 받는 쪽에서는 휴대폰으로
 * 보낸 것과 똑같습니다. 안경을 쓴 채로 대화가 끝납니다.
 */
class Listen : NotificationListenerService() {

    companion object {
        /** 가장 늦게 산 서비스. 짝짓기 화면에서 상태를 보려고 둡니다. */
        @Volatile var live: Listen? = null
        fun ready(): Boolean = live != null
    }

    private lateinit var send: Send

    override fun onCreate() {
        super.onCreate()
        send = Send(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        live = this
        send.start { dos -> dos.forEach { run(it) } }
    }

    override fun onListenerDisconnected() {
        live = null
        send.stop()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        live = null
        send.stop()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val item = read(sbn) ?: return
        send.push(item)
    }

    /** 알림 하나를 보낼 모양으로. 보낼 값이 없으면 null. */
    private fun read(sbn: StatusBarNotification): Note.Item? {
        val n = sbn.notification ?: return null
        // 진행 중 알림(음악·내려받기)은 끝없이 다시 와서 눈앞을 채웁니다.
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null

        val x: Bundle = n.extras ?: return null
        val title = text(x, Notification.EXTRA_TITLE)
        val body = text(x, Notification.EXTRA_BIG_TEXT).ifBlank { text(x, Notification.EXTRA_TEXT) }
        if (title.isBlank() && body.isBlank()) return null

        return Note.Item(
            key = sbn.key,
            app = sbn.packageName,
            label = label(sbn.packageName),
            title = title,
            body = body,
            at = sbn.postTime,
            canReply = replyOf(n) != null,
            big = n.priority >= Notification.PRIORITY_HIGH,
        )
    }

    private fun text(x: Bundle, key: String): String =
        (x.getCharSequence(key) ?: x.getString(key))?.toString()?.trim().orEmpty()

    private fun label(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg.substringAfterLast('.')
    }

    // ---- 안경이 시킨 일 ----

    private fun run(d: Note.Do) {
        when (d) {
            is Note.Do.Drop -> try { cancelNotification(d.key) } catch (e: Exception) {}
            is Note.Do.Open -> open(d.key)
            is Note.Do.Reply -> reply(d.key, d.text)
            // 다른 Glim 앱이 시킨 일. 사람이 안경에서 카드를 보고 끄덕인 것만 여기까지 옵니다.
            is Note.Do.Act -> Act.run(this, d.line).let { send.done(d.id, it.ok, it.msg) }
        }
    }

    private fun find(key: String): StatusBarNotification? = try {
        activeNotifications?.firstOrNull { it.key == key }
    } catch (e: Exception) {
        null
    }

    private fun open(key: String) {
        val sbn = find(key) ?: return
        try { sbn.notification.contentIntent?.send() } catch (e: Exception) {}
    }

    /**
     * 알림에 붙은 답장 칸에 글을 넣어 보냅니다. 보내는 쪽은 그 앱 자신이라, 받는
     * 사람에게는 휴대폰에서 친 것과 똑같이 보입니다.
     */
    private fun reply(key: String, text: String) {
        val sbn = find(key) ?: return
        val pair = replyOf(sbn.notification) ?: return
        val (action, input) = pair
        try {
            val bundle = Bundle().apply { putCharSequence(input.resultKey, text) }
            val intent = Intent()
            RemoteInput.addResultsToIntent(arrayOf(input), intent, bundle)
            action.actionIntent.send(this, 0, intent)
            // 보냈으면 알림도 치웁니다. 안 그러면 안경에 같은 카드가 다시 뜹니다.
            try { cancelNotification(key) } catch (e: Exception) {}
        } catch (e: Exception) {
            // 앱이 답장을 거절하면 할 수 있는 일이 없습니다. 안경은 이미 보냈다고 알고 있지만,
            // 다음 알림이 오면 그 방은 그대로 남아 있어 사람이 알아챕니다.
        }
    }

    /** 답장 칸이 붙은 동작을 찾습니다. 없으면 null. */
    private fun replyOf(n: Notification): Pair<Notification.Action, RemoteInput>? {
        val acts = n.actions ?: return null
        for (a in acts) {
            val inputs = a.remoteInputs ?: continue
            val free = inputs.firstOrNull { it.allowFreeFormInput } ?: continue
            if (a.actionIntent != null) return a to free
        }
        return null
    }
}
