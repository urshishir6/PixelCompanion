package com.pixel.companion.security

import android.content.Context
import android.content.SharedPreferences
import com.pixel.companion.core.AiProviderType
import com.pixel.companion.core.AnimationIntensity
import com.pixel.companion.core.PixelSettings
import com.pixel.companion.core.SttProviderType
import com.pixel.companion.core.TtsProviderType
import com.pixel.companion.core.WakeWordEngineType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user settings and Android Keystore-encrypted API keys.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<PixelSettings> = _settings.asStateFlow()

    val current: PixelSettings
        get() = _settings.value

    private fun loadSettings(): PixelSettings {
        val aiProvider = enumOrDefault(prefs.getString(KEY_AI_PROVIDER, null), AiProviderType.OPENAI)
        val defaultModel = aiProvider.defaultModel

        return PixelSettings(
            aiProvider = aiProvider,
            aiModel = prefs.getString(KEY_AI_MODEL, defaultModel) ?: defaultModel,
            ttsProvider = enumOrDefault(prefs.getString(KEY_TTS_PROVIDER, null), TtsProviderType.ANDROID_LOCAL),
            openAiVoice = prefs.getString(KEY_OPENAI_VOICE, "coral") ?: "coral",
            elevenLabsVoiceId = prefs.getString(KEY_ELEVENLABS_VOICE, "21m00Tcm4TlvDq8ikWAM")
                ?: "21m00Tcm4TlvDq8ikWAM",
            speakingSpeed = prefs.getFloat(KEY_SPEAKING_SPEED, 1.0f).coerceIn(0.6f, 1.6f),
            streamingTtsEnabled = prefs.getBoolean(KEY_STREAMING_TTS, true),
            sttProvider = enumOrDefault(prefs.getString(KEY_STT_PROVIDER, null), SttProviderType.ANDROID_SPEECH),
            wakeWordEngine = enumOrDefault(
                prefs.getString(KEY_WAKE_WORD_ENGINE, null),
                WakeWordEngineType.MFCC_PERSONAL
            ),
            wakeWordSensitivity = prefs.getFloat(KEY_WAKE_SENSITIVITY, 0.65f).coerceIn(0.2f, 0.95f),
            backgroundWakeWordEnabled = prefs.getBoolean(KEY_BG_WAKE_WORD, false),
            micMuted = prefs.getBoolean(KEY_MIC_MUTED, false),
            use24HourTime = prefs.getBoolean(KEY_24H_TIME, false),
            weatherLocationName = prefs.getString(KEY_WEATHER_CITY, "Seoul") ?: "Seoul",
            weatherLatitude = prefs.getFloat(KEY_WEATHER_LAT, 37.5665f).toDouble(),
            weatherLongitude = prefs.getFloat(KEY_WEATHER_LON, 126.9780f).toDouble(),
            useFahrenheit = prefs.getBoolean(KEY_USE_FAHRENHEIT, false),
            memoryEnabled = prefs.getBoolean(KEY_MEMORY_ENABLED, true),
            proactiveInteractionEnabled = prefs.getBoolean(KEY_PROACTIVE, true),
            dailyBriefingEnabled = prefs.getBoolean(KEY_DAILY_BRIEFING, true),
            dailyBriefingHour = prefs.getInt(KEY_BRIEFING_HOUR, 8).coerceIn(0, 23),
            dailyBriefingMinute = prefs.getInt(KEY_BRIEFING_MIN, 0).coerceIn(0, 59),
            weatherAlertsEnabled = prefs.getBoolean(KEY_WEATHER_ALERTS, true),
            keepScreenAwake = prefs.getBoolean(KEY_KEEP_AWAKE, true),
            screenBrightness = prefs.getFloat(KEY_BRIGHTNESS, -1f),
            animationIntensity = enumOrDefault(
                prefs.getString(KEY_ANIM_INTENSITY, null),
                AnimationIntensity.FULL
            ),
            shakeSensitivity = prefs.getFloat(KEY_SHAKE_SENSITIVITY, 0.6f).coerceIn(0.2f, 1.0f),
            personalitySarcasmLevel = prefs.getFloat(KEY_SARCASM, 0.5f).coerceIn(0f, 1f),
            privacyStoreTranscripts = prefs.getBoolean(KEY_STORE_TRANSCRIPTS, true),
            openAiApiKey = readSecret(SEC_OPENAI_KEY),
            claudeApiKey = readSecret(SEC_CLAUDE_KEY),
            geminiApiKey = readSecret(SEC_GEMINI_KEY),
            elevenLabsApiKey = readSecret(SEC_ELEVENLABS_KEY),
            webSearchApiKey = readSecret(SEC_WEB_SEARCH_KEY)
        )
    }

    fun update(transform: (PixelSettings) -> PixelSettings) {
        val next = transform(_settings.value)
        saveSettings(next)
        _settings.value = next
    }

    private fun saveSettings(s: PixelSettings) {
        prefs.edit().apply {
            putString(KEY_AI_PROVIDER, s.aiProvider.name)
            putString(KEY_AI_MODEL, s.aiModel)
            putString(KEY_TTS_PROVIDER, s.ttsProvider.name)
            putString(KEY_OPENAI_VOICE, s.openAiVoice)
            putString(KEY_ELEVENLABS_VOICE, s.elevenLabsVoiceId)
            putFloat(KEY_SPEAKING_SPEED, s.speakingSpeed)
            putBoolean(KEY_STREAMING_TTS, s.streamingTtsEnabled)
            putString(KEY_STT_PROVIDER, s.sttProvider.name)
            putString(KEY_WAKE_WORD_ENGINE, s.wakeWordEngine.name)
            putFloat(KEY_WAKE_SENSITIVITY, s.wakeWordSensitivity)
            putBoolean(KEY_BG_WAKE_WORD, s.backgroundWakeWordEnabled)
            putBoolean(KEY_MIC_MUTED, s.micMuted)
            putBoolean(KEY_24H_TIME, s.use24HourTime)
            putString(KEY_WEATHER_CITY, s.weatherLocationName)
            putFloat(KEY_WEATHER_LAT, s.weatherLatitude.toFloat())
            putFloat(KEY_WEATHER_LON, s.weatherLongitude.toFloat())
            putBoolean(KEY_USE_FAHRENHEIT, s.useFahrenheit)
            putBoolean(KEY_MEMORY_ENABLED, s.memoryEnabled)
            putBoolean(KEY_PROACTIVE, s.proactiveInteractionEnabled)
            putBoolean(KEY_DAILY_BRIEFING, s.dailyBriefingEnabled)
            putInt(KEY_BRIEFING_HOUR, s.dailyBriefingHour)
            putInt(KEY_BRIEFING_MIN, s.dailyBriefingMinute)
            putBoolean(KEY_WEATHER_ALERTS, s.weatherAlertsEnabled)
            putBoolean(KEY_KEEP_AWAKE, s.keepScreenAwake)
            putFloat(KEY_BRIGHTNESS, s.screenBrightness)
            putString(KEY_ANIM_INTENSITY, s.animationIntensity.name)
            putFloat(KEY_SHAKE_SENSITIVITY, s.shakeSensitivity)
            putFloat(KEY_SARCASM, s.personalitySarcasmLevel)
            putBoolean(KEY_STORE_TRANSCRIPTS, s.privacyStoreTranscripts)
        }.apply()

        val prev = _settings.value
        if (s.openAiApiKey != prev.openAiApiKey) writeSecret(SEC_OPENAI_KEY, s.openAiApiKey)
        if (s.claudeApiKey != prev.claudeApiKey) writeSecret(SEC_CLAUDE_KEY, s.claudeApiKey)
        if (s.geminiApiKey != prev.geminiApiKey) writeSecret(SEC_GEMINI_KEY, s.geminiApiKey)
        if (s.elevenLabsApiKey != prev.elevenLabsApiKey) writeSecret(SEC_ELEVENLABS_KEY, s.elevenLabsApiKey)
        if (s.webSearchApiKey != prev.webSearchApiKey) writeSecret(SEC_WEB_SEARCH_KEY, s.webSearchApiKey)
    }

    fun getLastBriefingDate(): String = prefs.getString(KEY_LAST_BRIEFING_DATE, "") ?: ""

    fun setLastBriefingDate(date: String) {
        prefs.edit().putString(KEY_LAST_BRIEFING_DATE, date).apply()
    }

    fun getCachedWeatherJson(): String? = prefs.getString(KEY_CACHED_WEATHER, null)

    fun saveCachedWeatherJson(json: String) {
        prefs.edit().putString(KEY_CACHED_WEATHER, json).apply()
    }

    private fun readSecret(key: String): String {
        val encrypted = securePrefs.getString(key, null) ?: return ""
        return KeystoreCrypto.decrypt(encrypted)
    }

    private fun writeSecret(key: String, value: String) {
        val editor = securePrefs.edit()
        if (value.isBlank()) {
            editor.remove(key)
        } else {
            editor.putString(key, KeystoreCrypto.encrypt(value.trim()))
        }
        editor.apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "pixel_settings_prefs"
        private const val SECURE_PREFS_NAME = "pixel_secure_prefs"

        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_AI_MODEL = "ai_model"
        private const val KEY_TTS_PROVIDER = "tts_provider"
        private const val KEY_OPENAI_VOICE = "openai_voice"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice"
        private const val KEY_SPEAKING_SPEED = "speaking_speed"
        private const val KEY_STREAMING_TTS = "streaming_tts"
        private const val KEY_STT_PROVIDER = "stt_provider"
        private const val KEY_WAKE_WORD_ENGINE = "wake_word_engine"
        private const val KEY_WAKE_SENSITIVITY = "wake_sensitivity"
        private const val KEY_BG_WAKE_WORD = "bg_wake_word"
        private const val KEY_MIC_MUTED = "mic_muted"
        private const val KEY_24H_TIME = "use_24h_time"
        private const val KEY_WEATHER_CITY = "weather_city"
        private const val KEY_WEATHER_LAT = "weather_lat"
        private const val KEY_WEATHER_LON = "weather_lon"
        private const val KEY_USE_FAHRENHEIT = "use_fahrenheit"
        private const val KEY_MEMORY_ENABLED = "memory_enabled"
        private const val KEY_PROACTIVE = "proactive_interaction"
        private const val KEY_DAILY_BRIEFING = "daily_briefing"
        private const val KEY_BRIEFING_HOUR = "briefing_hour"
        private const val KEY_BRIEFING_MIN = "briefing_min"
        private const val KEY_WEATHER_ALERTS = "weather_alerts"
        private const val KEY_KEEP_AWAKE = "keep_awake"
        private const val KEY_BRIGHTNESS = "screen_brightness"
        private const val KEY_ANIM_INTENSITY = "anim_intensity"
        private const val KEY_SHAKE_SENSITIVITY = "shake_sensitivity"
        private const val KEY_SARCASM = "sarcasm_level"
        private const val KEY_STORE_TRANSCRIPTS = "store_transcripts"
        private const val KEY_LAST_BRIEFING_DATE = "last_briefing_date"
        private const val KEY_CACHED_WEATHER = "cached_weather_json"

        private const val SEC_OPENAI_KEY = "sec_openai"
        private const val SEC_CLAUDE_KEY = "sec_claude"
        private const val SEC_GEMINI_KEY = "sec_gemini"
        private const val SEC_ELEVENLABS_KEY = "sec_elevenlabs"
        private const val SEC_WEB_SEARCH_KEY = "sec_web_search"
    }
}
