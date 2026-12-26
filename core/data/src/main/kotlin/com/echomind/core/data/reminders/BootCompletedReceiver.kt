package com.echomind.core.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.echomind.core.data.prefs.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Restores scheduled daily practice reminders automatically after phone reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val settings = SettingsDataStore(context.applicationContext).settingsFlow.first()
                if (settings.reminderEnabled) {
                    ReminderScheduler.scheduleDaily(
                        context.applicationContext,
                        settings.reminderHour,
                        settings.reminderMinute
                    )
                }
            }
            pendingResult.finish()
        }
    }
}
