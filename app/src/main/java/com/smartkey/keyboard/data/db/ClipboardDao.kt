package com.smartkey.keyboard.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ClipboardDao {

    @Query(
        """
        SELECT * FROM clipboard_entries
        WHERE expiresAt > :now OR isPinned = 1
        ORDER BY createdAt DESC
        """
    )
    fun observeActiveEntries(now: Long): Flow<List<ClipboardEntryEntity>>

    @Query(
        """
        SELECT * FROM clipboard_entries
        WHERE expiresAt > :now OR isPinned = 1
        ORDER BY createdAt DESC
        """
    )
    suspend fun getActiveEntries(now: Long): List<ClipboardEntryEntity>

    @Query(
        """
        SELECT COUNT(*) FROM clipboard_entries
        WHERE expiresAt > :now OR isPinned = 1
        """
    )
    fun observeActiveCount(now: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM clipboard_entries WHERE expiresAt > :now OR isPinned = 1")
    suspend fun getActiveCount(now: Long): Int

    @Query("SELECT * FROM clipboard_entries WHERE content = :content LIMIT 1")
    suspend fun findByExactContent(content: String): ClipboardEntryEntity?

    @Query("SELECT * FROM clipboard_entries WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): ClipboardEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ClipboardEntryEntity): Long

    @Update
    suspend fun update(entry: ClipboardEntryEntity)

    @Transaction
    suspend fun saveBatchEntries(entries: List<ClipboardEntryEntity>, maxEntries: Int) {
        for (entry in entries) {
            val existing = findByExactContent(entry.content)
            if (existing != null) {
                update(
                    existing.copy(
                        normalizedDigits = entry.normalizedDigits,
                        isPhoneNumber = entry.isPhoneNumber,
                        createdAt = entry.createdAt,
                        expiresAt = entry.expiresAt
                    )
                )
            } else {
                insert(entry)
            }
        }
        trimBeyondCapacity(maxEntries)
    }

    @Query("UPDATE clipboard_entries SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query(
        """
        UPDATE clipboard_entries
        SET pasteCount = pasteCount + 1, lastPastedAt = :pastedAt
        WHERE id = :id
        """
    )
    suspend fun recordPaste(id: Long, pastedAt: Long)

    @Query("DELETE FROM clipboard_entries WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM clipboard_entries WHERE expiresAt <= :now AND isPinned = 0")
    suspend fun deleteExpired(now: Long): Int

    @Query(
        """
        DELETE FROM clipboard_entries
        WHERE isPinned = 0 AND id NOT IN (
            SELECT id FROM clipboard_entries
            ORDER BY isPinned DESC, createdAt DESC
            LIMIT :maxEntries
        )
        """
    )
    suspend fun trimBeyondCapacity(maxEntries: Int): Int

    @Query("DELETE FROM clipboard_entries WHERE isPinned = 0")
    suspend fun clearUnpinned(): Int

    @Query("DELETE FROM clipboard_entries")
    suspend fun clearAll(): Int
}
