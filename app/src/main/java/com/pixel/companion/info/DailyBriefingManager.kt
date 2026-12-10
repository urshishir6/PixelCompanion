package com.pixel.companion.info

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.pixel.companion.data.db.PixelDatabase
import com.pixel.companion.security.SettingsRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class CalendarEventInfo(
    val title: String,
    val startMillis: Long,
    val location: String
)

/**
 * Generates Pixel's Daily Companion briefing (greeting, time, weather, reminders,
 * optional calendar events, and top tech/AI news).
 */
class DailyBriefingManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val weatherService: WeatherService,
    private val webSearchService: WebSearchService,
    private val database: PixelDatabase
) {
    fun shouldTriggerScheduledBriefing(): Boolean {
        val s = settingsRepository.current
        if (!s.dailyBriefingEnabled) return false
        val today = LocalDate.now().toString()
        if (settingsRepository.getLastBriefingDate() == today) return false
        val now = LocalTime.now()
        val target = LocalTime.of(s.dailyBriefingHour, s.dailyBriefingMinute)
        return !now.isBefore(target)
    }

    suspend fun buildDailyBriefing(markAsDeliveredToday: Boolean = true): String {
        val settings = settingsRepository.current
        if (markAsDeliveredToday) {
            settingsRepository.setLastBriefingDate(LocalDate.now().toString())
        }

        val now = LocalTime.now()
        val greeting = when (now.hour) {
            in 5..11 -> "Good morning!"
            in 12..17 -> "Good afternoon!"
            else -> "Good evening!"
        }
        val timeFmt = if (settings.use24HourTime) "HH:mm" else "h:mm a"
        val timeStr = now.format(DateTimeFormatter.ofPattern(timeFmt))
        val dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))

        val sb = StringBuilder()
        sb.append("$greeting It's $timeStr on $dateStr. ")

        // Weather
        val weatherRes = weatherService.refreshConfiguredWeather()
        weatherRes.getOrNull()?.let { w ->
            val temp = weatherService.formatTemperature(w.temperatureC, settings.useFahrenheit)
            sb.append("Outside in ${w.city}, it's $temp with ${w.conditionText.lowercase()}. ")
            if (w.rainProbability >= 50) {
                sb.append("There's a ${w.rainProbability}% chance of rain, so maybe grab an umbrella. ")
            }
        }

        // Upcoming reminders today
        val activeReminders = database.reminderDao().getActiveReminders()
        val endOfDay = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val todayReminders = activeReminders.filter { it.triggerAtMillis <= endOfDay }
        if (todayReminders.isNotEmpty()) {
            val names = todayReminders.take(3).joinToString(", ") { it.title }
            sb.append("You have ${todayReminders.size} reminder${if (todayReminders.size > 1) "s" else ""} lined up: $names. ")
        }

        // Calendar events if permission granted
        val events = getUpcomingCalendarEvents(limit = 3)
        if (events.isNotEmpty()) {
            val fmt = DateTimeFormatter.ofPattern(timeFmt)
            val summary = events.joinToString(", ") { ev ->
                val t = Instant.ofEpochMilli(ev.startMillis).atZone(ZoneId.systemDefault()).toLocalTime().format(fmt)
                "${ev.title} at $t"
            }
            sb.append("On your calendar: $summary. ")
        }

        // Selected tech/AI headline
        val news = webSearchService.fetchAiAndTechNews("AI", limit = 2).getOrNull().orEmpty()
        if (news.isNotEmpty()) {
            sb.append("In tech news, ${news.first().title}.")
        }

        return sb.toString().trim()
    }

    fun getUpcomingCalendarEvents(limit: Int = 5): List<CalendarEventInfo> {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()

        val events = mutableListOf<CalendarEventInfo>()
        val now = System.currentTimeMillis()
        val end = now + 24L * 60 * 60 * 1000
        val projection = arrayOf(
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.EVENT_LOCATION
        )
        val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val selectionArgs = arrayOf(now.toString(), end.toString())

        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext() && events.size < limit) {
                    val title = cursor.getString(0) ?: continue
                    val start = cursor.getLong(1)
                    val loc = cursor.getString(2).orEmpty()
                    events.add(CalendarEventInfo(title, start, loc))
                }
            }
        } catch (_: Exception) {
        }
        return events
    }
}
