package com.pixel.companion.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pixel.companion.data.db.PixelDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-registers pending reminders and alarms after tablet reboot or app update.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val scheduler = ReminderScheduler(context)
                val active = PixelDatabase.getInstance(context).reminderDao().getActiveReminders()
                val now = System.currentTimeMillis()
                for (reminder in active) {
                    if (reminder.triggerAtMillis > now) {
                        scheduler.scheduleAlarm(reminder)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
