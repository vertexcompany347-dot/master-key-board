package com.smartkey.keyboard.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.smartkey.keyboard.data.prefs.KeyboardPreferences
import com.smartkey.keyboard.data.repository.ClipboardRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ClipboardCaptureResult {
    SAVED,
    IGNORED_EMPTY,
    IGNORED_SENSITIVE,
    IGNORED_DISABLED,
    IGNORED_DUPLICATE_RECENT,
    BLOCKED_BY_OS
}

class ClipboardMonitor(
    private val context: Context,
    private val repository: ClipboardRepository,
    private val preferences: KeyboardPreferences
) {
    private val clipboardManager: ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    private val monitorPrefs =
        context.applicationContext.getSharedPreferences(MONITOR_PREFS_NAME, Context.MODE_PRIVATE)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val captureMutex = Mutex()
    private val stateLock = Any()

    @Volatile
    private var lastClipSignature: String? = monitorPrefs.getString(KEY_LAST_HANDLED_TEXT, null)

    @Volatile
    private var lastClipDescriptionTimestamp: Long = monitorPrefs.getLong(KEY_LAST_HANDLED_TS, 0L)

    @Volatile
    private var dismissedClipSignature: String? = monitorPrefs.getString(KEY_DISMISSED_TEXT, null)

    @Volatile
    private var dismissedClipTimestamp: Long = monitorPrefs.getLong(KEY_DISMISSED_TS, 0L)

    @Volatile
    private var lastClipTimestamp: Long = 0L

    @Volatile
    private var suppressNextSystemEventUntil: Long = 0L

    @Volatile
    private var clearGeneration: Long = 0L

    private val listener = ClipboardManager.OnPrimaryClipChangedListener {
        scope.launch {
            captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        }
    }

    @Volatile
    private var isListening = false

    fun startListening() {
        if (isListening) return
        try {
            clipboardManager?.addPrimaryClipChangedListener(listener)
            isListening = true
        } catch (_: SecurityException) {
            isListening = false
        }
    }

    fun stopListening() {
        if (!isListening) return
        try {
            clipboardManager?.removePrimaryClipChangedListener(listener)
        } catch (_: Exception) {
        } finally {
            isListening = false
        }
    }

    suspend fun captureCurrentClipboard(
        forceRefresh: Boolean = false,
        fromSystemListener: Boolean = false
    ): ClipboardCaptureResult = captureMutex.withLock {
        val config = preferences.config.value
        if (!config.autoCaptureEnabled && !forceRefresh) {
            return@withLock ClipboardCaptureResult.IGNORED_DISABLED
        }

        val cm = clipboardManager ?: return@withLock ClipboardCaptureResult.BLOCKED_BY_OS
        val startGen = clearGeneration

        val clip: ClipData? = try {
            cm.primaryClip
        } catch (_: SecurityException) {
            return@withLock ClipboardCaptureResult.BLOCKED_BY_OS
        } catch (_: Exception) {
            return@withLock ClipboardCaptureResult.BLOCKED_BY_OS
        }

        if (clip == null || clip.itemCount == 0) {
            clearHandledState()
            return@withLock ClipboardCaptureResult.IGNORED_EMPTY
        }

        if (config.ignoreSensitiveClips && isClipSensitive(clip.description)) {
            return@withLock ClipboardCaptureResult.IGNORED_SENSITIVE
        }

        val text = extractClipText(clip)
        if (text.isBlank()) {
            clearHandledState()
            return@withLock ClipboardCaptureResult.IGNORED_EMPTY
        }

        val clipTimestamp = clip.description?.timestamp ?: 0L
        val now = System.currentTimeMillis()

        val shouldSkip = synchronized(stateLock) {
            if (startGen != clearGeneration) {
                true
            } else if (fromSystemListener && now < suppressNextSystemEventUntil && text == lastClipSignature) {
                true
            } else if (
                dismissedClipSignature != null &&
                text == dismissedClipSignature &&
                (clipTimestamp == 0L || clipTimestamp == dismissedClipTimestamp) &&
                (!fromSystemListener || (clipTimestamp > 0L && clipTimestamp == dismissedClipTimestamp))
            ) {
                true
            } else if (!forceRefresh) {
                val matchesHandled = text == lastClipSignature &&
                    (clipTimestamp == 0L || clipTimestamp == lastClipDescriptionTimestamp)
                if (!fromSystemListener) {
                    matchesHandled
                } else {
                    (clipTimestamp > 0L && matchesHandled) ||
                        (text == lastClipSignature && (now - lastClipTimestamp) < 1200L)
                }
            } else {
                false
            }
        }

        if (shouldSkip) {
            return@withLock ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT
        }

        if (startGen != clearGeneration) {
            return@withLock ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT
        }

        recordHandledState(text = text, clipTimestamp = clipTimestamp, wallNow = now, clearDismissed = true)
        repository.saveCopiedText(text)
        return@withLock ClipboardCaptureResult.SAVED
    }

    /**
     * Records the current system clipboard as cleared so reopening the keyboard or
     * clipboard drawer does not resurrect deleted history, and clears the system clip when requested.
     */
    fun onHistoryCleared(clearSystemClipboard: Boolean) {
        val cm = clipboardManager
        val currentClip = try {
            cm?.primaryClip
        } catch (_: Exception) {
            null
        }
        val currentText = currentClip?.let { extractClipText(it) }?.takeIf { it.isNotBlank() }
        val currentClipTs = currentClip?.description?.timestamp ?: 0L

        synchronized(stateLock) {
            clearGeneration++
            val targetText = currentText ?: lastClipSignature
            val targetTs = if (currentText != null) currentClipTs else lastClipDescriptionTimestamp
            dismissedClipSignature = targetText
            dismissedClipTimestamp = targetTs
            if (targetText != null) {
                lastClipSignature = targetText
                lastClipDescriptionTimestamp = targetTs
            }
            lastClipTimestamp = System.currentTimeMillis()
            persistTrackingStateLocked()
        }

        if (clearSystemClipboard && cm != null) {
            suppressNextSystemEventUntil = System.currentTimeMillis() + 2000L
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cm.clearPrimaryClip()
                } else {
                    cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
    }

    fun copyToSystemClipboard(text: String, saveToHistory: Boolean = false) {
        val cm = clipboardManager ?: return
        val trimmed = text.trim()
        val now = System.currentTimeMillis()
        suppressNextSystemEventUntil = now + 2000L
        val clip = ClipData.newPlainText("SmartKey Clipboard", text)
        cm.setPrimaryClip(clip)
        val newClipTimestamp = runCatching { cm.primaryClip?.description?.timestamp ?: 0L }.getOrDefault(0L)
        recordHandledState(
            text = trimmed,
            clipTimestamp = newClipTimestamp,
            wallNow = now,
            clearDismissed = saveToHistory
        )
        if (saveToHistory) {
            scope.launch {
                repository.saveCopiedText(text)
            }
        }
    }

    private fun recordHandledState(
        text: String,
        clipTimestamp: Long,
        wallNow: Long,
        clearDismissed: Boolean
    ) {
        synchronized(stateLock) {
            lastClipSignature = text
            lastClipDescriptionTimestamp = clipTimestamp
            lastClipTimestamp = wallNow
            if (clearDismissed) {
                dismissedClipSignature = null
                dismissedClipTimestamp = 0L
            }
            persistTrackingStateLocked()
        }
    }

    private fun clearHandledState() {
        synchronized(stateLock) {
            lastClipSignature = null
            lastClipDescriptionTimestamp = 0L
            dismissedClipSignature = null
            dismissedClipTimestamp = 0L
            persistTrackingStateLocked()
        }
    }

    private fun persistTrackingStateLocked() {
        monitorPrefs.edit()
            .putString(KEY_LAST_HANDLED_TEXT, lastClipSignature)
            .putLong(KEY_LAST_HANDLED_TS, lastClipDescriptionTimestamp)
            .putString(KEY_DISMISSED_TEXT, dismissedClipSignature)
            .putLong(KEY_DISMISSED_TS, dismissedClipTimestamp)
            .apply()
    }

    private fun extractClipText(clip: ClipData): String {
        if (clip.itemCount <= 0) return ""
        if (clip.itemCount == 1) {
            val item = clip.getItemAt(0) ?: return ""
            val charSeq = item.text ?: item.coerceToText(context)
            return charSeq?.toString()?.trim().orEmpty()
        }
        return buildString {
            for (i in 0 until clip.itemCount) {
                val item = clip.getItemAt(i) ?: continue
                val text = (item.text ?: item.coerceToText(context))?.toString()?.trim()
                if (!text.isNullOrEmpty()) {
                    if (isNotEmpty()) append('\n')
                    append(text)
                }
            }
        }
    }

    private fun isClipSensitive(description: ClipDescription?): Boolean {
        if (description == null) return false
        val extras = description.extras ?: return false
        val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            "android.content.extra.IS_SENSITIVE"
        }
        return extras.getBoolean(sensitiveKey, false)
    }

    companion object {
        private const val MONITOR_PREFS_NAME = "smartkey_clipboard_monitor"
        private const val KEY_LAST_HANDLED_TEXT = "last_handled_text"
        private const val KEY_LAST_HANDLED_TS = "last_handled_ts"
        private const val KEY_DISMISSED_TEXT = "dismissed_text"
        private const val KEY_DISMISSED_TS = "dismissed_ts"

        fun isImeEnabled(context: Context): Boolean {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                ?: return false
            val packageName = context.packageName
            return imm.enabledInputMethodList.any { it.packageName == packageName }
        }

        fun isImeSelectedAsDefault(context: Context): Boolean {
            val currentIme = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            ) ?: return false
            return currentIme.startsWith(context.packageName)
        }
    }
}
