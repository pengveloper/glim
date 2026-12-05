package com.glim.ask

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * 모델 설정을 다른 Glim 앱에 내어 줍니다.
 *
 * 안경에는 키보드가 없어서 설정은 QR 로 넣습니다. 앱이 서른 개인데 서른 번 찍게 할 수는
 * 없으므로, 여기 한 번 넣은 것을 같이 씁니다. 열쇠가 들어 있으니 아무에게나 주지 않습니다 —
 * 같은 열쇠로 서명된 앱만 물을 수 있습니다(매니페스트의 서명 권한).
 */
class Share : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf("conf", "lang"))
        val ctx = context ?: return c
        val vault = Vault(ctx)
        val conf = vault.load() ?: return c
        c.addRow(arrayOf<Any>(Setup.write(conf), vault.lang))
        return c
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
