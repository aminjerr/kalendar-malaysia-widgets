package my.kalendarmalaysia.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fires a scheduled prayer-time notification and rolls the schedule forward. */
class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayerKey = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_KEY) ?: return
        val prayerName = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_NAME) ?: prayerKey
        val prayerTime = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_PRAYER_TIME) ?: ""
        val zoneName = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_ZONE_NAME) ?: ""
        val lang = intent.getStringExtra(PrayerNotificationScheduler.EXTRA_LANG) ?: "ms"

        PrayerNotificationScheduler.showNotification(
            context = context,
            prayerKey = prayerKey,
            prayerName = prayerName,
            prayerTime = prayerTime,
            zoneName = zoneName,
            lang = lang
        )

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
