package com.smartkey.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartkey.keyboard.clipboard.ClipboardCaptureResult
import com.smartkey.keyboard.clipboard.ClipboardMonitor
import com.smartkey.keyboard.data.db.SmartKeyDatabase
import com.smartkey.keyboard.data.prefs.KeyboardPreferences
import com.smartkey.keyboard.data.repository.ClipboardRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardMonitorTest {

    private lateinit var context: Context
    private lateinit var db: SmartKeyDatabase
    private lateinit var repository: ClipboardRepository
    private lateinit var preferences: KeyboardPreferences
    private lateinit var clipboardManager: ClipboardManager
    private lateinit var monitor: ClipboardMonitor
    private var fakeClockMillis: Long = 1_700_000_000_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        (context as? SmartKeyApplication)?.clipboardMonitor?.stopListening()
        context.getSharedPreferences("smartkey_clipboard_monitor", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.getSharedPreferences("smartkey_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        db = Room.inMemoryDatabaseBuilder(context, SmartKeyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ClipboardRepository(db.clipboardDao()) { fakeClockMillis }
        preferences = KeyboardPreferences(context)
        clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        monitor = ClipboardMonitor(context, repository, preferences)
    }

    @After
    fun tearDown() {
        monitor.stopListening()
        db.close()
    }

    @Test
    fun clearAllPreventsResurrectionWhenReopeningClipboard() = runTest {
        val copied = "03001234567\nalitest@gmail.com"
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", copied))

        val initial = monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        assertEquals(ClipboardCaptureResult.SAVED, initial)
        assertEquals(2, repository.getActiveEntries().size)

        // Confirm Clear All
        monitor.onHistoryCleared(clearSystemClipboard = true)
        repository.clearAll(includePinned = true)
        assertTrue(repository.getActiveEntries().isEmpty())

        // Simulate user tapping Back and reopening Clipboard / refocusing keyboard or app
        fakeClockMillis += 5_000L
        monitor.captureCurrentClipboard(forceRefresh = false)
        monitor.captureCurrentClipboard(forceRefresh = true)
        assertTrue(repository.getActiveEntries().isEmpty())
    }

    @Test
    fun keepPinnedClearPreventsResurrectionEvenWhenSystemClipUnchanged() = runTest {
        val copied = "03009998877"
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", copied))
        assertEquals(
            ClipboardCaptureResult.SAVED,
            monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        )
        assertEquals(1, repository.getActiveEntries().size)

        // Keep Pinned clears unpinned entries without wiping system clipboard
        monitor.onHistoryCleared(clearSystemClipboard = false)
        repository.clearAll(includePinned = false)
        assertTrue(repository.getActiveEntries().isEmpty())

        // Even if system clipboard still holds the cleared text, reopening must not bring it back
        fakeClockMillis += 10_000L
        assertEquals(
            ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT,
            monitor.captureCurrentClipboard(forceRefresh = false)
        )
        assertEquals(
            ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT,
            monitor.captureCurrentClipboard(forceRefresh = true)
        )
        assertTrue(repository.getActiveEntries().isEmpty())
    }

    @Test
    fun newCopyAfterClearIsCapturedWithFourHourRetention() = runTest {
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", "03001112233"))
        assertEquals(
            ClipboardCaptureResult.SAVED,
            monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        )

        monitor.onHistoryCleared(clearSystemClipboard = true)
        repository.clearAll(includePinned = true)
        assertTrue(repository.getActiveEntries().isEmpty())

        // User later copies a new number
        fakeClockMillis += 3_000L
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", "03114445566"))
        assertEquals(
            ClipboardCaptureResult.SAVED,
            monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        )

        val entries = repository.getActiveEntries()
        assertEquals(1, entries.size)
        assertEquals("03114445566", entries.first().content)
        assertEquals(
            fakeClockMillis + ClipboardRepository.RETENTION_MILLIS,
            entries.first().expiresAt
        )
    }

    @Test
    fun singleDeleteDoesNotResurrectOnKeyboardReopen() = runTest {
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", "03217778899"))
        assertEquals(
            ClipboardCaptureResult.SAVED,
            monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        )
        val entry = repository.getActiveEntries().single()

        repository.deleteEntry(entry.id)
        assertTrue(repository.getActiveEntries().isEmpty())

        // Reopening keyboard / clipboard must not re-save the deleted entry
        fakeClockMillis += 5_000L
        assertEquals(
            ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT,
            monitor.captureCurrentClipboard(forceRefresh = false)
        )
        assertTrue(repository.getActiveEntries().isEmpty())
    }

    @Test
    fun reopeningClipboardDoesNotResetFourHourTimer() = runTest {
        val start = fakeClockMillis
        clipboardManager.setPrimaryClip(ClipData.newPlainText("test", "user@example.com"))
        assertEquals(
            ClipboardCaptureResult.SAVED,
            monitor.captureCurrentClipboard(forceRefresh = false, fromSystemListener = true)
        )

        // 1 hour later, reopen clipboard multiple times
        fakeClockMillis = start + 60L * 60L * 1000L
        assertEquals(
            ClipboardCaptureResult.IGNORED_DUPLICATE_RECENT,
            monitor.captureCurrentClipboard(forceRefresh = false)
        )

        val entry = repository.getActiveEntries().single()
        assertEquals(start + ClipboardRepository.RETENTION_MILLIS, entry.expiresAt)
    }
}
