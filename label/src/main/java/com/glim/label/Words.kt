package com.glim.label

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/** 모은 낱말을 단어장 앱에 내어 줍니다. 같은 열쇠로 서명된 Glim 앱만 읽을 수 있습니다. */
class Words : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf("front", "back"))
        val ctx = context ?: return c
        val all = Tag.read(ctx.getSharedPreferences("label", Context.MODE_PRIVATE).getString("all", null))
        for (w in all) { val (f, b) = Tag.card(w); c.addRow(arrayOf<Any>(f, b)) }
        return c
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
