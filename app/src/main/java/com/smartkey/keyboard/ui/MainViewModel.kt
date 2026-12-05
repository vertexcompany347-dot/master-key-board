package com.smartkey.keyboard.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartkey.keyboard.SmartKeyApplication
import com.smartkey.keyboard.auth.AuthUiState
import com.smartkey.keyboard.auth.LoginOutcome
import com.smartkey.keyboard.clipboard.ClipboardCaptureResult
import com.smartkey.keyboard.clipboard.ClipboardMonitor
import com.smartkey.keyboard.data.db.ClipboardEntryEntity
import com.smartkey.keyboard.data.prefs.KeyboardConfig
import com.smartkey.keyboard.data.repository.ClipboardFilterMode
import com.smartkey.keyboard.data.repository.ClipboardRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ImeStatus(
    val isEnabled: Boolean = false,
    val isSelectedAsDefault: Boolean = false,
    val androidVersion: Int = Build.VERSION.SDK_INT
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SmartKeyApplication
    private val repository = app.repository
    private val preferences = app.preferences
    private val clipboardMonitor = app.clipboardMonitor
    private val authRepository = app.authRepository

    val authState: StateFlow<AuthUiState> = authRepository.authState
    val isApiConfigured: Boolean get() = authRepository.isApiConfigured

    private val _isLoggingIn = MutableStateFlow(false)
    val isLoggingIn: StateFlow<Boolean> = _isLoggingIn.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    val config: StateFlow<KeyboardConfig> = preferences.config

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _filterMode = MutableStateFlow(ClipboardFilterMode.ALL)
    val filterMode: StateFlow<ClipboardFilterMode> = _filterMode.asStateFlow()

    private val _nowMillis = MutableStateFlow(System.currentTimeMillis())
    val nowMillis: StateFlow<Long> = _nowMillis.asStateFlow()

    private val _imeStatus = MutableStateFlow(readImeStatus())
    val imeStatus: StateFlow<ImeStatus> = _imeStatus.asStateFlow()

    private val _scratchpadText = MutableStateFlow("")
    val scratchpadText: StateFlow<String> = _scratchpadText.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    val allActiveEntries: StateFlow<List<ClipboardEntryEntity>> =
        repository.observeActiveEntries()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val filteredEntries: StateFlow<List<ClipboardEntryEntity>> = combine(
        allActiveEntries,
        _searchQuery,
        _filterMode,
        _nowMillis
    ) { entries, query, mode, now ->
        val stillValid = entries.filter { it.isPinned || it.expiresAt > now }
        repository.filterEntries(stillValid, query, mode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        viewModelScope.launch {
            while (isActive) {
                repository.purgeExpired()
                _nowMillis.value = System.currentTimeMillis()
                delay(30_000L)
            }
        }
    }

    fun refreshImeStatus() {
        _imeStatus.value = readImeStatus()
    }

    fun login(email: String, password: String) {
        if (_isLoggingIn.value) return
        viewModelScope.launch {
            _isLoggingIn.value = true
            _loginError.value = null
            when (val outcome = authRepository.login(email, password)) {
                is LoginOutcome.Success -> {
                    _loginError.value = null
                }
                is LoginOutcome.Error -> {
                    _loginError.value = outcome.message
                }
            }
            _isLoggingIn.value = false
        }
    }

    fun syncAccountStatusIfOnline(force: Boolean = false) {
        viewModelScope.launch {
            val ok = authRepository.verifyOrRefreshIfOnline(force = force)
            if (force && ok) {
                val state = authRepository.authState.value as? AuthUiState.Authenticated
                _statusBannerMessage.value = state?.syncStatusNote ?: "Session verified."
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            _loginError.value = null
            authRepository.logout()
        }
    }

    private fun readImeStatus(): ImeStatus {
        return ImeStatus(
            isEnabled = ClipboardMonitor.isImeEnabled(app),
            isSelectedAsDefault = ClipboardMonitor.isImeSelectedAsDefault(app),
            androidVersion = Build.VERSION.SDK_INT
        )
    }

    fun captureClipboardOnFocus() {
        viewModelScope.launch {
            val result = clipboardMonitor.captureCurrentClipboard(forceRefresh = false)
            if (result == ClipboardCaptureResult.SAVED) {
                _nowMillis.value = System.currentTimeMillis()
            }
        }
    }

    fun forceCaptureFromClipboard() {
        viewModelScope.launch {
            val result = clipboardMonitor.captureCurrentClipboard(forceRefresh = true)
            _statusBannerMessage.value = when (result) {
                ClipboardCaptureResult.SAVED -> "Captured current clipboard entry."
                ClipboardCaptureResult.IGNORED_SENSITIVE -> "Skipped: marked as sensitive by Android."
                ClipboardCaptureResult.IGNORED_EMPTY -> "System clipboard is currently empty."
                ClipboardCaptureResult.BLOCKED_BY_OS -> "Waiting for window focus to read clipboard."
                ClipboardCaptureResult.IGNORED_DISABLED -> "Auto-capture is paused in Settings."
                ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT -> "Latest clipboard item is already saved."
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onFilterModeChange(mode: ClipboardFilterMode) {
        _filterMode.value = mode
    }

    fun onScratchpadTextChange(text: String) {
        _scratchpadText.value = text
    }

    fun togglePin(entry: ClipboardEntryEntity) {
        viewModelScope.launch {
            repository.setPinned(entry.id, !entry.isPinned)
        }
    }

    fun deleteEntry(entry: ClipboardEntryEntity) {
        viewModelScope.launch {
            repository.deleteEntry(entry.id)
        }
    }

    fun copyEntry(entry: ClipboardEntryEntity) {
        clipboardMonitor.copyToSystemClipboard(entry.content, saveToHistory = false)
        _statusBannerMessage.value = "Copied to clipboard (entry kept in history)."
    }

    fun pasteEntryToScratchpad(entry: ClipboardEntryEntity) {
        viewModelScope.launch {
            repository.recordPaste(entry.id)
            clipboardMonitor.copyToSystemClipboard(entry.content, saveToHistory = false)
            val current = _scratchpadText.value
            _scratchpadText.value = if (current.isEmpty()) {
                entry.content
            } else {
                "$current\n${entry.content}"
            }
            _statusBannerMessage.value = "Pasted! Entry remains locked in history until deleted or ${ClipboardRepository.RETENTION_HOURS}h expiry."
        }
    }

    fun pasteSingleTextToScratchpad(text: String, sourceEntryId: Long?) {
        viewModelScope.launch {
            if (sourceEntryId != null) {
                repository.recordPaste(sourceEntryId)
            }
            clipboardMonitor.copyToSystemClipboard(text, saveToHistory = false)
            val current = _scratchpadText.value
            _scratchpadText.value = if (current.isEmpty()) text else "$current\n$text"
            _statusBannerMessage.value = "Pasted \"$text\" • History remains saved."
        }
    }

    fun copySingleText(text: String) {
        clipboardMonitor.copyToSystemClipboard(text, saveToHistory = false)
        _statusBannerMessage.value = "Copied \"$text\" (history remains saved)."
    }

    fun deleteSingleNumberFromEntry(entryId: Long, zeroBasedIndex: Int, onUpdated: (List<String>) -> Unit) {
        viewModelScope.launch {
            val remaining = repository.removeSingleNumberAtIndex(entryId, zeroBasedIndex)
            _statusBannerMessage.value = if (remaining.isEmpty()) {
                "Removed last number from entry."
            } else {
                "Deleted number (${remaining.size} remaining)."
            }
            onUpdated(remaining)
        }
    }

    fun pasteAllEntriesToScratchpad(entries: List<ClipboardEntryEntity>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            entries.forEach { repository.recordPaste(it.id) }
            val combined = entries.joinToString("\n") { it.content }
            clipboardMonitor.copyToSystemClipboard(combined, saveToHistory = false)
            val current = _scratchpadText.value
            _scratchpadText.value = if (current.isEmpty()) combined else "$current\n$combined"
            _statusBannerMessage.value = "Pasted all ${entries.size} entries • All entries remain saved."
        }
    }

    fun clearAll(includePinned: Boolean) {
        clipboardMonitor.onHistoryCleared(clearSystemClipboard = includePinned)
        viewModelScope.launch {
            repository.clearAll(includePinned)
            _statusBannerMessage.value = if (includePinned) {
                "Cleared all clipboard history."
            } else {
                "Cleared unpinned entries (pinned numbers kept)."
            }
        }
    }

    fun saveManualText(text: String) {
        viewModelScope.launch {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                clipboardMonitor.copyToSystemClipboard(trimmed, saveToHistory = true)
                _nowMillis.value = System.currentTimeMillis()
                _statusBannerMessage.value = "Saved & copied \"$trimmed\" for ${ClipboardRepository.RETENTION_HOURS} hours."
            }
        }
    }

    fun clearBannerMessage() {
        _statusBannerMessage.value = null
    }

    fun updateConfig(transform: (KeyboardConfig) -> KeyboardConfig) {
        preferences.update(transform)
    }

    fun resetCustomizationDefaults() {
        preferences.update {
            KeyboardConfig(
                autoCaptureEnabled = it.autoCaptureEnabled,
                ignoreSensitiveClips = it.ignoreSensitiveClips
            )
        }
    }
}
