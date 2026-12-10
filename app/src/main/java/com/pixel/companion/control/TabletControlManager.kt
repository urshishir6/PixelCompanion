package com.pixel.companion.control

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import com.pixel.companion.security.SettingsRepository
import kotlin.math.roundToInt

data class ControlResult(
    val success: Boolean,
    val message: String,
    val needsPermissionHint: String? = null
)

/**
 * Safe, allowlisted Android tablet controller.
 * Never executes arbitrary shell commands or bypasses Android security boundaries.
 */
class TabletControlManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val allowlistedApps: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome"),
        "spotify" to listOf("com.spotify.music"),
        "youtube music" to listOf("com.google.android.apps.youtube.music"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar"),
        "maps" to listOf("com.google.android.apps.maps"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "gmail" to listOf("com.google.android.gm"),
        "settings" to listOf("com.android.settings")
    )

    fun adjustVolume(increase: Boolean): ControlResult {
        val direction = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        val pct = getVolumePercent()
        val verb = if (increase) "Turned volume up" else "Turned volume down"
        return ControlResult(true, "$verb to $pct percent.")
    }

    fun setVolumePercent(percent: Int): ControlResult {
        val clamped = percent.coerceIn(0, 100)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = ((clamped / 100f) * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return ControlResult(true, "Volume set to $clamped percent.")
    }

    fun muteVolume(mute: Boolean): ControlResult {
        val direction = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        return ControlResult(
            true,
            if (mute) "Muted media audio." else "Unmuted media audio."
        )
    }

    fun getVolumePercent(): Int {
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((cur.toFloat() / max) * 100f).roundToInt()
    }

    fun mediaCommand(command: String): ControlResult {
        val keyCode = when (command.lowercase().trim()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "resume", "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return ControlResult(false, "Unsupported media command: $command")
        }

        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))

        val spoken = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> "Playing media."
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "Paused playback."
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Toggled media playback."
            KeyEvent.KEYCODE_MEDIA_NEXT -> "Skipping to the next track."
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Going back to the previous track."
            else -> "Done."
        }
        return ControlResult(true, spoken)
    }

    fun openAllowlistedApp(appName: String): ControlResult {
        val normalized = appName.trim().lowercase()
        val packages = allowlistedApps.entries
            .firstOrNull { normalized.contains(it.key) }
            ?.value

        if (packages != null) {
            for (pkg in packages) {
                val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    return ControlResult(true, "Opening $appName.")
                }
            }
        }

        // Fallback category intents for generic browser or music requests
        if (normalized.contains("browser") || normalized.contains("chrome")) {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_BROWSER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return ControlResult(true, "Opening your web browser.")
            }
        }

        if (normalized.contains("music")) {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_MUSIC)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return ControlResult(true, "Opening your music app.")
            }
        }

        return ControlResult(
            false,
            "I couldn't find $appName installed on this tablet, or it isn't in my safe app list."
        )
    }

    fun goHome(): ControlResult {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(homeIntent)
        return ControlResult(true, "Going to the home screen.")
    }

    fun adjustBrightness(deltaPercent: Int? = null, targetPercent: Int? = null): ControlResult {
        val currentFraction = settingsRepository.current.screenBrightness.let {
            if (it < 0f) getSystemBrightnessFraction() else it
        }
        val nextFraction = when {
            targetPercent != null -> (targetPercent.coerceIn(5, 100) / 100f)
            deltaPercent != null -> (currentFraction + deltaPercent / 100f).coerceIn(0.08f, 1.0f)
            else -> currentFraction
        }

        // Always update Pixel's kiosk window brightness immediately
        settingsRepository.update { it.copy(screenBrightness = nextFraction) }

        val pct = (nextFraction * 100f).roundToInt()
        if (Settings.System.canWrite(context)) {
            val sysVal = (nextFraction * 255f).roundToInt().coerceIn(12, 255)
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                sysVal
            )
            return ControlResult(true, "Screen brightness set to $pct percent.")
        }

        return ControlResult(
            true,
            "Adjusted Pixel's screen brightness to $pct percent. For system-wide brightness across other apps, allow Modify System Settings in Pixel Settings.",
            needsPermissionHint = "WRITE_SETTINGS"
        )
    }

    fun lockScreen(): ControlResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return ControlResult(
                false,
                "Locking the screen via voice requires Android 9 or newer, or Device Admin permission.",
                needsPermissionHint = "ANDROID_VERSION"
            )
        }
        return if (PixelAccessibilityService.isEnabled()) {
            val ok = PixelAccessibilityService.lockScreen()
            if (ok) ControlResult(true, "Locking the screen.")
            else ControlResult(false, "Android didn't let me lock the screen right now.")
        } else {
            ControlResult(
                false,
                "Android requires Pixel's optional Accessibility Screen Lock helper to be turned on in Settings before I can lock the screen.",
                needsPermissionHint = "ACCESSIBILITY"
            )
        }
    }

    fun canWriteSystemSettings(): Boolean = Settings.System.canWrite(context)

    fun openWriteSettingsScreen() {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun getSystemBrightnessFraction(): Float {
        return try {
            val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 140)
            (raw / 255f).coerceIn(0.08f, 1.0f)
        } catch (_: Exception) {
            0.55f
        }
    }
}
