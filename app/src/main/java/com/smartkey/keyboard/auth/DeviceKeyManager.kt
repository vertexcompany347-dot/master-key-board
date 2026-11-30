package com.smartkey.keyboard.auth

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

interface DeviceKeyProvider {
    fun getOrCreatePublicKeySpkiBase64(): String
    fun getDeviceKeyHash(): String
    fun signPayload(canonicalPayload: String): String
    fun getDeviceLabel(): String
}

class AndroidKeystoreDeviceKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : DeviceKeyProvider {

    private val lock = Any()

    override fun getOrCreatePublicKeySpkiBase64(): String {
        val pub = getOrCreateEntry().certificate.publicKey
        return Base64.encodeToString(pub.encoded, Base64.NO_WRAP)
    }

    override fun getDeviceKeyHash(): String {
        val pub = getOrCreateEntry().certificate.publicKey
        return sha256Hex(pub.encoded)
    }

    override fun signPayload(canonicalPayload: String): String {
        val entry = getOrCreateEntry()
        val privateKey: PrivateKey = entry.privateKey
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(privateKey)
        sig.update(canonicalPayload.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sig.sign(), Base64.NO_WRAP)
    }

    override fun getDeviceLabel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val deviceName = when {
            model.isEmpty() -> "Android Device"
            manufacturer.isEmpty() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
        return "$deviceName • Android ${Build.VERSION.RELEASE}"
    }

    private fun getOrCreateEntry(): KeyStore.PrivateKeyEntry {
        synchronized(lock) {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getEntry(keyAlias, null) as? KeyStore.PrivateKeyEntry
            if (existing != null) {
                return existing
            }

            val kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_SIGN
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()

            return ks.getEntry(keyAlias, null) as? KeyStore.PrivateKeyEntry
                ?: error("Failed to load generated Android Keystore device key.")
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "smartkey_device_binding_ec_v1"

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

        fun buildLoginCanonicalPayload(
            emailNormalized: String,
            timestampMs: Long,
            nonce: String,
            deviceKeyHash: String
        ): String {
            return "LOGIN\n$emailNormalized\n$timestampMs\n$nonce\n$deviceKeyHash"
        }

        fun buildRequestCanonicalPayload(
            method: String,
            path: String,
            timestampMs: Long,
            nonce: String,
            bodySha256Hex: String,
            sessionId: String
        ): String {
            return "REQ\n${method.uppercase()}\n$path\n$timestampMs\n$nonce\n$bodySha256Hex\n$sessionId"
        }

        fun encodePublicKeySpkiBase64(publicKey: PublicKey): String {
            return Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)
        }
    }
}
