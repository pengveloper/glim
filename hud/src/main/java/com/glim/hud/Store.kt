package com.glim.hud

import android.content.Context

/**
 * 규칙과 짝짓기 열쇠를 안경 안에 둡니다.
 *
 * 규칙은 글 한 덩이라 그대로 적어 둡니다([Rule.write]). 사람이 꺼내 읽을 수 있고,
 * 늘려도 옛 판이 안 깨집니다. 알림 내용은 **적지 않습니다** — 스쳐 가는 것이고,
 * 안경을 잃어버렸을 때 남의 손에 들어가면 안 됩니다.
 */
class Store(ctx: Context) {

    private val sp = ctx.getSharedPreferences("glim-hud", Context.MODE_PRIVATE)

    fun rules(): Rule.Book = Rule.read(sp.getString("rules", "").orEmpty())

    fun save(b: Rule.Book) {
        sp.edit().putString("rules", Rule.write(b)).apply()
    }

    /** 짝짓기 열쇠. 없으면 하나 만들어 둡니다. */
    fun key(): String {
        sp.getString("key", null)?.let { if (it.length == Pairing.LENGTH) return it }
        val k = Pairing.newKey()
        sp.edit().putString("key", k).apply()
        return k
    }

    /** 열쇠를 새로 만듭니다. 휴대폰을 바꾸거나 남에게 빌려준 뒤에 씁니다. */
    fun reKey(): String {
        val k = Pairing.newKey()
        sp.edit().putString("key", k).apply()
        return k
    }

    /** 걷는 중인지. 길 안내와 맞물리기 전까지는 사람이 직접 켭니다. */
    fun walking(): Boolean = sp.getBoolean("walking", false)
    fun walking(on: Boolean) { sp.edit().putBoolean("walking", on).apply() }
}
