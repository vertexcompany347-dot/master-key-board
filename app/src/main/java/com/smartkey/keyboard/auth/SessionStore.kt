package com.smartkey.keyboard.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredAuthSession(
    val userId: String,
    val email: String,
    val displayName: String,
    val deviceKeyHash: String,
    val sessionId: String,
    val accessToken: String,
    val accessTokenExpiresAtMs: Long,
    val refreshToken: String,
    val boundAtMs: Long?,
    val lastVerifiedAtMs: Long
)

interface AuthSessionStore {
    fun loadSession(): StoredAuthSession?
    fun saveSession(session: StoredAuthSession)
    fun clearSession()
    fun loadLockReason(): String?
    fun saveLockReason(reason: String?)
}

class KeystoreBackedAuthSessionStore(context: Context) : AuthSessionStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadSession(): StoredAuthSession? {
        val ivB64 = prefs.getString(KEY_SESSION_IV, null) ?: return null
        val cipherB64 = prefs.getString(KEY_SESSION_CIPHER, null) ?: return null
        return runCatching {
            val key = getOrCreateAesKey()
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            fromJson(JSONObject(plain))
        }.getOrNull()
    }

    override fun saveSession(session: StoredAuthSession) {
        val json = toJson(session).toString().toByteArray(Charsets.UTF_8)
        val key = getOrCreateAesKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(json)
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_SESSION_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_SESSION_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    override fun clearSession() {
        prefs.edit()
            .remove(KEY_SESSION_IV)
            .remove(KEY_SESSION_CIPHER)
            .apply()
    }

    override fun loadLockReason(): String? {
        return prefs.getString(KEY_LOCK_REASON, null)
    }

    override fun saveLockReason(reason: String?) {
        prefs.edit().apply {
            if (reason.isNullOrBlank()) {
                remove(KEY_LOCK_REASON)
            } else {
                putString(KEY_LOCK_REASON, reason)
            }
        }.apply()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(AES_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            AES_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun toJson(s: StoredAuthSession): JSONObject {
        return JSONObject().apply {
            put("userId", s.userId)
            put("email", s.email)
            put("displayName", s.displayName)
            put("deviceKeyHash", s.deviceKeyHash)
            put("sessionId", s.sessionId)
            put("accessToken", s.accessToken)
            put("accessTokenExpiresAtMs", s.accessTokenExpiresAtMs)
            put("refreshToken", s.refreshToken)
            if (s.boundAtMs != null) put("boundAtMs", s.boundAtMs) else put("boundAtMs", JSONObject.NULL)
            put("lastVerifiedAtMs", s.lastVerifiedAtMs)
        }
    }

    private fun fromJson(obj: JSONObject): StoredAuthSession {
        return StoredAuthSession(
            userId = obj.getString("userId"),
            email = obj.getString("email"),
            displayName = obj.getString("displayName"),
            deviceKeyHash = obj.getString("deviceKeyHash"),
            sessionId = obj.getString("sessionId"),
            accessToken = obj.getString("accessToken"),
            accessTokenExpiresAtMs = obj.getLong("accessTokenExpiresAtMs"),
            refreshToken = obj.getString("refreshToken"),
            boundAtMs = if (obj.isNull("boundAtMs")) null else obj.getLong("boundAtMs"),
            lastVerifiedAtMs = obj.getLong("lastVerifiedAtMs")
        )
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_KEY_ALIAS = "smartkey_session_aes_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "smartkey_auth_session_secure"
        private const val KEY_SESSION_IV = "session_iv"
        private const val KEY_SESSION_CIPHER = "session_cipher"
        private const val KEY_LOCK_REASON = "lock_reason"
    }
}
