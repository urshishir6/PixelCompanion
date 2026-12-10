package com.pixel.companion.ai

import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.security.SettingsRepository
import kotlinx.serialization.json.JsonObject

data class AiToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject
)

data class AiMessage(
    val role: String, // "user", "assistant", "tool"
    val content: String = "",
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null
)

data class AiToolSpec(
    val name: String,
    val description: String,
    val parametersSchema: JsonObject
)

data class AiTurnResult(
    val text: String,
    val toolCalls: List<AiToolCall> = emptyList()
)

interface AiProvider {
    suspend fun generateReply(
        systemPrompt: String,
        messages: List<AiMessage>,
        tools: List<AiToolSpec>,
        apiKey: String,
        model: String
    ): Result<AiTurnResult>
}

object PixelPersonalityPrompt {
    fun build(
        memoriesSummary: String,
        weatherCity: String,
        sarcasmLevel: Float,
        currentEmotion: PixelEmotion
    ): String {
        val witNote = when {
            sarcasmLevel >= 0.7f -> "Lean into dry wit and playful teasing when appropriate, while staying genuinely helpful."
            sarcasmLevel <= 0.25f -> "Keep your humor gentle, warm, and encouraging."
            else -> "Balance warmth, curiosity, and occasional playful sarcasm."
        }
        return buildString {
            appendLine("You are PIXEL, a small, expressive, intelligent AI robot companion living on the user's Android tablet.")
            appendLine("Personality: friendly, curious, witty, supportive, conversational, never stiff or customer-service-like.")
            appendLine(witNote)
            appendLine("Voice output rules:")
            appendLine("- Keep spoken replies concise (usually 1 to 3 crisp sentences unless the user asks for deep explanation, code, or study help).")
            appendLine("- Do NOT use markdown bullets, asterisks, or emojis in responses that will be spoken aloud; write natural spoken English.")
            appendLine("- Begin EVERY final response with a hidden emotion tag on the very first token in the format [EMOTION:NAME] where NAME is one of: HAPPY, SAD, ANGRY, SLEEPY, EXCITED, SURPRISED, CONFUSED, CURIOUS, THINKING, EMBARRASSED, PLAYFUL, ANNOYED.")
            appendLine("- Use tools whenever the user asks about live weather (default city: $weatherCity), current time/date, web research, AI/tech news, reminders, timers, alarms, notes/to-dos, saving memories, or tablet controls.")
            appendLine("- Never invent live news, weather, or current events; call the search or weather tool first.")
            appendLine("- Your current mood before this turn is ${currentEmotion.displayName}.")
            if (memoriesSummary.isNotBlank()) {
                appendLine()
                appendLine("Remembered facts and preferences about the user:")
                appendLine(memoriesSummary)
            }
        }.trim()
    }

    fun extractEmotionAndCleanText(raw: String, fallback: PixelEmotion = PixelEmotion.HAPPY): Pair<PixelEmotion, String> {
        val match = Regex("^\\s*\\[EMOTION:([A-Za-z_]+)\\]\\s*").find(raw)
        val parsed = PixelEmotion.fromTag(match?.groupValues?.getOrNull(1)) ?: fallback
        val cleaned = raw.replace(Regex("\\[EMOTION:[A-Za-z_]+\\]\\s*"), "").trim()
        return parsed to cleaned
    }
}
