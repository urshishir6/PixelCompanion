package com.pixel.companion.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.pixel.companion.data.db.PixelDatabase
import com.pixel.companion.data.db.ReminderEntity

class ReminderScheduler(private val context: Context) {

    private val alarmManager =
        context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    suspend fun createAndSchedule(
        title: String,
        triggerAtMillis: Long,
        isAlarm: Boolean = false,
        isRecurring: Boolean = false,
        repeatIntervalMillis: Long = 0L
    ): ReminderEntity {
        val dao = PixelDatabase.getInstance(context).reminderDao()
        val entity = ReminderEntity(
            title = title.trim(),
            triggerAtMillis = triggerAtMillis,
            isAlarm = isAlarm,
            isRecurring = isRecurring,
            repeatIntervalMillis = repeatIntervalMillis
        )
        val id = dao.insert(entity)
        val saved = entity.copy(id = id)
        scheduleAlarm(saved)
        return saved
    }

    fun scheduleAlarm(reminder: ReminderEntity) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderReceiver.EXTRA_TITLE, reminder.title)
            putExtra(ReminderReceiver.EXTRA_IS_ALARM, reminder.isAlarm)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerAt = reminder.triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    suspend fun cancelReminder(id: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
        }
        PixelDatabase.getInstance(context).reminderDao().deleteById(id)
    }

    fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
