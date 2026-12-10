package com.pixel.companion.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MemoryEntity::class,
        ConversationMessageEntity::class,
        ReminderEntity::class,
        NoteTodoEntity::class,
        CustomCommandEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class PixelDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun conversationDao(): ConversationDao
    abstract fun reminderDao(): ReminderDao
    abstract fun noteTodoDao(): NoteTodoDao
    abstract fun customCommandDao(): CustomCommandDao

    companion object {
        @Volatile
        private var INSTANCE: PixelDatabase? = null

        fun getInstance(context: Context): PixelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PixelDatabase::class.java,
                    "pixel_database.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
