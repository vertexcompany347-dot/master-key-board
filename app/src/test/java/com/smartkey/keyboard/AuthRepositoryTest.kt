package com.smartkey.keyboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smartkey.keyboard.auth.AndroidKeystoreDeviceKeyProvider
import com.smartkey.keyboard.auth.AuthApiClient
import com.smartkey.keyboard.auth.AuthRepository
import com.smartkey.keyboard.auth.AuthSessionStore
import com.smartkey.keyboard.auth.AuthUiState
import com.smartkey.keyboard.auth.DeviceKeyProvider
import com.smartkey.keyboard.auth.LoginOutcome
import com.smartkey.keyboard.auth.StoredAuthSession
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

private class JvmEcDeviceKeyProvider : DeviceKeyProvider {
    private val keyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    override fun getOrCreatePublicKeySpkiBase64(): String =
        Base64.getEncoder().encodeToString(keyPair.public.encoded)

    override fun getDeviceKeyHash(): String =
        AndroidKeystoreDeviceKeyProvider.sha256Hex(keyPair.public.encoded)

    override fun signPayload(canonicalPayload: String): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(keyPair.private)
        sig.update(canonicalPayload.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(sig.sign())
    }

    override fun getDeviceLabel(): String = "TestPixel • Android 14"

    fun verifySignature(canonicalPayload: String, sigBase64: String): Boolean {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initVerify(keyPair.public)
        sig.update(canonicalPayload.toByteArray(Charsets.UTF_8))
        return sig.verify(Base64.getDecoder().decode(sigBase64))
    }
}

private class InMemoryAuthSessionStore : AuthSessionStore {
    var session: StoredAuthSession? = null
    var lockReason: String? = null

    override fun loadSession(): StoredAuthSession? = session
    override fun saveSession(session: StoredAuthSession) {
        this.session = session
    }
    override fun clearSession() {
        this.session = null
    }
    override fun loadLockReason(): String? = lockReason
    override fun saveLockReason(reason: String?) {
        this.lockReason = reason
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthRepositoryTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var keyProvider: JvmEcDeviceKeyProvider
    private lateinit var sessionStore: InMemoryAuthSessionStore
    private var fakeNowMs: Long = 1_750_000_000_000L
    private var networkConnected: Boolean = true

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()
        keyProvider = JvmEcDeviceKeyProvider()
        sessionStore = InMemoryAuthSessionStore()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun createRepo(): AuthRepository {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val apiClient = AuthApiClient(
            baseUrlProvider = { baseUrl },
            deviceKeyProvider = keyProvider,
            nowProvider = { fakeNowMs }
        )
        return AuthRepository(
            context = context,
            sessionStore = sessionStore,
            deviceKeyProvider = keyProvider,
            apiClient = apiClient,
            nowProvider = { fakeNowMs },
            networkCheckOverride = { networkConnected }
        )
    }

    @Test
    fun onlineLoginSendsDeviceProofAndPersistsSession() = runTest {
        val repo = createRepo()
        assertFalse(repo.isKeyboardAuthorized.value)

        val dkh = keyProvider.getDeviceKeyHash()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "accessToken": "jwt.header.sig",
                      "accessTokenExpiresAtMs": ${fakeNowMs + 900_000L},
                      "refreshToken": "refresh_opaque_1",
                      "sessionId": "ses_1",
                      "user": {
                        "id": "usr_1",
                        "email": "agent@test.com",
                        "displayName": "Agent",
                        "deviceKeyHash": "$dkh",
                        "boundAtMs": $fakeNowMs
                      },
                      "serverTimeMs": $fakeNowMs
                    }
                    """.trimIndent()
                )
        )

        val outcome = repo.login("Agent@Test.com", "AdminPass#123")
        assertTrue(outcome is LoginOutcome.Success)
        assertTrue(repo.isKeyboardAuthorized.value)
        assertNotNull(sessionStore.session)

        val recorded = server.takeRequest()
        assertEquals("/api/app/login", recorded.path)
        val reqJson = org.json.JSONObject(recorded.body.readUtf8())
        val canonical = AndroidKeystoreDeviceKeyProvider.buildLoginCanonicalPayload(
            emailNormalized = "agent@test.com",
            timestampMs = reqJson.getLong("timestampMs"),
            nonce = reqJson.getString("nonce"),
            deviceKeyHash = dkh
        )
        assertTrue(keyProvider.verifySignature(canonical, reqJson.getString("deviceSignature")))
    }

    @Test
    fun offlineModeKeepsAuthorizedAndOnlineDisableLocksKeyboard() = runTest {
        val dkh = keyProvider.getDeviceKeyHash()
        sessionStore.saveSession(
            StoredAuthSession(
                userId = "usr_1",
                email = "agent@test.com",
                displayName = "Agent",
                deviceKeyHash = dkh,
                sessionId = "ses_1",
                accessToken = "jwt.1",
                accessTokenExpiresAtMs = fakeNowMs + 900_000L,
                refreshToken = "ref_1",
                boundAtMs = fakeNowMs,
                lastVerifiedAtMs = fakeNowMs
            )
        )

        val repo = createRepo()
        assertTrue(repo.isKeyboardAuthorized.value)

        // Go offline -> keyboard stays unlocked so local typing & clipboard work
        networkConnected = false
        fakeNowMs += 10 * 60_000L
        assertTrue(repo.verifyOrRefreshIfOnline(force = true))
        assertTrue(repo.isKeyboardAuthorized.value)
        val offlineState = repo.authState.value as AuthUiState.Authenticated
        assertTrue(offlineState.isOfflineMode)

        // Come back online -> admin disabled the account -> refresh returns 403 ACCOUNT_DISABLED -> locks immediately
        networkConnected = true
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"error":"ACCOUNT_DISABLED","message":"Your account has been disabled by an administrator."}""")
        )
        assertFalse(repo.verifyOrRefreshIfOnline(force = true))
        assertFalse(repo.isKeyboardAuthorized.value)
        assertNull(sessionStore.session)
        val lockedState = repo.authState.value as AuthUiState.LoggedOut
        assertEquals("Your account has been disabled by an administrator.", lockedState.lockReason)
    }

    @Test
    fun deviceMismatchLoginRejectsWithClearMessage() = runTest {
        val repo = createRepo()
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"error":"DEVICE_MISMATCH","message":"This account is already bound to another device or app installation. Please contact your administrator to reset device binding."}""")
        )

        val outcome = repo.login("agent@test.com", "Pass12345!")
        assertTrue(outcome is LoginOutcome.Error)
        assertTrue((outcome as LoginOutcome.Error).message.contains("administrator"))
        assertFalse(repo.isKeyboardAuthorized.value)
    }

    @Test
    fun authPackageNeverReferencesClipboardOrImeInputData() {
        val authDir = File("src/main/java/com/smartkey/keyboard/auth")
        if (authDir.exists()) {
            authDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                val text = file.readText()
                assertFalse("${file.name} must not import ClipboardRepository", text.contains("ClipboardRepository"))
                assertFalse("${file.name} must not import ClipboardMonitor", text.contains("ClipboardMonitor"))
                assertFalse("${file.name} must not import ClipboardDao", text.contains("ClipboardDao"))
            }
        }
    }
}
