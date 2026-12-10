package com.pixel.companion.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // e.g., "preference", "fact", "person", "routine"
    val content: String,
    val importance: Int = 3, // 1..5
    val createdAt: Long = System.currentTimeMillis(),
    val lastAccessedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "user" or "assistant"
    val content: String,
    val emotion: String = "HAPPY",
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val triggerAtMillis: Long,
    val isAlarm: Boolean = false,
    val isRecurring: Boolean = false,
    val repeatIntervalMillis: Long = 0L,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "notes_todos")
data class NoteTodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isTodo: Boolean = true,
    val content: String,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "custom_commands")
data class CustomCommandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val triggerPhrase: String,
    val actionType: String, // "OPEN_APP", "SPEAK", "VOLUME", "HOME", "BRIGHTNESS"
    val actionPayload: String,
    val spokenResponse: String
)
