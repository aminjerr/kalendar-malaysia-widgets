package my.kalendarmalaysia.app.widget

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import my.kalendarmalaysia.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

private val Context.alarmStore by preferencesDataStore(name = "kalendar_prayer_alarms")

/**
 * Schedules native Android prayer-time notifications from the shared
 * WidgetRepository snapshot so the app, widgets, and alarms never diverge.
 */
object PrayerNotificationScheduler {
    const val CHANNEL_ID = "prayer_reminders"
    const val EXTRA_PRAYER_KEY = "prayer_key"
    const val EXTRA_PRAYER_NAME = "prayer_name"
    const val EXTRA_PRAYER_TIME = "prayer_time"
    const val EXTRA_PRAYER_DATE = "prayer_date"
    const val EXTRA_ZONE_NAME = "zone_name"
    const val EXTRA_LANG = "lang"

    private const val DAYS_AHEAD = 7
    private val KEY_SCHEDULED_CODES = stringPreferencesKey("scheduled_request_codes")

    private val PRAYERS = listOf(
        Triple("fajr", "Subuh", "Subuh (Fajr)"),
        Triple("dhuhr", "Zohor", "Zohor (Dhuhr)"),
        Triple("asr", "Asar", "Asar (Asr)"),
        Triple("maghrib", "Maghrib", "Maghrib"),
        Triple("isha", "Isyak", "Isyak (Isha)")
    )

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Peringatan Waktu Solat",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi peringatan waktu solat berdasarkan jadual rasmi JAKIM e-Solat"
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun timeOf(day: PrayerDay, key: String): String = when (key) {
        "fajr" -> day.fajr
        "dhuhr" -> day.dhuhr
        "asr" -> day.asr
        "maghrib" -> day.maghrib
        else -> day.isha
    }

    private fun requestCodeFor(date: LocalDate, prayerIndex: Int): Int {
        // Deterministic positive int unique per date + prayer slot to prevent duplicates.
        val dayPart = (date.toEpochDay() % 100_000L).toInt()
        return dayPart * 10 + prayerIndex
    }

    private fun pendingIntent(
        context: Context,
        requestCode: Int,
        intent: Intent
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    suspend fun cancelAll(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val raw = context.alarmStore.data.first()[KEY_SCHEDULED_CODES] ?: return
        val arr = try { JSONArray(raw) } catch (_: Exception) { return }
        for (i in 0 until arr.length()) {
            val code = arr.optInt(i, -1)
            if (code < 0) continue
            val intent = Intent(context, PrayerAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                code,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        context.alarmStore.edit { it.remove(KEY_SCHEDULED_CODES) }
    }

    /**
     * Cancels previous alarms and reschedules upcoming enabled prayers
     * within [DAYS_AHEAD] days from the cached snapshot in DataStore.
     */
    suspend fun reschedule(context: Context): Int {
        ensureChannel(context)
        cancelAll(context)

        val snapshot = WidgetRepository.read(context) ?: return 0
        if (!hasNotificationPermission(context)) return 0

        val notifyObj = snapshot.raw.optJSONObject("notify") ?: JSONObject()
        val enabledKeys = PRAYERS.mapIndexedNotNull { idx, (key, ms, en) ->
            if (notifyObj.optBoolean(key, false)) Triple(idx, key, ms to en) else null
        }
        if (enabledKeys.isEmpty()) return 0

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exact = canScheduleExact(context)
        val now = ZonedDateTime.now(MYT)
        val maxDate = now.toLocalDate().plusDays(DAYS_AHEAD.toLong())
        val codes = JSONArray()
        var count = 0

        for (day in snapshot.prayerDays.sortedBy { it.date }) {
            val date = try { LocalDate.parse(day.date) } catch (_: Exception) { continue }
            if (date.isAfter(maxDate)) break
            for ((idx, key, names) in enabledKeys) {
                val timeStr = timeOf(day, key)
                val localTime = try { LocalTime.parse(timeStr) } catch (_: Exception) { continue }
                val triggerAt = ZonedDateTime.of(date, localTime, MYT)
                if (!triggerAt.isAfter(now)) continue

                val requestCode = requestCodeFor(date, idx)
                val intent = Intent(context, PrayerAlarmReceiver::class.java).apply {
                    action = "my.kalendarmalaysia.app.ACTION_PRAYER_ALARM"
                    putExtra(EXTRA_PRAYER_KEY, key)
                    putExtra(EXTRA_PRAYER_NAME, if (snapshot.en) names.second else names.first)
                    putExtra(EXTRA_PRAYER_TIME, timeStr)
                    putExtra(EXTRA_PRAYER_DATE, day.date)
                    putExtra(EXTRA_ZONE_NAME, snapshot.zoneName)
                    putExtra(EXTRA_LANG, snapshot.language)
                }
                val pi = pendingIntent(context, requestCode, intent)
                val triggerMillis = triggerAt.toInstant().toEpochMilli()
                try {
                    if (exact) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    }
                    codes.put(requestCode)
                    count++
                } catch (_: SecurityException) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    codes.put(requestCode)
                    count++
                }
            }
        }

        context.alarmStore.edit { it[KEY_SCHEDULED_CODES] = codes.toString() }
        return count
    }

    fun showNotification(
        context: Context,
        prayerKey: String,
        prayerName: String,
        prayerTime: String,
        zoneName: String,
        lang: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val en = lang == "en"
        val title = if (en) "Prayer Time: $prayerName" else "Waktu Solat $prayerName"
        val body = if (en) {
            "$prayerTime · $zoneName (JAKIM e-Solat)"
        } else {
            "Telah masuk waktu $prayerName ($prayerTime) · $zoneName"
        }

        val openIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("kalendar://prayer")).apply {
            setPackage(context.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            prayerKey.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(prayerKey.hashCode(), notification)
    }
}
