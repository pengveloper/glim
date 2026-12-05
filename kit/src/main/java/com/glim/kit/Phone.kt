package com.glim.kit

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 휴대폰에 일을 시킵니다.
 *
 * 안경과 휴대폰을 잇는 길은 HUD 커넥터 하나입니다. 여기서는 그 문을 두드려 [Deed] 하나를
 * 맡기고, 휴대폰이 했는지 못 했는지를 기다렸다 알려 줍니다.
 */
class Phone(private val ctx: Context) {

    companion object {
        val DOOR: Uri = Uri.parse("content://com.glim.hud.phone")
        const val WAIT_MS = 25_000L
        const val NO_HUD = "안경에 HUD 커넥터가 없습니다. 안경과 휴대폰에 넣고 짝지어 주세요"
        const val NO_PHONE = "휴대폰이 답하지 않습니다. 같은 Wi-Fi 인지, 휴대폰의 HUD 커넥터에서 알림 읽기가 켜져 있는지 보세요"
    }

    private val ui = Handler(Looper.getMainLooper())
    private var poll: Runnable? = null

    /** 휴대폰이 방금까지 붙어 있었는지. HUD 커넥터가 안경에 없으면 null. */
    fun linked(): Boolean? = try { ctx.contentResolver.call(DOOR, "linked", null, null)?.getBoolean("on") } catch (e: Exception) { null }

    val busy: Boolean get() = poll != null

    /** @param done 했으면 참과 한마디, 못 했으면 거짓과 까닭. 화면 스레드에서 불립니다. */
    fun send(deed: Deed.One, done: (Boolean, String) -> Unit) {
        cancel()
        val id = try { ctx.contentResolver.call(DOOR, "send", Deed.write(deed), null)?.getString("id") } catch (e: Exception) { null }
        if (id == null) { done(false, NO_HUD); return }
        val start = SystemClock.elapsedRealtime()
        val r = object : Runnable {
            override fun run() {
                val res = try { ctx.contentResolver.call(DOOR, "result", id, null)?.getString("result") } catch (e: Exception) { null }
                when {
                    res != null -> { poll = null; done(res.startsWith("1"), res.drop(2)) }
                    SystemClock.elapsedRealtime() - start > WAIT_MS -> { poll = null; done(false, NO_PHONE) }
                    else -> ui.postDelayed(this, 350)
                }
            }
        }
        poll = r
        ui.postDelayed(r, 250)
    }

    fun cancel() { poll?.let { ui.removeCallbacks(it) }; poll = null }
}
