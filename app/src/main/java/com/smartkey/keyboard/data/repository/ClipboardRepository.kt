package com.smartkey.keyboard.data.repository

import com.smartkey.keyboard.clipboard.PhoneNumberDetector
import com.smartkey.keyboard.data.db.ClipboardDao
import com.smartkey.keyboard.data.db.ClipboardEntryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ClipboardRepository(
    private val dao: ClipboardDao,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val writeMutex = Mutex()

    fun observeActiveEntries(): Flow<List<ClipboardEntryEntity>> {
        return dao.observeActiveEntries(clock())
    }

    fun observeActiveCount(): Flow<Int> {
        return dao.observeActiveCount(clock())
    }

    suspend fun getActiveEntries(): List<ClipboardEntryEntity> {
        val now = clock()
        dao.deleteExpired(now)
        return dao.getActiveEntries(now)
    }

    suspend fun getActiveCount(): Int {
        val now = clock()
        dao.deleteExpired(now)
        return dao.getActiveCount(now)
    }

    suspend fun saveCopiedText(rawText: String): Long? = writeMutex.withLock {
        val content = rawText.trim()
        if (content.isEmpty()) return@withLock null

        val now = clock()
        dao.deleteExpired(now)

        if (PhoneNumberDetector.isContactList(content)) {
            val items = PhoneNumberDetector.extractContacts(content).distinct()
            if (items.size >= 2) {
                val batch = items.mapIndexed { index, item ->
                    ClipboardEntryEntity(
                        content = item,
                        normalizedDigits = PhoneNumberDetector.extractDigits(item),
                        isPhoneNumber = PhoneNumberDetector.isPhoneNumber(item),
                        isPinned = false,
                        createdAt = now - index,
                        expiresAt = now + RETENTION_MILLIS
                    )
                }
                dao.saveBatchEntries(batch, MAX_ENTRIES)
                return@withLock dao.findByExactContent(items.first())?.id
            }
        }

        val existing = dao.findByExactContent(content)
        val isPhone = PhoneNumberDetector.isPhoneNumber(content) ||
            PhoneNumberDetector.extractPhoneNumbers(content).size >= 2
        val digits = PhoneNumberDetector.extractDigits(content)

        val savedId = if (existing != null) {
            val refreshed = existing.copy(
                normalizedDigits = digits,
                isPhoneNumber = isPhone,
                createdAt = now,
                expiresAt = now + RETENTION_MILLIS
            )
            dao.update(refreshed)
            existing.id
        } else {
            val entry = ClipboardEntryEntity(
                content = content,
                normalizedDigits = digits,
                isPhoneNumber = isPhone,
                isPinned = false,
                createdAt = now,
                expiresAt = now + RETENTION_MILLIS
            )
            dao.insert(entry)
        }

        dao.trimBeyondCapacity(MAX_ENTRIES)
        savedId
    }

    /**
     * Records a paste interaction without deleting or removing the entry.
     * Supports repeated pasting of phone numbers and text entries.
     */
    suspend fun recordPaste(id: Long) {
        dao.recordPaste(id, clock())
    }

    suspend fun setPinned(id: Long, pinned: Boolean) {
        dao.setPinned(id, pinned)
    }

    suspend fun deleteEntry(id: Long) = writeMutex.withLock {
        dao.deleteById(id)
    }

    /**
     * Removes a single phone number or email at [numberIndex] from a bulk-copied entry
     * without affecting the remaining items or their 6-hour retention timer.
     */
    suspend fun removeSingleNumberAtIndex(
        entryId: Long,
        numberIndex: Int
    ): List<String> = writeMutex.withLock {
        val entry = dao.findById(entryId) ?: return@withLock emptyList()
        val items = PhoneNumberDetector.extractContacts(entry.content).toMutableList()
        if (numberIndex !in items.indices) return@withLock items

        items.removeAt(numberIndex)
        if (items.isEmpty()) {
            dao.deleteById(entryId)
            return@withLock emptyList()
        }

        val updatedContent = items.joinToString("\n")
        val updated = entry.copy(
            content = updatedContent,
            normalizedDigits = PhoneNumberDetector.extractDigits(updatedContent),
            isPhoneNumber = PhoneNumberDetector.isPhoneNumber(updatedContent) ||
                PhoneNumberDetector.extractPhoneNumbers(updatedContent).size >= 2
        )
        dao.update(updated)
        items
    }

    suspend fun clearAll(includePinned: Boolean = true) = writeMutex.withLock {
        if (includePinned) {
            dao.clearAll()
        } else {
            dao.clearUnpinned()
        }
    }

    suspend fun purgeExpired(): Int {
        return dao.deleteExpired(clock())
    }

    suspend fun findById(id: Long): ClipboardEntryEntity? = dao.findById(id)

    fun filterEntries(
        entries: List<ClipboardEntryEntity>,
        query: String,
        filterMode: ClipboardFilterMode
    ): List<ClipboardEntryEntity> {
        val trimmedQuery = query.trim()
        val queryDigits = PhoneNumberDetector.extractDigits(trimmedQuery)

        return entries.filter { entry ->
            val modeMatch = when (filterMode) {
                ClipboardFilterMode.ALL -> true
                ClipboardFilterMode.PHONE_NUMBERS -> entry.isPhoneNumber ||
                    PhoneNumberDetector.isEmail(entry.content) ||
                    PhoneNumberDetector.extractContacts(entry.content).isNotEmpty()
                ClipboardFilterMode.PINNED -> entry.isPinned
            }
            if (!modeMatch) return@filter false
            if (trimmedQuery.isEmpty()) return@filter true

            entry.content.contains(trimmedQuery, ignoreCase = true) ||
                (queryDigits.length >= 2 && entry.normalizedDigits.contains(queryDigits))
        }
    }

    companion object {
        const val RETENTION_HOURS = 6L
        const val RETENTION_MILLIS = RETENTION_HOURS * 60L * 60L * 1000L
        const val MAX_ENTRIES = 1000

        fun formatRemainingTime(entry: ClipboardEntryEntity, now: Long): String {
            if (entry.isPinned) {
                return "Pinned • Saved"
            }
            val remainingMs = entry.expiresAt - now
            if (remainingMs <= 0L) {
                return "Expiring"
            }
            val totalMinutes = remainingMs / 60_000L
            val hours = totalMinutes / 60L
            val minutes = totalMinutes % 60L
            return when {
                hours > 0L -> "${hours}h ${minutes}m left"
                minutes > 0L -> "${minutes}m left"
                else -> "< 1m left"
            }
        }
    }
}

enum class ClipboardFilterMode {
    ALL,
    PHONE_NUMBERS,
    PINNED
}
