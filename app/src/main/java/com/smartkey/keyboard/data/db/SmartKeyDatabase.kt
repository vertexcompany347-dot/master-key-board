package com.smartkey.keyboard.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ClipboardEntryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SmartKeyDatabase : RoomDatabase() {

    abstract fun clipboardDao(): ClipboardDao

    companion object {
        @Volatile
        private var INSTANCE: SmartKeyDatabase? = null

        fun getInstance(context: Context): SmartKeyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartKeyDatabase::class.java,
                    "smartkey_clipboard.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
