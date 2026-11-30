package com.smartkey.keyboard.auth

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface AuthUiState {
    data class LoggedOut(
        val lockReason: String? = null
    ) : AuthUiState

    data class Authenticated(
        val session: StoredAuthSession,
        val isOfflineMode: Boolean = false,
        val syncStatusNote: String? = null
    ) : AuthUiState
}

sealed interface LoginOutcome {
    data object Success : LoginOutcome
    data class Error(val message: String) : LoginOutcome
}

class AuthRepository(
    private val context: Context,
    private val sessionStore: AuthSessionStore,
    private val deviceKeyProvider: DeviceKeyProvider,
    private val apiClient: AuthApiClient,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val networkCheckOverride: (() -> Boolean)? = null
) {
    private val syncMutex = Mutex()

    private val _authState = MutableStateFlow(loadInitialState())
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _isKeyboardAuthorized = MutableStateFlow(_authState.value is AuthUiState.Authenticated)
    val isKeyboardAuthorized: StateFlow<Boolean> = _isKeyboardAuthorized.asStateFlow()

    val isApiConfigured: Boolean
        get() = com.smartkey.keyboard.BuildConfig.API_BASE_URL.isNotBlank()

    private fun loadInitialState(): AuthUiState {
        val saved = sessionStore.loadSession()
        if (saved != null) {
            // Verify local Keystore device key matches saved session's deviceKeyHash
            val currentHash = runCatching { deviceKeyProvider.getDeviceKeyHash() }.getOrNull()
            if (currentHash != null && currentHash == saved.deviceKeyHash) {
                return AuthUiState.Authenticated(session = saved, isOfflineMode = false)
            }
            // Keystore key regenerated (e.g. backup restore on another device) -> require fresh sign-in
            sessionStore.clearSession()
            val reason = "Device installation key changed. Please sign in again."
            sessionStore.saveLockReason(reason)
            return AuthUiState.LoggedOut(lockReason = reason)
        }
        return AuthUiState.LoggedOut(lockReason = sessionStore.loadLockReason())
    }

    suspend fun login(email: String, password: String): LoginOutcome = syncMutex.withLock {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty() || password.isEmpty()) {
            return@withLock LoginOutcome.Error("Enter both your login ID and password.")
        }

        return@withLock when (val result = apiClient.login(trimmedEmail, password)) {
            is AuthApiResult.Success -> {
                val session = result.data.session
                sessionStore.saveSession(session)
                sessionStore.saveLockReason(null)
                updateAuthState(
                    AuthUiState.Authenticated(
                        session = session,
                        isOfflineMode = false,
                        syncStatusNote = "Online • Verified"
                    )
                )
                LoginOutcome.Success
            }
            is AuthApiResult.ServerRejected -> {
                LoginOutcome.Error(result.message)
            }
            is AuthApiResult.NetworkError -> {
                LoginOutcome.Error(
                    "Internet connection is required for sign-in and one-device binding."
                )
            }
            is AuthApiResult.NotConfigured -> {
                LoginOutcome.Error(result.message)
            }
        }
    }

    /**
     * Checks session status with the server when online.
     * - If offline or network unreachable: preserves local authorization so offline keyboard & clipboard continue working.
     * - If server explicitly rejects (disabled, deleted, session revoked, device unbound/mismatch): immediately revokes local session and locks the keyboard.
     */
    suspend fun verifyOrRefreshIfOnline(force: Boolean = false): Boolean = syncMutex.withLock {
        val current = _authState.value as? AuthUiState.Authenticated ?: return@withLock false
        val session = current.session
        val now = nowProvider()

        if (!force && (now - session.lastVerifiedAtMs) < BACKGROUND_VERIFY_INTERVAL_MS) {
            return@withLock true
        }

        if (!isNetworkConnected()) {
            updateAuthState(
                current.copy(
                    isOfflineMode = true,
                    syncStatusNote = "Offline • Local keyboard & clipboard active"
                )
            )
            return@withLock true
        }

        val shouldRefresh = (session.accessTokenExpiresAtMs - now) <= TOKEN_REFRESH_LEAD_MS
        val result: AuthApiResult<StoredAuthSession> = if (!shouldRefresh) {
            when (val verifyRes = apiClient.verifySession(session)) {
                is AuthApiResult.Success -> AuthApiResult.Success(
                    session.copy(
                        displayName = verifyRes.data.displayName,
                        boundAtMs = verifyRes.data.boundAtMs,
                        lastVerifiedAtMs = verifyRes.data.serverTimeMs
                    )
                )
                is AuthApiResult.ServerRejected -> {
                    if (verifyRes.errorCode == "ACCESS_TOKEN_EXPIRED") {
                        mapRefreshResult(apiClient.refreshSession(session))
                    } else {
                        verifyRes
                    }
                }
                is AuthApiResult.NetworkError -> verifyRes
                is AuthApiResult.NotConfigured -> verifyRes
            }
        } else {
            mapRefreshResult(apiClient.refreshSession(session))
        }

        return@withLock when (result) {
            is AuthApiResult.Success -> {
                sessionStore.saveSession(result.data)
                sessionStore.saveLockReason(null)
                updateAuthState(
                    AuthUiState.Authenticated(
                        session = result.data,
                        isOfflineMode = false,
                        syncStatusNote = "Online • Verified"
                    )
                )
                true
            }
            is AuthApiResult.ServerRejected -> {
                if (isRevocationCode(result.errorCode)) {
                    sessionStore.clearSession()
                    sessionStore.saveLockReason(result.message)
                    updateAuthState(AuthUiState.LoggedOut(lockReason = result.message))
                    false
                } else {
                    updateAuthState(
                        current.copy(
                            isOfflineMode = false,
                            syncStatusNote = "Verification deferred (${result.errorCode})"
                        )
                    )
                    true
                }
            }
            is AuthApiResult.NetworkError -> {
                updateAuthState(
                    current.copy(
                        isOfflineMode = true,
                        syncStatusNote = "Offline • Local keyboard & clipboard active"
                    )
                )
                true
            }
            is AuthApiResult.NotConfigured -> true
        }
    }

    suspend fun logout() = syncMutex.withLock {
        val current = _authState.value as? AuthUiState.Authenticated
        if (current != null && isNetworkConnected()) {
            // Best-effort server revocation; even if offline, clear local session
            runCatching { apiClient.logout(current.session) }
        }
        sessionStore.clearSession()
        sessionStore.saveLockReason(null)
        updateAuthState(AuthUiState.LoggedOut(lockReason = null))
    }

    private fun mapRefreshResult(res: AuthApiResult<LoginSuccessPayload>): AuthApiResult<StoredAuthSession> {
        return when (res) {
            is AuthApiResult.Success -> AuthApiResult.Success(res.data.session)
            is AuthApiResult.ServerRejected -> res
            is AuthApiResult.NetworkError -> res
            is AuthApiResult.NotConfigured -> res
        }
    }

    private fun isRevocationCode(code: String): Boolean {
        return code in REVOCATION_ERROR_CODES
    }

    private fun updateAuthState(newState: AuthUiState) {
        _authState.value = newState
        _isKeyboardAuthorized.value = newState is AuthUiState.Authenticated
    }

    private fun isNetworkConnected(): Boolean {
        networkCheckOverride?.let { return it() }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        private const val BACKGROUND_VERIFY_INTERVAL_MS = 3 * 60 * 1000L // 3 minutes
        private const val TOKEN_REFRESH_LEAD_MS = 60 * 1000L // 60 seconds

        private val REVOCATION_ERROR_CODES = setOf(
            "ACCOUNT_DISABLED",
            "ACCOUNT_NOT_FOUND",
            "SESSION_REVOKED",
            "DEVICE_UNBOUND",
            "DEVICE_MISMATCH",
            "INVALID_SESSION",
            "INVALID_DEVICE_PROOF"
        )
    }
}
