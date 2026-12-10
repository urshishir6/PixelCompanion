package com.pixel.companion.ai

import com.pixel.companion.control.TabletControlManager
import com.pixel.companion.data.MemoryRepository
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.reminders.ReminderScheduler
import com.pixel.companion.reminders.TimerManager
import com.pixel.companion.security.SettingsRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LocalIntentResult(
    val replyText: String,
    val emotion: PixelEmotion
)

/**
 * Deterministic fast-path router that executes simple tablet controls, time/date queries,
 * timers, basic reminders, and custom commands locally with zero cloud AI latency or API cost.
 */
class LocalIntentRouter(
    private val settingsRepository: SettingsRepository,
    private val tabletControlManager: TabletControlManager,
    private val timerManager: TimerManager,
    private val reminderScheduler: ReminderScheduler,
    private val memoryRepository: MemoryRepository
) {
    suspend fun tryHandleLocally(rawInput: String, isOnline: Boolean): LocalIntentResult? {
        val text = rawInput.trim().lowercase()
            .removePrefix("hey pixel")
            .removePrefix("ok pixel")
            .removePrefix("pixel")
            .trim(',', '.', ' ', '!', '?')

        if (text.isBlank()) {
            return LocalIntentResult("Hey! What's up?", PixelEmotion.CURIOUS)
        }

        // 1. User-defined custom commands
        val customCmds = memoryRepository.getCustomCommands()
        customCmds.firstOrNull { text.contains(it.triggerPhrase) }?.let { cmd ->
            when (cmd.actionType) {
                "OPEN_APP" -> tabletControlManager.openAllowlistedApp(cmd.actionPayload)
                "HOME" -> tabletControlManager.goHome()
                "VOLUME" -> tabletControlManager.setVolumePercent(cmd.actionPayload.toIntOrNull() ?: 50)
                "BRIGHTNESS" -> tabletControlManager.adjustBrightness(targetPercent = cmd.actionPayload.toIntOrNull() ?: 60)
            }
            return LocalIntentResult(
                cmd.spokenResponse.ifBlank { "Done!" },
                PixelEmotion.HAPPY
            )
        }

        // 2. Time & Date fast-path
        if (text.matches(Regex(".*\\b(what time is it|current time|tell me the time|what's the time)\\b.*"))) {
            val fmt = if (settingsRepository.current.use24HourTime) "HH:mm" else "h:mm a"
            val t = LocalTime.now().format(DateTimeFormatter.ofPattern(fmt))
            return LocalIntentResult("It's $t right now.", PixelEmotion.HAPPY)
        }

        if (text.matches(Regex(".*\\b(what date is it|today's date|what day is today|what day is it)\\b.*"))) {
            val d = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            return LocalIntentResult("Today is $d.", PixelEmotion.HAPPY)
        }

        // 3. Volume & Mute controls
        if (text.contains("increase volume") || text.contains("volume up") || text.contains("turn up the volume") || text.contains("louder")) {
            val res = tabletControlManager.adjustVolume(true)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text.contains("decrease volume") || text.contains("volume down") || text.contains("turn down the volume") || text.contains("quieter")) {
            val res = tabletControlManager.adjustVolume(false)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        Regex("(?:set )?volume (?:to )?(\\d{1,3})\\s*%?").find(text)?.let { m ->
            val pct = m.groupValues[1].toIntOrNull() ?: 50
            val res = tabletControlManager.setVolumePercent(pct)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text == "mute" || text.contains("mute volume") || text.contains("mute audio") || text.contains("mute sound")) {
            val res = tabletControlManager.muteVolume(true)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text == "unmute" || text.contains("unmute volume") || text.contains("unmute audio")) {
            val res = tabletControlManager.muteVolume(false)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }

        // 4. Brightness controls
        if (text.contains("brightness down") || text.contains("dim the screen") || text.contains("turn the screen brightness down") || text.contains("darker")) {
            val res = tabletControlManager.adjustBrightness(deltaPercent = -20)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text.contains("brightness up") || text.contains("brighten") || text.contains("turn the screen brightness up") || text.contains("brighter")) {
            val res = tabletControlManager.adjustBrightness(deltaPercent = 20)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        Regex("(?:set )?brightness (?:to )?(\\d{1,3})\\s*%?").find(text)?.let { m ->
            val pct = m.groupValues[1].toIntOrNull() ?: 60
            val res = tabletControlManager.adjustBrightness(targetPercent = pct)
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }

        // 5. Media playback
        if (text == "play music" || text == "play" || text == "resume" || text == "resume music") {
            val res = tabletControlManager.mediaCommand("play")
            return LocalIntentResult(res.message, PixelEmotion.PLAYFUL)
        }
        if (text == "pause" || text == "pause music" || text == "stop music") {
            val res = tabletControlManager.mediaCommand("pause")
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text == "next song" || text == "next track" || text == "skip song" || text == "next") {
            val res = tabletControlManager.mediaCommand("next")
            return LocalIntentResult(res.message, PixelEmotion.PLAYFUL)
        }
        if (text == "previous song" || text == "previous track" || text == "last song" || text == "previous") {
            val res = tabletControlManager.mediaCommand("previous")
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }

        // 6. Navigation & Lock
        if (text == "go home" || text == "home screen" || text == "go to home") {
            val res = tabletControlManager.goHome()
            return LocalIntentResult(res.message, PixelEmotion.HAPPY)
        }
        if (text == "lock screen" || text == "lock the screen" || text == "lock tablet") {
            val res = tabletControlManager.lockScreen()
            return LocalIntentResult(res.message, if (res.success) PixelEmotion.SLEEPY else PixelEmotion.CONFUSED)
        }

        // 7. Open allowlisted app
        Regex("^open\\s+(.+)$").find(text)?.let { m ->
            val appName = m.groupValues[1].trim()
            val res = tabletControlManager.openAllowlistedApp(appName)
            return LocalIntentResult(res.message, if (res.success) PixelEmotion.EXCITED else PixelEmotion.CONFUSED)
        }

        // 8. Local Timers
        Regex("(?:set )?(?:a )?timer for (\\d+)\\s*(second|seconds|sec|minute|minutes|min|hour|hours|hr)").find(text)?.let { m ->
            val amount = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2]
            val millis = when {
                unit.startsWith("sec") -> amount * 1_000L
                unit.startsWith("min") -> amount * 60_000L
                else -> amount * 3_600_000L
            }
            val timer = timerManager.startTimer(millis)
            return LocalIntentResult(
                "Timer set for $amount $unit. Counting down now!",
                PixelEmotion.HAPPY
            )
        }
        if (text.contains("cancel timer") || text.contains("stop timer")) {
            val count = timerManager.cancelAllTimers()
            val msg = if (count > 0) "Canceled $count active timer${if (count > 1) "s" else ""}." else "No timers are running right now."
            return LocalIntentResult(msg, PixelEmotion.HAPPY)
        }

        // 9. Simple offline reminder pattern: "remind me to <task> at 8 pm" or "in 10 minutes"
        Regex("remind me to (.+?) in (\\d+) (minute|minutes|hour|hours)").find(text)?.let { m ->
            val title = m.groupValues[1].trim()
            val amt = m.groupValues[2].toLongOrNull() ?: 10L
            val unit = m.groupValues[3]
            val delayMs = if (unit.startsWith("hour")) amt * 3_600_000L else amt * 60_000L
            reminderScheduler.createAndSchedule(title, System.currentTimeMillis() + delayMs)
            return LocalIntentResult("Got it. I'll remind you to $title in $amt $unit.", PixelEmotion.HAPPY)
        }

        Regex("remind me to (.+?) at (\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?").find(text)?.let { m ->
            val title = m.groupValues[1].trim()
            var hour = m.groupValues[2].toIntOrNull() ?: 8
            val minute = m.groupValues[3].toIntOrNull() ?: 0
            val amPm = m.groupValues[4]
            if (amPm == "pm" && hour < 12) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            var target = LocalDateTime.of(LocalDate.now(), LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
            if (!target.isAfter(LocalDateTime.now())) target = target.plusDays(1)
            val triggerMs = target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            reminderScheduler.createAndSchedule(title, triggerMs)
            val displayTime = target.format(DateTimeFormatter.ofPattern("h:mm a"))
            return LocalIntentResult("Got it. I'll remind you to $title at $displayTime.", PixelEmotion.HAPPY)
        }

        // 10. Offline fallback for simple queries when internet is unavailable
        if (!isOnline) {
            if (text.contains("memory") || text.contains("remember about me")) {
                val mems = memoryRepository.getContextMemories(limit = 5)
                val msg = if (mems.isEmpty()) "I don't have any saved memories yet."
                else "Here is what I remember locally: " + mems.joinToString(". ") { it.content }
                return LocalIntentResult(msg, PixelEmotion.CURIOUS)
            }
            if (text.contains("to do") || text.contains("todo")) {
                val todos = memoryRepository.getTodos().filter { !it.isDone }
                val msg = if (todos.isEmpty()) "Your to-do list is clear!"
                else "Your open to-dos: " + todos.joinToString(", ") { it.content }
                return LocalIntentResult(msg, PixelEmotion.HAPPY)
            }
            if (text.contains("weather") || text.contains("news") || text.contains("search")) {
                return LocalIntentResult(
                    "I'm offline right now, so I can't fetch live weather or search the internet. I can still handle time, timers, reminders, notes, and tablet controls!",
                    PixelEmotion.SAD
                )
            }
        }

        return null
    }
}
