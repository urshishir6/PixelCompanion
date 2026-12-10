package com.pixel.companion.data

import com.pixel.companion.data.db.ConversationMessageEntity
import com.pixel.companion.data.db.CustomCommandEntity
import com.pixel.companion.data.db.MemoryEntity
import com.pixel.companion.data.db.NoteTodoEntity
import com.pixel.companion.data.db.PixelDatabase
import com.pixel.companion.data.db.ReminderEntity
import com.pixel.companion.security.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MemoryExportBundle(
    val exportedAtMillis: Long,
    val memories: List<MemoryEntity>,
    val notesAndTodos: List<NoteTodoEntity>,
    val customCommands: List<CustomCommandEntity>
)

class MemoryRepository(
    private val db: PixelDatabase,
    private val settingsRepository: SettingsRepository
) {
    private val json = Json { prettyPrint = true }

    val memories: Flow<List<MemoryEntity>> = db.memoryDao().observeAll()
    val recentMessages: Flow<List<ConversationMessageEntity>> = db.conversationDao().observeRecentDesc(40)
    val reminders: Flow<List<ReminderEntity>> = db.reminderDao().observeAll()
    val notesAndTodos: Flow<List<NoteTodoEntity>> = db.noteTodoDao().observeAll()
    val customCommands: Flow<List<CustomCommandEntity>> = db.customCommandDao().observeAll()

    suspend fun saveMemory(category: String, content: String, importance: Int = 3): Boolean {
        if (!settingsRepository.current.memoryEnabled) return false
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return false
        val existing = db.memoryDao().search(trimmed.take(32))
        if (existing.any { it.content.equals(trimmed, ignoreCase = true) }) {
            return true
        }
        db.memoryDao().insert(
            MemoryEntity(
                category = category.ifBlank { "fact" },
                content = trimmed,
                importance = importance.coerceIn(1, 5)
            )
        )
        return true
    }

    suspend fun getContextMemories(query: String = "", limit: Int = 15): List<MemoryEntity> {
        if (!settingsRepository.current.memoryEnabled) return emptyList()
        val matched = if (query.isNotBlank()) {
            val words = query.split(" ").filter { it.length > 3 }.take(4)
            words.flatMap { db.memoryDao().search(it) }.distinctBy { it.id }
        } else {
            emptyList()
        }
        val top = db.memoryDao().getTopMemories(limit)
        return (matched + top).distinctBy { it.id }.take(limit).onEach {
            db.memoryDao().touch(it.id)
        }
    }

    suspend fun deleteMemory(id: Long) = db.memoryDao().deleteById(id)

    suspend fun clearAllMemories() = db.memoryDao().deleteAll()

    suspend fun recordTurn(role: String, content: String, emotion: String = "HAPPY") {
        if (!settingsRepository.current.privacyStoreTranscripts) return
        db.conversationDao().insert(
            ConversationMessageEntity(role = role, content = content, emotion = emotion)
        )
    }

    suspend fun getRecentConversationChronological(limit: Int = 14): List<ConversationMessageEntity> {
        if (!settingsRepository.current.privacyStoreTranscripts) return emptyList()
        return db.conversationDao().getRecentMessagesDesc(limit).reversed()
    }

    suspend fun clearConversationHistory() = db.conversationDao().clearAll()

    suspend fun addNoteOrTodo(isTodo: Boolean, content: String): Long {
        return db.noteTodoDao().insert(NoteTodoEntity(isTodo = isTodo, content = content.trim()))
    }

    suspend fun getTodos(): List<NoteTodoEntity> = db.noteTodoDao().getByType(isTodo = true)

    suspend fun getNotes(): List<NoteTodoEntity> = db.noteTodoDao().getByType(isTodo = false)

    suspend fun toggleTodoDone(id: Long, done: Boolean) = db.noteTodoDao().setDone(id, done)

    suspend fun deleteNoteOrTodo(item: NoteTodoEntity) = db.noteTodoDao().delete(item)

    suspend fun addCustomCommand(
        triggerPhrase: String,
        actionType: String,
        actionPayload: String,
        spokenResponse: String
    ): Long {
        return db.customCommandDao().insert(
            CustomCommandEntity(
                triggerPhrase = triggerPhrase.trim().lowercase(),
                actionType = actionType,
                actionPayload = actionPayload.trim(),
                spokenResponse = spokenResponse.trim()
            )
        )
    }

    suspend fun getCustomCommands(): List<CustomCommandEntity> = db.customCommandDao().getAll()

    suspend fun deleteCustomCommand(id: Long) = db.customCommandDao().deleteById(id)

    suspend fun exportMemoriesAsJson(): String {
        val bundle = MemoryExportBundle(
            exportedAtMillis = System.currentTimeMillis(),
            memories = db.memoryDao().getTopMemories(500),
            notesAndTodos = db.noteTodoDao().getByType(true) + db.noteTodoDao().getByType(false),
            customCommands = db.customCommandDao().getAll()
        )
        return json.encodeToString(bundle)
    }
}
