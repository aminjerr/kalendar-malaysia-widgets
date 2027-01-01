package my.kalendarmalaysia.app.widget

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import my.kalendarmalaysia.app.azan.AzanPlaybackService
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import org.json.JSONArray
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

private val Context.alarmStore by preferencesDataStore(name = "kalendar_prayer_alarms")

/**
 * Schedules ONLY the single next enabled azan alarm from the cached JAKIM e-Solat
 * snapshot (30+ days offline). Cancels any previous schedule before creating a new one
 * so duplicate alarms never occur.
 */
object PrayerNotificationScheduler {
    const val CHANNEL_ID = AzanPlaybackService.CHANNEL_ID
    const val EXTRA_PRAYER_KEY = "prayer_key"
    const val EXTRA_PRAYER_NAME = "prayer_name"
    const val EXTRA_PRAYER_TIME = "prayer_time"
    const val EXTRA_PRAYER_DATE = "prayer_date"
    const val EXTRA_ZONE_NAME = "zone_name"
    const val EXTRA_LANG = "lang"

    private const val NEXT_ALARM_REQUEST_CODE = 44001
    private val KEY_SCHEDULED_CODES = stringPreferencesKey("scheduled_request_codes")

    private val PRAYERS = listOf(
        Triple("fajr", "Subuh", "Subuh (Fajr)"),
        Triple("dhuhr", "Zohor", "Zohor (Dhuhr)"),
        Triple("asr", "Asar", "Asar (Asr)"),
        Triple("maghrib", "Maghrib", "Maghrib"),
        Triple("isha", "Isyak", "Isyak (Isha)")
    )

    fun ensureChannel(context: Context) {
        AzanPlaybackService.ensureSilentAlertChannel(context)
    }

    fun hasNotificationPermission(context: Context): Boolean =
        AzanSettingsStore.hasNotificationPermission(context)

    fun canScheduleExact(context: Context): Boolean =
        AzanSettingsStore.hasExactAlarmPermission(context)

    private fun timeOf(day: PrayerDay, key: String): String = when (key) {
        "fajr" -> day.fajr
        "dhuhr" -> day.dhuhr
        "asr" -> day.asr
        "maghrib" -> day.maghrib
        else -> day.isha
    }

    suspend fun cancelAll(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Cancel current single next alarm slot
        run {
            val pi = PendingIntent.getBroadcast(
                context,
                NEXT_ALARM_REQUEST_CODE,
                Intent(context, PrayerAlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        // Also cancel any legacy bulk-scheduled alarms from earlier APK versions
        val raw = context.alarmStore.data.first()[KEY_SCHEDULED_CODES]
        if (!raw.isNullOrBlank()) {
            val arr = try { JSONArray(raw) } catch (_: Exception) { null }
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val code = arr.optInt(i, -1)
                    if (code < 0) continue
                    val pi = PendingIntent.getBroadcast(
                        context,
                        code,
                        Intent(context, PrayerAlarmReceiver::class.java),
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (pi != null) {
                        am.cancel(pi)
                        pi.cancel()
                    }
                }
            }
        }
        context.alarmStore.edit { it.remove(KEY_SCHEDULED_CODES) }
        AzanSettingsStore.saveNextScheduled(context, null, null, null, null, false)
    }

    /**
     * Cancels previous alarms and schedules the single next enabled prayer alarm.
     * Rolls over automatically to tomorrow's first enabled prayer when all today's passed.
     */
    suspend fun reschedule(context: Context): Int {
        ensureChannel(context)
        cancelAll(context)

        if (!AzanSettingsStore.isEnabled(context)) return 0
        if (!hasNotificationPermission(context)) return 0

        val snapshot = WidgetRepository.read(context)
        if (snapshot == null || snapshot.prayerDays.isEmpty()) {
            AzanSettingsStore.setLastSyncError(
                context,
                "Cache waktu solat tiada. Sambung internet untuk muat turun jadual JAKIM."
            )
            return 0
        }

        val enabledPrayers = PRAYERS.filter { (key, _, _) ->
            AzanSettingsStore.isPrayerEnabled(context, key)
        }
        if (enabledPrayers.isEmpty()) return 0

        val now = ZonedDateTime.now(MYT)
        val storedZone = WidgetLocationStore.zoneByCode(WidgetLocationStore.readZone(context))
        val zoneLabel = "${storedZone.code} · ${storedZone.name.substringBefore(",").trim()}"

        // Find the earliest future enabled prayer across all cached days (30+ days)
        for (day in snapshot.prayerDays.sortedBy { it.date }) {
            val date = try { LocalDate.parse(day.date) } catch (_: Exception) { continue }
            for ((key, ms, _) in enabledPrayers) {
                val timeStr = timeOf(day, key)
                val localTime = try { LocalTime.parse(timeStr) } catch (_: Exception) { continue }
                val triggerAt = ZonedDateTime.of(date, localTime, MYT)
                if (!triggerAt.isAfter(now)) continue

                val intent = Intent(context, PrayerAlarmReceiver::class.java).apply {
                    action = "my.kalendarmalaysia.app.ACTION_PRAYER_ALARM"
                    putExtra(EXTRA_PRAYER_KEY, key)
                    putExtra(EXTRA_PRAYER_NAME, ms)
                    putExtra(EXTRA_PRAYER_TIME, timeStr)
                    putExtra(EXTRA_PRAYER_DATE, day.date)
                    putExtra(EXTRA_ZONE_NAME, zoneLabel)
                    putExtra(EXTRA_LANG, "ms")
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    NEXT_ALARM_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val triggerMillis = triggerAt.toInstant().toEpochMilli()
                val exactAllowed = canScheduleExact(context)
                var usedExact = false

                try {
                    if (exactAllowed) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                        usedExact = true
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    }
                } catch (_: SecurityException) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                }

                context.alarmStore.edit {
                    it[KEY_SCHEDULED_CODES] = JSONArray().put(NEXT_ALARM_REQUEST_CODE).toString()
                }
                AzanSettingsStore.saveNextScheduled(
                    context = context,
                    key = key,
                    name = ms,
                    time = timeStr,
                    date = day.date,
                    isExact = usedExact
                )
                return 1
            }
        }

        // All cached dates have expired!
        AzanSettingsStore.setLastSyncError(
            context,
            "Cache waktu solat telah tamat. Sambung internet untuk kemas kini jadual JAKIM."
        )
        return 0
    }
}
