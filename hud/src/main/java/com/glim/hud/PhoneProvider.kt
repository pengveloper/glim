package com.glim.hud

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/**
 * 다른 Glim 앱이 휴대폰에 일을 시키는 문.
 *
 * 휴대폰과 이어진 길은 HUD 커넥터 하나뿐입니다. '보고 시키기' 같은 앱이 여기에 한 줄을 맡기면
 * 휴대폰으로 넘기고, 휴대폰이 알려 온 결과를 돌려줍니다. 줄의 속은 열어 보지 않습니다.
 * 같은 열쇠로 서명된 앱만 맡길 수 있습니다.
 */
class PhoneProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        // call 은 매니페스트의 권한으로 지켜지지 않습니다. 여기서 직접 봅니다.
        if (Binder.getCallingUid() != Process.myUid() &&
            ctx.checkCallingPermission("com.glim.permission.SHARE") != PackageManager.PERMISSION_GRANTED
        ) throw SecurityException("Glim 앱만 쓸 수 있습니다")
        val out = Bundle()
        when (method) {
            "send" -> { out.putString("id", Hub.send(ctx, arg.orEmpty())); out.putBoolean("on", Hub.phoneOn()) }
            "result" -> out.putString("result", Hub.result(arg.orEmpty()))
            "linked" -> { Hub.link(ctx); out.putBoolean("on", Hub.phoneOn()) }
        }
        return out
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
