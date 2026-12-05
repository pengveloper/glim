package com.glim.hud

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * 휴대폰에서 받은 자리를 다른 Glim 앱에 내어 줍니다.
 *
 * 이 안경에는 GPS 가 없어서 길 안내·버스·별 같은 앱이 자리를 여기서 받아 갑니다.
 * 같은 열쇠로 서명된 앱만 물을 수 있습니다(매니페스트의 서명 권한).
 * 물어 올 때마다 휴대폰에 "자리가 필요하다" 고 알리고, 묻지 않으면 휴대폰은 GPS 를 끕니다.
 */
class SpotProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf("fix"))
        context?.let { Hub.link(it) }
        Hub.want()
        Hub.spot?.let { c.addRow(arrayOf<Any>(it)) }
        return c
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
