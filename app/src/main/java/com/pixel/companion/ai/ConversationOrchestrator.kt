package com.pixel.companion.ai

import com.pixel.companion.core.AiProviderType
import com.pixel.companion.core.NetworkMonitor
import com.pixel.companion.data.MemoryRepository
import com.pixel.companion.emotion.EmotionManager
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.security.SettingsRepository
import okhttp3.OkHttpClient

data class ConversationReply(
    val spokenText: String,
    val emotion: PixelEmotion,
    val handledLocally: Boolean
)

/**
 * Coordinates each user turn:
 * 1) Checks LocalIntentRouter first (time, volume, media, apps, timers, offline fallback)
 * 2) Loads relevant long-term memories + recent conversation history
 * 3) Runs the active AI provider (OpenAI / Claude / Gemini) with tool-calling loop
 * 4) Extracts Pixel's emotion tag and stores the turn in Room memory
 */
class ConversationOrchestrator(
    private val settingsRepository: SettingsRepository,
    private val memoryRepository: MemoryRepository,
    private val networkMonitor: NetworkMonitor,
    private val localIntentRouter: LocalIntentRouter,
    private val toolExecutor: PixelToolExecutor,
    private val emotionManager: EmotionManager,
    okHttpClient: OkHttpClient
) {
    private val openAiProvider = OpenAiProvider(okHttpClient)
    private val claudeProvider = ClaudeProvider(okHttpClient)
    private val geminiProvider = GeminiProvider(okHttpClient)

    suspend fun handleUserInput(userInput: String): ConversationReply {
        val cleanedInput = userInput.trim()
        val isOnline = networkMonitor.checkCurrentConnectivity()

        // Step 1: Fast local command router (saves cost & latency, works offline)
        localIntentRouter.tryHandleLocally(cleanedInput, isOnline)?.let { local ->
            memoryRepository.recordTurn("user", cleanedInput, PixelEmotion.LISTENING.name)
            memoryRepository.recordTurn("assistant", local.replyText, local.emotion.name)
            return ConversationReply(local.replyText, local.emotion, handledLocally = true)
        }

        // Step 2: Offline guard before cloud AI
        if (!isOnline) {
            val offlineMsg = "Looks like I'm offline right now. I can still check the time, set timers or reminders, and control volume or apps—or we can chat once Wi-Fi comes back!"
            return ConversationReply(offlineMsg, PixelEmotion.SAD, handledLocally = true)
        }

        val settings = settingsRepository.current
        val apiKey = settings.activeAiKey()
        if (apiKey.isBlank()) {
            val missingMsg = "I need an ${settings.aiProvider.displayName} API key in Settings before we can chat using cloud intelligence. My local voice controls, timers, and weather display still work!"
            return ConversationReply(missingMsg, PixelEmotion.CONFUSED, handledLocally = true)
        }

        // Step 3: Build context from memories + recent history
        val memories = memoryRepository.getContextMemories(cleanedInput, limit = 12)
        val memoryBlock = memories.joinToString("\n") { "- [${it.category}] ${it.content}" }
        val systemPrompt = PixelPersonalityPrompt.build(
            memoriesSummary = memoryBlock,
            weatherCity = settings.weatherLocationName,
            sarcasmLevel = settings.personalitySarcasmLevel,
            currentEmotion = emotionManager.state.value.emotion
        )

        val history = memoryRepository.getRecentConversationChronological(limit = 12)
        val conversation = history.map { AiMessage(role = it.role, content = it.content) }.toMutableList()
        conversation.add(AiMessage(role = "user", content = cleanedInput))

        val provider: AiProvider = when (settings.aiProvider) {
            AiProviderType.OPENAI -> openAiProvider
            AiProviderType.CLAUDE -> claudeProvider
            AiProviderType.GEMINI -> geminiProvider
        }

        // Step 4: Multi-hop tool calling loop (max 4 tool rounds)
        var finalRawText = ""
        for (hop in 0..4) {
            val turnRes = provider.generateReply(
                systemPrompt = systemPrompt,
                messages = conversation,
                tools = PixelToolDefinitions.allTools,
                apiKey = apiKey,
                model = settings.aiModel
            )

            val turn = turnRes.getOrElse { err ->
                val msg = "Oops, my ${settings.aiProvider.displayName} brain hit a snag: ${err.message ?: "network error"}."
                return ConversationReply(msg, PixelEmotion.CONFUSED, handledLocally = false)
            }

            if (turn.toolCalls.isEmpty() || hop == 4) {
                finalRawText = turn.text
                break
            }

            conversation.add(
                AiMessage(
                    role = "assistant",
                    content = turn.text,
                    toolCalls = turn.toolCalls
                )
            )
            for (tc in turn.toolCalls) {
                val toolOutput = toolExecutor.execute(tc.name, tc.arguments)
                conversation.add(
                    AiMessage(
                        role = "tool",
                        content = toolOutput,
                        toolCallId = tc.id,
                        toolName = tc.name
                    )
                )
            }
        }

        val (emotion, spokenText) = PixelPersonalityPrompt.extractEmotionAndCleanText(
            finalRawText.ifBlank { "Hmm, I lost my train of thought for a second. Ask me again?" },
            fallback = PixelEmotion.HAPPY
        )

        memoryRepository.recordTurn("user", cleanedInput, PixelEmotion.LISTENING.name)
        memoryRepository.recordTurn("assistant", spokenText, emotion.name)

        return ConversationReply(spokenText, emotion, handledLocally = false)
    }
}
