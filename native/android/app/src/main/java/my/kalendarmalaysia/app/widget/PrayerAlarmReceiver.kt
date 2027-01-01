package my.kalendarmalaysia.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.azan.AzanPlaybackService
import my.kalendarmalaysia.app.azan.AzanSettingsStore

/**
 * Fires the scheduled azan via AzanPlaybackService (same path as Uji azan)
 * and immediately schedules the next enabled prayer alarm regardless of when Henti is pressed.
 */
class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayerKey = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_KEY) ?: return
        val prayerName = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_NAME) ?: prayerKey
        val prayerTime = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_TIME) ?: ""
        val zoneName = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_ZONE_NAME) ?: ""

        if (AzanSettingsStore.isEnabled(context) && AzanSettingsStore.isPrayerEnabled(context, prayerKey)) {
            AzanPlaybackService.startAzan(
                context = context,
                prayerKey = prayerKey,
                prayerName = prayerName,
                prayerTime = prayerTime,
                zoneName = zoneName,
                isTest = false
            )
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                PrayerNotificationScheduler.reschedule(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
