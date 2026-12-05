package com.smartkey.keyboard

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smartkey.keyboard.data.db.SmartKeyDatabase
import com.smartkey.keyboard.data.repository.ClipboardFilterMode
import com.smartkey.keyboard.data.repository.ClipboardRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardRepositoryTest {

    private var fakeClockMillis: Long = 1_700_000_000_000L
    private lateinit var db: SmartKeyDatabase
    private lateinit var repository: ClipboardRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, SmartKeyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ClipboardRepository(db.clipboardDao()) { fakeClockMillis }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun capacitySupportsAtLeast1000EntriesNewestFirst() = runTest {
        for (i in 1..1000) {
            fakeClockMillis += 1_000L
            val content = if (i % 2 == 0) "+1 555 ${1000 + i}" else "Copied note #$i"
            repository.saveCopiedText(content)
        }

        val active = repository.getActiveEntries()
        assertEquals(1000, active.size)
        // Newest copied entry must be first
        assertEquals("+1 555 2000", active.first().content)
        assertEquals("Copied note #1", active.last().content)

        // Adding 1001st trims oldest unpinned while maintaining 1000 capacity
        fakeClockMillis += 1_000L
        repository.saveCopiedText("Copied note #1001")
        val after1001 = repository.getActiveEntries()
        assertEquals(1000, after1001.size)
        assertEquals("Copied note #1001", after1001.first().content)
        assertFalse(after1001.any { it.content == "Copied note #1" })
    }

    @Test
    fun retentionLastsSixHoursAndExpiresAfterSixHours() = runTest {
        val start = fakeClockMillis
        repository.saveCopiedText("0300-1234567")

        // At 1m elapsed -> still active with 5h 59m remaining
        fakeClockMillis = start + 60_000L
        val afterOneMinute = repository.getActiveEntries()
        assertEquals(1, afterOneMinute.size)
        assertEquals("5h 59m left", ClipboardRepository.formatRemainingTime(afterOneMinute.first(), fakeClockMillis))

        // At 5h 59m 59s elapsed -> still active with < 1m remaining
        fakeClockMillis = start + ClipboardRepository.RETENTION_MILLIS - 1_000L
        val beforeExpiry = repository.getActiveEntries()
        assertEquals(1, beforeExpiry.size)
        assertEquals("0300-1234567", beforeExpiry.first().content)
        assertEquals("< 1m left", ClipboardRepository.formatRemainingTime(beforeExpiry.first(), fakeClockMillis))

        // Exactly at 6h 00m 00s -> expired & purged
        fakeClockMillis = start + ClipboardRepository.RETENTION_MILLIS
        val afterExpiry = repository.getActiveEntries()
        assertTrue(afterExpiry.isEmpty())
    }

    @Test
    fun pasteDoesNotDeleteEntryAndAllowsRepeatedPasting() = runTest {
        val phoneId = repository.saveCopiedText("+1 (555) 867-5309")!!
        fakeClockMillis += 1_000L
        repository.saveCopiedText("Second text entry")

        // Paste the phone number 5 times in a row
        repeat(5) {
            fakeClockMillis += 500L
            repository.recordPaste(phoneId)
        }

        val entries = repository.getActiveEntries()
        assertEquals(2, entries.size)

        val pastedPhone = repository.findById(phoneId)
        assertNotNull(pastedPhone)
        assertEquals(5, pastedPhone!!.pasteCount)
        assertEquals("+1 (555) 867-5309", pastedPhone.content)

        // Other entry unaffected
        assertTrue(entries.any { it.content == "Second text entry" })

        // Remains until user manually deletes it (swipe-left or delete button)
        repository.deleteEntry(phoneId)
        val afterManualDelete = repository.getActiveEntries()
        assertEquals(1, afterManualDelete.size)
        assertEquals("Second text entry", afterManualDelete.first().content)
    }

    @Test
    fun pinnedEntrySurvivesAndFiltersAndClearsProperly() = runTest {
        val start = fakeClockMillis
        val id1 = repository.saveCopiedText("(800) 555-0199")!!
        fakeClockMillis += 1_000L
        repository.saveCopiedText("Temporary OTP 9281")

        repository.setPinned(id1, true)

        // Advance past 6h: unpinned expires, pinned stays
        fakeClockMillis = start + ClipboardRepository.RETENTION_MILLIS + 60_000L
        val after6h = repository.getActiveEntries()
        assertEquals(1, after6h.size)
        assertEquals("(800) 555-0199", after6h.first().content)
        assertEquals("Pinned • Saved", ClipboardRepository.formatRemainingTime(after6h.first(), fakeClockMillis))

        // Search by normalized phone digits without punctuation
        val searchMatches = repository.filterEntries(after6h, "800555", ClipboardFilterMode.PHONE_NUMBERS)
        assertEquals(1, searchMatches.size)

        // Clear unpinned keeps pinned; clearAll(true) removes everything
        fakeClockMillis += 1_000L
        repository.saveCopiedText("Another note")
        repository.clearAll(includePinned = false)
        assertEquals(1, repository.getActiveEntries().size)

        repository.clearAll(includePinned = true)
        assertEquals(0, repository.getActiveEntries().size)
    }

    @Test
    fun clipboardHistoryPersistsAcrossDatabaseReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "restart_test_clipboard.db"
        context.deleteDatabase(dbName)

        val db1 = Room.databaseBuilder(context, SmartKeyDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val repo1 = ClipboardRepository(db1.clipboardDao()) { fakeClockMillis }
        val savedId = repo1.saveCopiedText("+1 415 555 0142")!!
        repo1.recordPaste(savedId)
        db1.close()

        // Simulate app restart / keyboard reopen within 6 hours
        fakeClockMillis += 60L * 60L * 1000L // +1 hour
        val db2 = Room.databaseBuilder(context, SmartKeyDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val repo2 = ClipboardRepository(db2.clipboardDao()) { fakeClockMillis }
        val restored = repo2.getActiveEntries()
        assertEquals(1, restored.size)
        assertEquals("+1 415 555 0142", restored.first().content)
        assertEquals(1, restored.first().pasteCount)
        db2.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun bulk1000NumbersSupportsPasteWithoutDeleteAndIndividualDeletion() = runTest {
        val bulk1000 = (1..1000).joinToString("\n") { i -> "0300${1000000 + i}" }
        repository.saveCopiedText(bulk1000)

        // Copying 1000 phone numbers populates 1000 individual entries in clipboard list in order
        val all1000 = repository.getActiveEntries()
        assertEquals(1000, all1000.size)
        assertEquals("03001000001", all1000.first().content)
        assertEquals("03001001000", all1000.last().content)

        // Pasting 1 number or pasting all does NOT auto-delete any number
        val firstEntry = all1000.first()
        repository.recordPaste(firstEntry.id)
        all1000.forEach { repository.recordPaste(it.id) }
        assertEquals(1000, repository.getActiveEntries().size)

        // Deleting 1 specific number (03001000002) leaves 999 numbers persisted
        val secondEntry = all1000[1]
        assertEquals("03001000002", secondEntry.content)
        repository.deleteEntry(secondEntry.id)
        val afterDelete = repository.getActiveEntries()
        assertEquals(999, afterDelete.size)
        assertFalse(afterDelete.any { it.content == "03001000002" })
        assertTrue(afterDelete.any { it.content == "03001000001" })
        assertTrue(afterDelete.any { it.content == "03001001000" })

        // Mixed prose entry with 2 numbers still supports removeSingleNumberAtIndex
        fakeClockMillis += 1_000L
        val mixedId = repository.saveCopiedText("Ali: 03001112234\nSara: 03001112235")!!
        val remainingMixed = repository.removeSingleNumberAtIndex(mixedId, 0)
        assertEquals(listOf("03001112235"), remainingMixed)
    }

    @Test
    fun bulk1000EmailsAndMixedWhatsAppBlockWorkUpTo1000() = runTest {
        val bulk1000Emails = (1..1000).joinToString("\n") { i -> "abx${100000000 + i}@gmail.com" }
        repository.saveCopiedText(bulk1000Emails)

        val all1000 = repository.getActiveEntries()
        assertEquals(1000, all1000.size)
        assertEquals("abx100000001@gmail.com", all1000.first().content)
        assertEquals("abx100001000@gmail.com", all1000.last().content)

        // All 1000 emails appear in the PHONE_NUMBERS ("Nums & Mail") filter
        val filtered = repository.filterEntries(all1000, "", ClipboardFilterMode.PHONE_NUMBERS)
        assertEquals(1000, filtered.size)

        // Deleting 1 email leaves 999 persisted
        repository.deleteEntry(all1000[1].id)
        assertEquals(999, repository.getActiveEntries().size)

        // Mixed WhatsApp copy with emails supports removeSingleNumberAtIndex on individual email
        fakeClockMillis += 1_000L
        val whatsappId = repository.saveCopiedText(
            "[11/28, 4:09 PM] Somi Mughal:\nabx049252792@gmail.com\nxyz146280092@gmail.com"
        )!!
        val remainingEmails = repository.removeSingleNumberAtIndex(whatsappId, 0)
        assertEquals(listOf("xyz146280092@gmail.com"), remainingEmails)
    }
}
