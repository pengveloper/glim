package com.glim.ask

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * 설정 한 벌을 안경 안에 둡니다. 키가 들어 있으므로 기기 금고로 잠가서 보관하고,
 * 금고를 쓸 수 없는 기기에서는 앱 전용 저장소에 그냥 둡니다. 어느 쪽인지 [locked]로 알려 주고
 * 앱 첫 화면에도 같은 말을 띄웁니다. 안경은 중국 내수판 같은 변형이 있어 금고가 늘 되는 게 아닙니다.
 */
class Vault(ctx: Context) {

    var locked: Boolean = true
        private set

    private val p: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            "glim-ask",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            ctx,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Throwable) {
        locked = false
        ctx.getSharedPreferences("glim-ask-plain", Context.MODE_PRIVATE)
    }

    fun load(): Setup.Conf? {
        val url = p.getString("url", "").orEmpty()
        val model = p.getString("model", "").orEmpty()
        if (url.isBlank() || model.isBlank()) return null
        return Setup.Conf(
            url, model, p.getString("key", "").orEmpty(), p.getString("name", "").orEmpty(),
            // 집 밖 주소와 접근 관문 열쇠. 이것을 빠뜨리면 앱을 다시 켤 때마다 밖 길이 사라집니다.
            p.getString("away", "").orEmpty(), p.getString("cfid", "").orEmpty(), p.getString("cfsecret", "").orEmpty(),
        )
    }

    fun save(c: Setup.Conf) {
        p.edit().putString("url", c.url).putString("model", c.model)
            .putString("key", c.key).putString("name", c.name)
            .putString("away", c.away).putString("cfid", c.cfId).putString("cfsecret", c.cfSecret).apply()
    }

    /** 설정 지우기. 안경을 남에게 넘길 때 씁니다. */
    fun clear() = p.edit().clear().apply()

    var lang: String
        get() = p.getString("lang", "ko") ?: "ko"
        set(v) { p.edit().putString("lang", v).apply() }
}
