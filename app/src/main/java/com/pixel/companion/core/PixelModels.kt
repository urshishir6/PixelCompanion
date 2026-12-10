package com.pixel.companion.core

import kotlinx.serialization.Serializable

enum class AiProviderType(val displayName: String, val defaultModel: String, val models: List<String>) {
    OPENAI(
        displayName = "OpenAI",
        defaultModel = "gpt-4o-mini",
        models = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1")
    ),
    CLAUDE(
        displayName = "Anthropic Claude",
        defaultModel = "claude-3-5-haiku-latest",
        models = listOf("claude-3-5-haiku-latest", "claude-3-5-sonnet-latest", "claude-sonnet-4-20250514")
    ),
    GEMINI(
        displayName = "Google Gemini",
        defaultModel = "gemini-2.5-flash",
        models = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")
    )
}

enum class TtsProviderType(val displayName: String) {
    OPENAI_TTS("OpenAI Neural Voice"),
    ELEVENLABS("ElevenLabs Voice"),
    ANDROID_LOCAL("Device Local TTS (Offline)")
}

enum class SttProviderType(val displayName: String) {
    ANDROID_SPEECH("Android Speech Recognizer"),
    OPENAI_WHISPER("OpenAI Whisper"),
    VOSK_OFFLINE("Vosk Offline Recognizer")
}

enum class WakeWordEngineType(val displayName: String) {
    MFCC_PERSONAL("Offline Personal Voiceprint (Zero Download)"),
    VOSK_GRAMMAR("Vosk Offline \"Hey Pixel\" Model"),
    MANUAL_ONLY("Manual Tap-to-Talk Only")
}

enum class AnimationIntensity(val displayName: String, val targetFpsHint: Int, val glowEnabled: Boolean) {
    FULL("Full (Smooth + Glow)", 60, true),
    BALANCED("Balanced", 45, true),
    BATTERY_SAVER("Battery Saver (Low CPU)", 24, false)
}

enum class InteractionStatus(val label: String) {
    STANDBY("Standby"),
    LISTENING("Listening..."),
    THINKING("Thinking..."),
    SPEAKING("Speaking"),
    MUTED("Mic Muted"),
    OFFLINE("Offline Mode")
}

@Serializable
data class DailyForecast(
    val date: String,
    val weatherCode: Int,
    val conditionText: String,
    val tempMaxC: Double,
    val tempMinC: Double,
    val rainProbabilityMax: Int
)

@Serializable
data class WeatherData(
    val city: String,
    val latitude: Double,
    val longitude: Double,
    val temperatureC: Double,
    val apparentTempC: Double,
    val humidityPercent: Int,
    val windSpeedKmh: Double,
    val rainProbability: Int,
    val weatherCode: Int,
    val conditionText: String,
    val isDay: Boolean,
    val dailyForecast: List<DailyForecast> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val isCached: Boolean = false
)

data class SearchResultItem(
    val title: String,
    val snippet: String,
    val url: String = "",
    val source: String = ""
)

data class ActiveTimer(
    val id: String,
    val label: String,
    val totalMillis: Long,
    val remainingMillis: Long,
    val isRunning: Boolean
)

data class CompanionBanner(
    val id: String,
    val title: String,
    val message: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class PixelSettings(
    val aiProvider: AiProviderType = AiProviderType.OPENAI,
    val aiModel: String = AiProviderType.OPENAI.defaultModel,
    val ttsProvider: TtsProviderType = TtsProviderType.ANDROID_LOCAL,
    val openAiVoice: String = "coral",
    val elevenLabsVoiceId: String = "21m00Tcm4TlvDq8ikWAM",
    val speakingSpeed: Float = 1.0f,
    val streamingTtsEnabled: Boolean = true,
    val sttProvider: SttProviderType = SttProviderType.ANDROID_SPEECH,
    val wakeWordEngine: WakeWordEngineType = WakeWordEngineType.MFCC_PERSONAL,
    val wakeWordSensitivity: Float = 0.65f,
    val backgroundWakeWordEnabled: Boolean = false,
    val micMuted: Boolean = false,
    val use24HourTime: Boolean = false,
    val weatherLocationName: String = "Seoul",
    val weatherLatitude: Double = 37.5665,
    val weatherLongitude: Double = 126.9780,
    val useFahrenheit: Boolean = false,
    val memoryEnabled: Boolean = true,
    val proactiveInteractionEnabled: Boolean = true,
    val dailyBriefingEnabled: Boolean = true,
    val dailyBriefingHour: Int = 8,
    val dailyBriefingMinute: Int = 0,
    val weatherAlertsEnabled: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val screenBrightness: Float = -1f, // -1f = system default, 0.05f..1.0f = custom
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val shakeSensitivity: Float = 0.6f,
    val personalitySarcasmLevel: Float = 0.5f,
    val privacyStoreTranscripts: Boolean = true,
    // Encrypted API keys loaded safely into memory
    val openAiApiKey: String = "",
    val claudeApiKey: String = "",
    val geminiApiKey: String = "",
    val elevenLabsApiKey: String = "",
    val webSearchApiKey: String = ""
) {
    fun activeAiKey(): String = when (aiProvider) {
        AiProviderType.OPENAI -> openAiApiKey
        AiProviderType.CLAUDE -> claudeApiKey
        AiProviderType.GEMINI -> geminiApiKey
    }
}
