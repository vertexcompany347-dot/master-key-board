package com.smartkey.keyboard.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class LoginSuccessPayload(
    val session: StoredAuthSession,
    val serverTimeMs: Long
)

data class VerifySuccessPayload(
    val userId: String,
    val email: String,
    val displayName: String,
    val deviceKeyHash: String,
    val boundAtMs: Long?,
    val serverTimeMs: Long
)

sealed interface AuthApiResult<out T> {
    data class Success<T>(val data: T) : AuthApiResult<T>
    data class ServerRejected(
        val httpStatus: Int,
        val errorCode: String,
        val message: String,
        val retryAfterSeconds: Int? = null
    ) : AuthApiResult<Nothing>
    data class NetworkError(val message: String) : AuthApiResult<Nothing>
    data class NotConfigured(val message: String) : AuthApiResult<Nothing>
}

class AuthApiClient(
    private val baseUrlProvider: () -> String,
    private val deviceKeyProvider: DeviceKeyProvider,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val secureRandom = SecureRandom()

    suspend fun login(email: String, password: String): AuthApiResult<LoginSuccessPayload> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizedBaseUrl()
                ?: return@withContext notConfiguredResult()

            val emailNormalized = email.trim().lowercase()
            val timestampMs = nowProvider()
            val nonce = generateNonce()
            val devicePublicKey = runCatching {
                deviceKeyProvider.getOrCreatePublicKeySpkiBase64()
            }.getOrElse {
                return@withContext AuthApiResult.NetworkError("Device Keystore is unavailable on this device.")
            }
            val deviceKeyHash = deviceKeyProvider.getDeviceKeyHash()
            val canonical = AndroidKeystoreDeviceKeyProvider.buildLoginCanonicalPayload(
                emailNormalized = emailNormalized,
                timestampMs = timestampMs,
                nonce = nonce,
                deviceKeyHash = deviceKeyHash
            )
            val signature = deviceKeyProvider.signPayload(canonical)

            val payload = JSONObject().apply {
                put("email", emailNormalized)
                put("password", password)
                put("devicePublicKey", devicePublicKey)
                put("deviceLabel", deviceKeyProvider.getDeviceLabel())
                put("timestampMs", timestampMs)
                put("nonce", nonce)
                put("deviceSignature", signature)
            }.toString()

            val request = Request.Builder()
                .url("$baseUrl/api/app/login")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeJsonRequest(request) { body ->
                val userObj = body.getJSONObject("user")
                val serverTime = body.optLong("serverTimeMs", timestampMs)
                LoginSuccessPayload(
                    session = StoredAuthSession(
                        userId = userObj.getString("id"),
                        email = userObj.getString("email"),
                        displayName = userObj.getString("displayName"),
                        deviceKeyHash = userObj.getString("deviceKeyHash"),
                        sessionId = body.getString("sessionId"),
                        accessToken = body.getString("accessToken"),
                        accessTokenExpiresAtMs = body.getLong("accessTokenExpiresAtMs"),
                        refreshToken = body.getString("refreshToken"),
                        boundAtMs = if (userObj.isNull("boundAtMs")) null else userObj.getLong("boundAtMs"),
                        lastVerifiedAtMs = serverTime
                    ),
                    serverTimeMs = serverTime
                )
            }
        }

    suspend fun verifySession(session: StoredAuthSession): AuthApiResult<VerifySuccessPayload> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizedBaseUrl()
                ?: return@withContext notConfiguredResult()

            val path = "/api/app/session/verify"
            val rawBody = ""
            val timestampMs = nowProvider()
            val nonce = generateNonce()
            val bodyHash = AndroidKeystoreDeviceKeyProvider.sha256Hex(rawBody)
            val canonical = AndroidKeystoreDeviceKeyProvider.buildRequestCanonicalPayload(
                method = "POST",
                path = path,
                timestampMs = timestampMs,
                nonce = nonce,
                bodySha256Hex = bodyHash,
                sessionId = session.sessionId
            )
            val signature = deviceKeyProvider.signPayload(canonical)

            val request = Request.Builder()
                .url("$baseUrl$path")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("X-Device-Timestamp", timestampMs.toString())
                .header("X-Device-Nonce", nonce)
                .header("X-Device-Signature", signature)
                .post(rawBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeJsonRequest(request) { body ->
                val userObj = body.getJSONObject("user")
                VerifySuccessPayload(
                    userId = userObj.getString("id"),
                    email = userObj.getString("email"),
                    displayName = userObj.getString("displayName"),
                    deviceKeyHash = userObj.getString("deviceKeyHash"),
                    boundAtMs = if (userObj.isNull("boundAtMs")) null else userObj.getLong("boundAtMs"),
                    serverTimeMs = body.optLong("serverTimeMs", timestampMs)
                )
            }
        }

    suspend fun refreshSession(session: StoredAuthSession): AuthApiResult<LoginSuccessPayload> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizedBaseUrl()
                ?: return@withContext notConfiguredResult()

            val path = "/api/app/session/refresh"
            val rawBody = JSONObject().apply {
                put("sessionId", session.sessionId)
                put("refreshToken", session.refreshToken)
            }.toString()

            val timestampMs = nowProvider()
            val nonce = generateNonce()
            val bodyHash = AndroidKeystoreDeviceKeyProvider.sha256Hex(rawBody)
            val canonical = AndroidKeystoreDeviceKeyProvider.buildRequestCanonicalPayload(
                method = "POST",
                path = path,
                timestampMs = timestampMs,
                nonce = nonce,
                bodySha256Hex = bodyHash,
                sessionId = session.sessionId
            )
            val signature = deviceKeyProvider.signPayload(canonical)

            val request = Request.Builder()
                .url("$baseUrl$path")
                .header("X-Device-Timestamp", timestampMs.toString())
                .header("X-Device-Nonce", nonce)
                .header("X-Device-Signature", signature)
                .post(rawBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeJsonRequest(request) { body ->
                val userObj = body.getJSONObject("user")
                val serverTime = body.optLong("serverTimeMs", timestampMs)
                LoginSuccessPayload(
                    session = StoredAuthSession(
                        userId = userObj.getString("id"),
                        email = userObj.getString("email"),
                        displayName = userObj.getString("displayName"),
                        deviceKeyHash = userObj.getString("deviceKeyHash"),
                        sessionId = body.getString("sessionId"),
                        accessToken = body.getString("accessToken"),
                        accessTokenExpiresAtMs = body.getLong("accessTokenExpiresAtMs"),
                        refreshToken = body.getString("refreshToken"),
                        boundAtMs = if (userObj.isNull("boundAtMs")) null else userObj.getLong("boundAtMs"),
                        lastVerifiedAtMs = serverTime
                    ),
                    serverTimeMs = serverTime
                )
            }
        }

    suspend fun logout(session: StoredAuthSession): AuthApiResult<Boolean> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizedBaseUrl()
                ?: return@withContext notConfiguredResult()

            val path = "/api/app/logout"
            val rawBody = JSONObject().apply {
                put("sessionId", session.sessionId)
                put("refreshToken", session.refreshToken)
            }.toString()

            val timestampMs = nowProvider()
            val nonce = generateNonce()
            val bodyHash = AndroidKeystoreDeviceKeyProvider.sha256Hex(rawBody)
            val canonical = AndroidKeystoreDeviceKeyProvider.buildRequestCanonicalPayload(
                method = "POST",
                path = path,
                timestampMs = timestampMs,
                nonce = nonce,
                bodySha256Hex = bodyHash,
                sessionId = session.sessionId
            )
            val signature = deviceKeyProvider.signPayload(canonical)

            val request = Request.Builder()
                .url("$baseUrl$path")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("X-Device-Timestamp", timestampMs.toString())
                .header("X-Device-Nonce", nonce)
                .header("X-Device-Signature", signature)
                .post(rawBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeJsonRequest(request) { true }
        }

    private fun <T> executeJsonRequest(
        request: Request,
        parser: (JSONObject) -> T
    ): AuthApiResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(raw)
                    AuthApiResult.Success(parser(json))
                } else {
                    val errJson = runCatching { JSONObject(raw) }.getOrNull()
                    val code = errJson?.optString("error").orEmpty().ifBlank { "HTTP_${response.code}" }
                    val msg = errJson?.optString("message").orEmpty()
                        .ifBlank { "Authentication request failed (${response.code})." }
                    val retryAfter = errJson?.optInt("retryAfterSeconds", 0)?.takeIf { it > 0 }
                    AuthApiResult.ServerRejected(
                        httpStatus = response.code,
                        errorCode = code,
                        message = msg,
                        retryAfterSeconds = retryAfter
                    )
                }
            }
        } catch (_: IOException) {
            AuthApiResult.NetworkError(
                "Unable to reach authentication server. Check your internet connection."
            )
        } catch (_: Exception) {
            AuthApiResult.NetworkError("Unexpected error communicating with authentication server.")
        }
    }

    private fun normalizedBaseUrl(): String? {
        val raw = baseUrlProvider().trim().trimEnd('/')
        if (raw.isEmpty()) return null
        return raw
    }

    private fun notConfiguredResult(): AuthApiResult.NotConfigured {
        return AuthApiResult.NotConfigured(
            "Server URL (API_BASE_URL) is not configured in this APK build. Set SMARTKEY_API_BASE_URL in local.properties and rebuild."
        )
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
