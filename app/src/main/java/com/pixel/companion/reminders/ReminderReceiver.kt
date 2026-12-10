package com.pixel.companion.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pixel.companion.MainActivity
import com.pixel.companion.R
import com.pixel.companion.data.db.PixelDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

data class FiredReminderEvent(
    val id: Long,
    val title: String,
    val isAlarm: Boolean
)

object ReminderEventBus {
    private val _fired = MutableSharedFlow<FiredReminderEvent>(extraBufferCapacity = 8)
    val fired = _fired.asSharedFlow()

    fun emit(event: FiredReminderEvent) {
        _fired.tryEmit(event)
    }
}

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Pixel Reminder"
        val isAlarm = intent.getBooleanExtra(EXTRA_IS_ALARM, false)

        showNotification(context, reminderId, title, isAlarm)
        ReminderEventBus.emit(FiredReminderEvent(reminderId, title, isAlarm))

        if (reminderId > 0) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = PixelDatabase.getInstance(context).reminderDao()
                    val entity = dao.getById(reminderId)
                    if (entity != null) {
                        if (entity.isRecurring && entity.repeatIntervalMillis > 0L) {
                            val next = entity.copy(
                                triggerAtMillis = System.currentTimeMillis() + entity.repeatIntervalMillis
                            )
                            dao.update(next)
                            ReminderScheduler(context).scheduleAlarm(next)
                        } else {
                            dao.markCompleted(reminderId)
                        }
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private fun showNotification(context: Context, id: Long, title: String, isAlarm: Boolean) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.channel_reminders_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_reminders_desc)
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            id.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentTitle(if (isAlarm) "Pixel Alarm" else "Pixel Reminder")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingOpen)
            .build()

        nm.notify(5000 + id.toInt(), notif)
    }

    companion object {
        const val CHANNEL_ID = "pixel_reminders_channel"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_IS_ALARM = "extra_is_alarm"
    }
}
