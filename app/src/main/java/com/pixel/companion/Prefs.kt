package com.pixel.companion

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.io.File
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * All settings. Ordinary settings live in SharedPreferences; the PC pairing code lives in
 * EncryptedSharedPreferences whose master key is held by the Android Keystore.
 * Keys are never written to logs.
 */
class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    val sp: SharedPreferences = app.getSharedPreferences("pixel_settings", Context.MODE_PRIVATE)

    private var secure: SharedPreferences? = null
    private val memSecrets = HashMap<String, String>()
    @Volatile var secureStorageProblem: String? = null

    private fun secrets(): SharedPreferences? {
        secure?.let { return it }
        synchronized(this) {
            secure?.let { return it }
            fun create(): SharedPreferences = EncryptedSharedPreferences.create(
                "pixel_secrets", MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC), app,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            secure = try {
                create()
            } catch (e: Exception) {
                // A corrupted keystore entry is a known failure mode on some old tablets: reset once.
                try {
                    File(app.applicationInfo.dataDir, "shared_prefs/pixel_secrets.xml").delete()
                    create()
                } catch (e2: Exception) {
                    secureStorageProblem = "Secure storage unavailable (${e2.javaClass.simpleName}); keys are kept in memory only."
                    null
                }
            }
            return secure
        }
    }

    private fun secret(k: String): String = secrets()?.getString(k, "") ?: memSecrets[k] ?: ""
    private fun putSecret(k: String, v: String) {
        val s = secrets()
        if (s != null) s.edit().putString(k, v.trim()).apply() else memSecrets[k] = v.trim()
    }

    private fun str(k: String, d: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString(k, d) ?: d
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { sp.edit().putString(k, value).apply() }
    }
    private fun bool(k: String, d: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { sp.edit().putBoolean(k, value).apply() }
    }
    private fun int(k: String, d: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { sp.edit().putInt(k, value).apply() }
    }
    private fun flt(k: String, d: Float) = object : ReadWriteProperty<Any?, Float> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getFloat(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) { sp.edit().putFloat(k, value).apply() }
    }

    // ---- Everything runs through your PC: AI (Ollama), ears (Whisper), voice (edge-tts) ----
    var pcHost by str("pc_host", "")
    var pcPort by int("pc_port", 8765)
    var pcToken: String get() = secret("pc_token") ; set(v) = putSecret("pc_token", v)
    var pcTarget by str("pc_target", "pc")                     // pc | auto | tablet : who "open YouTube", "volume up" etc. control
    var pcModel by str("pc_model", "")                         // blank = automatic (the PC picks your installed Qwen)
    var pcVoice by str("pc_voice", "en-US-AvaMultilingualNeural")   // Microsoft neural voice name
    var pcEngine by str("pc_engine", "edge")                   // edge (Microsoft neural, needs PC internet) | kokoro (offline, optional)
    var pcKokoroVoice by str("pc_kokoro_voice", "af_heart")
    fun pcConfigured() = pcHost.isNotBlank() && pcToken.isNotBlank()

    // ---- Voice ----
    var language by str("language", "en-US")
    var speechRate by flt("speech_rate", 1.0f)
    var followUp by bool("follow_up", true)
    var micDeviceId by int("mic_device", 0)

    // ---- Wake word / mic (Vosk: fully offline, no account, no key) ----
    var wakeEnabled by bool("wake_enabled", true)
    var wakePhrase by str("wake_phrase", "hey pixel")
    var micMuted by bool("mic_muted", false)

    // ---- Weather ----
    var city by str("city", "Seoul")
    var lat by flt("lat", 37.5665f)
    var lon by flt("lon", 126.9780f)
    var celsius by bool("celsius", true)
    var weatherCache by str("weather_cache", "")

    // ---- Memory / persona ----
    var memoryEnabled by bool("memory_enabled", true)
    var historyTurns by int("history_turns", 8)
    var userName by str("user_name", "")
    var personaNote by str("persona_note", "")

    // ---- Notifications / companion ----
    var briefingEnabled by bool("briefing_enabled", false)
    var briefingHour by int("briefing_hour", 8)
    var briefingMinute by int("briefing_minute", 0)
    var briefingNews by bool("briefing_news", true)
    var weatherAlerts by bool("weather_alerts", true)
    var proactive by bool("proactive", false)

    // ---- Display ----
    var showMouth by bool("show_mouth", false)                 // EMO-style: eyes only by default
    var theme by str("theme", "dark")                          // dark | light | auto
    var brightness by int("brightness", -1)                    // -1 = system, else 1..100
    var animIntensity by flt("anim_intensity", 1.0f)
    var batterySaver by bool("battery_saver", false)
    var sleepMinutes by int("sleep_minutes", 5)
    var kiosk by bool("kiosk", false)
    var keepCpuAwake by bool("keep_cpu", true)
    var onboarded by bool("onboarded", false)

    fun wipeAll() { sp.edit().clear().apply(); secrets()?.edit()?.clear()?.apply(); memSecrets.clear() }
}
