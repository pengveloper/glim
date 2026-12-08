package com.glim.room

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * JASYNQ 기기 키. Android Keystore 안에 P-256 키를 만들고, 비밀키는 기기 밖으로 나가지 않습니다.
 * 공개키(SPKI)만 JASYNQ 에 보내고, 세션을 받을 때마다 서명만 합니다.
 */
object JasKey {
    private const val ALIAS = "glim-jasynq-device"

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** 공개키(SPKI, base64). 없으면 만듭니다. */
    fun publicKey(): String {
        val ks = store()
        if (!ks.containsAlias(ALIAS)) {
            val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            g.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            g.generateKeyPair()
        }
        val cert = ks.getCertificate(ALIAS)
        return Base64.encodeToString(cert.publicKey.encoded, Base64.NO_WRAP)
    }

    /** SHA256withECDSA 서명(DER, base64). */
    fun sign(message: String): String {
        val key = store().getKey(ALIAS, null) as PrivateKey
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(key); s.update(message.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(s.sign(), Base64.NO_WRAP)
    }

    /** 한 번만 쓰는 값(16~64자, A-Z a-z 0-9 _ -). */
    fun nonce(): String {
        val b = ByteArray(18); java.security.SecureRandom().nextBytes(b)
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun drop() { try { store().deleteEntry(ALIAS) } catch (e: Exception) {} }
}
