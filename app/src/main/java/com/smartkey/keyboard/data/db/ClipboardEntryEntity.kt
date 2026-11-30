package com.smartkey.keyboard.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "clipboard_entries",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["expiresAt"]),
        Index(value = ["isPinned"]),
        Index(value = ["content"])
    ]
)
data class ClipboardEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val content: String,
    val normalizedDigits: String,
    val isPhoneNumber: Boolean,
    val isPinned: Boolean = false,
    val createdAt: Long,
    val expiresAt: Long,
    val lastPastedAt: Long? = null,
    val pasteCount: Int = 0
)
