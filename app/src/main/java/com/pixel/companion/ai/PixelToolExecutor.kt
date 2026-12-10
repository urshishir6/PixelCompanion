package com.pixel.companion.ai

import com.pixel.companion.control.TabletControlManager
import com.pixel.companion.data.MemoryRepository
import com.pixel.companion.emotion.EmotionManager
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.info.DailyBriefingManager
import com.pixel.companion.info.WeatherService
import com.pixel.companion.info.WebSearchService
import com.pixel.companion.reminders.ReminderScheduler
import com.pixel.companion.reminders.TimerManager
import com.pixel.companion.security.SettingsRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PixelToolExecutor(
    private val settingsRepository: SettingsRepository,
    private val memoryRepository: MemoryRepository,
    private val weatherService: WeatherService,
    private val webSearchService: WebSearchService,
    private val dailyBriefingManager: DailyBriefingManager,
    private val tabletControlManager: TabletControlManager,
    private val reminderScheduler: ReminderScheduler,
    private val timerManager: TimerManager,
    private val emotionManager: EmotionManager
) {
    suspend fun execute(name: String, args: JsonObject): String {
        return when (name) {
            "get_current_time_date" -> {
                val now = LocalDateTime.now()
                val zone = ZoneId.systemDefault().id
                val fmt = if (settingsRepository.current.use24HourTime) "HH:mm" else "h:mm a"
                val timeStr = now.format(DateTimeFormatter.ofPattern(fmt))
                val dateStr = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
                "Current time: $timeStr. Date: $dateStr. Timezone: $zone."
            }

            "get_weather" -> {
                val city = args["city"]?.jsonPrimitive?.content?.trim().orEmpty()
                val res = if (city.isNotEmpty()) {
                    weatherService.fetchWeatherForCity(city)
                } else {
                    weatherService.refreshConfiguredWeather()
                }
                res.fold(
                    onSuccess = { weatherService.formatSummaryForPrompt(it, settingsRepository.current.useFahrenheit) },
                    onFailure = { "Weather error: ${it.message ?: "Unable to fetch weather right now."}" }
                )
            }

            "search_web" -> {
                val query = args["query"]?.jsonPrimitive?.content.orEmpty()
                if (query.isBlank()) return "Missing search query."
                webSearchService.searchWeb(query).fold(
                    onSuccess = { items ->
                        if (items.isEmpty()) "No web search results found for \"$query\"."
                        else items.joinToString("\n") { "- [${it.source}] ${it.title}: ${it.snippet}" }
                    },
                    onFailure = { it.message ?: "Internet is unavailable." }
                )
            }

            "get_tech_ai_news" -> {
                val topic = args["topic"]?.jsonPrimitive?.content?.ifBlank { "AI" } ?: "AI"
                webSearchService.fetchAiAndTechNews(topic, limit = 5).fold(
                    onSuccess = { items ->
                        items.joinToString("\n") { "- ${it.title} (${it.snippet})" }
                    },
                    onFailure = { it.message ?: "Could not fetch tech news while offline." }
                )
            }

            "set_reminder" -> {
                val title = args["title"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (title.isBlank()) return "Reminder title cannot be empty."
                val minutesFromNow = args["minutes_from_now"]?.jsonPrimitive?.intOrNull
                val time24 = args["time_24h"]?.jsonPrimitive?.content?.trim().orEmpty()
                val isAlarm = args["is_alarm"]?.jsonPrimitive?.content?.equals("true", ignoreCase = true) == true

                val triggerMillis = computeTriggerMillis(minutesFromNow, time24)
                val saved = reminderScheduler.createAndSchedule(
                    title = title,
                    triggerAtMillis = triggerMillis,
                    isAlarm = isAlarm
                )
                val timeText = Instant.ofEpochMilli(saved.triggerAtMillis)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("h:mm a, MMM d"))
                "Scheduled ${if (isAlarm) "alarm" else "reminder"} \"${saved.title}\" for $timeText."
            }

            "set_timer" -> {
                val seconds = args["seconds"]?.jsonPrimitive?.intOrNull ?: 60
                val label = args["label"]?.jsonPrimitive?.content?.ifBlank { "Timer" } ?: "Timer"
                val timer = timerManager.startTimer(seconds * 1000L, label)
                "Started timer \"${timer.label}\" for ${TimerManager.formatDuration(timer.totalMillis)}."
            }

            "manage_todo_or_note" -> {
                val action = args["action"]?.jsonPrimitive?.content.orEmpty()
                val content = args["content"]?.jsonPrimitive?.content.orEmpty()
                when (action) {
                    "add_todo" -> {
                        if (content.isBlank()) "Nothing to add."
                        else {
                            memoryRepository.addNoteOrTodo(isTodo = true, content = content)
                            "Added \"$content\" to your to-do list."
                        }
                    }
                    "add_note" -> {
                        if (content.isBlank()) "Nothing to save."
                        else {
                            memoryRepository.addNoteOrTodo(isTodo = false, content = content)
                            "Saved note: \"$content\"."
                        }
                    }
                    "list_todos" -> {
                        val todos = memoryRepository.getTodos().filter { !it.isDone }
                        if (todos.isEmpty()) "Your to-do list is empty."
                        else todos.joinToString("; ") { it.content }
                    }
                    "list_notes" -> {
                        val notes = memoryRepository.getNotes()
                        if (notes.isEmpty()) "You have no saved notes."
                        else notes.take(8).joinToString("; ") { it.content }
                    }
                    else -> "Unknown note/todo action: $action"
                }
            }

            "save_memory" -> {
                val cat = args["category"]?.jsonPrimitive?.content ?: "fact"
                val content = args["content"]?.jsonPrimitive?.content.orEmpty()
                val imp = args["importance"]?.jsonPrimitive?.intOrNull ?: 3
                val ok = memoryRepository.saveMemory(cat, content, imp)
                if (ok) "Remembered: $content" else "Memory saving is currently disabled in settings."
            }

            "recall_memories" -> {
                val query = args["query"]?.jsonPrimitive?.content.orEmpty()
                val mems = memoryRepository.getContextMemories(query, limit = 10)
                if (mems.isEmpty()) "No matching memories found."
                else mems.joinToString("\n") { "- [${it.category}] ${it.content}" }
            }

            "control_tablet" -> {
                val cmd = args["command"]?.jsonPrimitive?.content.orEmpty()
                val valStr = args["value"]?.jsonPrimitive?.content.orEmpty()
                val result = when (cmd) {
                    "volume_up" -> tabletControlManager.adjustVolume(true)
                    "volume_down" -> tabletControlManager.adjustVolume(false)
                    "volume_set" -> tabletControlManager.setVolumePercent(valStr.toIntOrNull() ?: 50)
                    "mute" -> tabletControlManager.muteVolume(true)
                    "unmute" -> tabletControlManager.muteVolume(false)
                    "media_play" -> tabletControlManager.mediaCommand("play")
                    "media_pause" -> tabletControlManager.mediaCommand("pause")
                    "media_next" -> tabletControlManager.mediaCommand("next")
                    "media_previous" -> tabletControlManager.mediaCommand("previous")
                    "brightness_up" -> tabletControlManager.adjustBrightness(deltaPercent = 20)
                    "brightness_down" -> tabletControlManager.adjustBrightness(deltaPercent = -20)
                    "brightness_set" -> tabletControlManager.adjustBrightness(targetPercent = valStr.toIntOrNull() ?: 60)
                    "open_app" -> tabletControlManager.openAllowlistedApp(valStr)
                    "go_home" -> tabletControlManager.goHome()
                    "lock_screen" -> tabletControlManager.lockScreen()
                    else -> return "Unsupported tablet control command: $cmd"
                }
                result.message
            }

            "get_calendar_events" -> {
                val events = dailyBriefingManager.getUpcomingCalendarEvents()
                if (events.isEmpty()) {
                    "No upcoming calendar events found (or calendar permission is not granted)."
                } else {
                    val fmt = DateTimeFormatter.ofPattern("h:mm a")
                    events.joinToString("\n") {
                        val t = Instant.ofEpochMilli(it.startMillis).atZone(ZoneId.systemDefault()).format(fmt)
                        "- $t: ${it.title}"
                    }
                }
            }

            "set_pixel_expression" -> {
                val emotionName = args["emotion"]?.jsonPrimitive?.content
                val emotion = PixelEmotion.fromTag(emotionName) ?: PixelEmotion.HAPPY
                emotionManager.setEmotion(emotion, holdMillis = 6_000L)
                "Expression updated to ${emotion.displayName}."
            }

            else -> "Unknown tool: $name"
        }
    }

    private fun computeTriggerMillis(minutesFromNow: Int?, time24: String): Long {
        if (minutesFromNow != null && minutesFromNow > 0) {
            return System.currentTimeMillis() + minutesFromNow * 60_000L
        }
        if (time24.matches(Regex("^\\d{1,2}:\\d{2}$"))) {
            val parts = time24.split(":")
            val h = parts[0].toInt().coerceIn(0, 23)
            val m = parts[1].toInt().coerceIn(0, 59)
            val now = LocalDateTime.now()
            var target = LocalDateTime.of(LocalDate.now(), LocalTime.of(h, m))
            if (!target.isAfter(now)) {
                target = target.plusDays(1)
            }
            return target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        return System.currentTimeMillis() + 15 * 60_000L
    }
}
