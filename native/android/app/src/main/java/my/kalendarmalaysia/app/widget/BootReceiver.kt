package my.kalendarmalaysia.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.planner.PlannerNotificationScheduler

/**
 * Restores WorkManager sync, Glance widgets, prayer-time alarms, and Planner
 * reminder/morning-summary alarms after device reboot, app update, or system clock/timezone changes.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_DATE_CHANGED,
                WidgetRefreshManager.ACTION_MIDNIGHT_REFRESH
            )
        ) return

        WidgetRefreshManager.schedule(context)
        WidgetRefreshManager.scheduleMidnightRefresh(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetRefreshManager.updateAll(context)
                PrayerNotificationScheduler.reschedule(context)
                PlannerNotificationScheduler.rescheduleAll(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
