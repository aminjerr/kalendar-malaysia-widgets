package my.kalendarmalaysia.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.glance.appwidget.updateAll
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object WidgetRefreshManager {
    const val ACTION_MIDNIGHT_REFRESH = "my.kalendarmalaysia.app.ACTION_MIDNIGHT_WIDGET_REFRESH"
    private const val MIDNIGHT_REQ_CODE = 88421
    private val RECEIVER_CLASSES = listOf(
        DailyWidgetReceiver::class.java,
        PrayerWidgetReceiver::class.java,
        MonthWidgetReceiver::class.java,
        HolidayWidgetReceiver::class.java,
        PlannerWidgetReceiver::class.java
    )

    suspend fun updateAll(context: Context) {
        val appCtx = context.applicationContext
        PlannerWidget().updateAll(appCtx)
        DailyWidget().updateAll(appCtx)
        PrayerWidget().updateAll(appCtx)
        MonthWidget().updateAll(appCtx)
        HolidayWidget().updateAll(appCtx)
        broadcastAppWidgetUpdate(appCtx)
    }

    /** Explicitly notify every installed appWidgetId across all widget providers. */
    fun broadcastAppWidgetUpdate(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        RECEIVER_CLASSES.forEach { cls ->
            val cn = ComponentName(appCtx, cls)
            val ids = mgr.getAppWidgetIds(cn)
            if (ids.isNotEmpty()) {
                val intent = Intent(appCtx, cls).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                appCtx.sendBroadcast(intent)
            }
        }
    }

    /** Trigger a one-time JAKIM refresh right after zone change in APK settings. */
    fun triggerImmediateRefresh(context: Context) {
        val req = OneTimeWorkRequestBuilder<PrayerRefreshWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueue(req)
    }

    /** Battery-friendly: one periodic job, network required, 6-hourly.
        Prayer rollover between runs is computed from the 14-day snapshot,
        so no per-minute or per-second wakeups are needed. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<PrayerRefreshWorker>(
            6, TimeUnit.HOURS
        ).setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build()
        ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "kalendar_prayer_refresh",
            ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    /** Schedule next midnight MYT (00:00:05) alarm so Planner & calendar widgets roll over cleanly. */
    fun scheduleMidnightRefresh(context: Context) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val nextMidnight = LocalDate.now(MYT).plusDays(1).atTime(0, 0, 5).atZone(MYT)
        val triggerAtMillis = nextMidnight.toInstant().toEpochMilli()
        val intent = Intent(appCtx, BootReceiver::class.java).apply {
            action = ACTION_MIDNIGHT_REFRESH
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val pi = PendingIntent.getBroadcast(appCtx, MIDNIGHT_REQ_CODE, intent, piFlags)
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } catch (_: Exception) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } catch (_: Exception) {
            }
        }
    }
}

/** Refreshes prayerDays directly from official JAKIM e-Solat for the zone
    chosen in the APK WidgetSettingsActivity (falling back to snapshot zone).
    On any failure the last valid snapshot is kept and its updated-at stays visible. */
class PrayerRefreshWorker(
    context: Context, params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val raw = WidgetRepository.readRaw(applicationContext)
            ?: return Result.success() // app not opened yet; nothing to refresh
        val snapshot = parseSnapshot(raw) ?: return Result.success()
        val storedZone = WidgetLocationStore.readZone(applicationContext)
        val storedState = WidgetLocationStore.stateByCode(WidgetLocationStore.readState(applicationContext))
        val zone = if (Regex("^[A-Z]{3}\\d{2}$").matches(storedZone)) storedZone else snapshot.zoneCode
        if (!Regex("^[A-Z]{3}\\d{2}$").matches(zone)) return Result.success()

        val today = LocalDate.now(MYT)
        val end = today.plusDays(30) // ≥30-day offline prayer cache for azan & widgets
        val body = "datestart=$today&dateend=$end"
        val url = URL(
            "https://www.e-solat.gov.my/index.php?r=esolatApi/TakwimSolat" +
                "&period=duration&zone=$zone"
        )
        return try {
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000; readTimeout = 12_000
                doOutput = true
                setRequestProperty(
                    "Content-Type", "application/x-www-form-urlencoded")
            }
            OutputStreamWriter(conn.outputStream).use { it.write(body) }
            if (conn.responseCode !in 200..299) return Result.retry()
            val text = conn.inputStream.bufferedReader().readText()
            val json = JSONObject(text)
            if (json.optString("status") != "OK!") return Result.retry()
            if (!json.optString("zone").equals(zone, ignoreCase = true)) {
                return Result.retry() // never display another zone's times
            }
            val rows = json.optJSONArray("prayerTime") ?: return Result.retry()
            val days = JSONArray()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val iso = parseEsolatDate(row.optString("date")) ?: continue
                val day = JSONObject().put("date", iso)
                for (k in listOf("imsak","fajr","syuruk","dhuha",
                                 "dhuhr","asr","maghrib","isha")) {
                    val v = row.optString(k, "")
                    if (Regex("^([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?$")
                            .matches(v)) day.put(k, v.take(5))
                }
                if (listOf("fajr","dhuhr","asr","maghrib","isha")
                        .all { day.has(it) }) {
                    day.put("hijri", row.optString("hijri"))
                    days.put(day)
                }
            }
            if (days.length() == 0) return Result.retry()

            val merged = JSONObject(raw)
            val zoneInfo = WidgetLocationStore.zoneByCode(zone)
            val loc = merged.optJSONObject("location") ?: JSONObject().also { merged.put("location", it) }
            loc.put("stateCode", storedState.code)
            loc.put("stateName", storedState.nameMs)
            loc.put("zoneCode", zoneInfo.code)
            loc.put("zoneName", zoneInfo.name.split(",")[0].trim())
            loc.put("schoolGroup", storedState.schoolGroup)
            merged.put("prayerDays", days)
            merged.getJSONObject("status").apply {
                put("prayerUpdatedAt", Instant.now().toString())
                put("prayerSource", "live")
                put("prayerZone", zone)
            }
            WidgetRepository.write(applicationContext, merged.toString())
            AzanSettingsStore.setLastSyncError(applicationContext, null)
            WidgetRefreshManager.updateAll(applicationContext)
            PrayerNotificationScheduler.reschedule(applicationContext)
            Result.success()
        } catch (e: Exception) {
            AzanSettingsStore.setLastSyncError(
                applicationContext,
                "Gagal memuat turun jadual JAKIM terkini. Menggunakan cache sedia ada."
            )
            Result.retry()
        }
    }

    private fun parseEsolatDate(s: String): String? {
        val m = Regex("^(\\d{1,2})-([A-Za-z]+)-(\\d{4})$")
            .matchEntire(s.trim()) ?: return null
        val months = mapOf(
            "Jan" to 1, "Feb" to 2, "Mac" to 3, "Mar" to 3, "Apr" to 4,
            "Mei" to 5, "May" to 5, "Jun" to 6, "Jul" to 7, "Ogos" to 8,
            "Aug" to 8, "Sep" to 9, "Okt" to 10, "Oct" to 10,
            "Nov" to 11, "Dis" to 12, "Dec" to 12
        )
        val month = months[m.groupValues[2]] ?: return null
        return "%04d-%02d-%02d".format(
            m.groupValues[3].toInt(), month, m.groupValues[1].toInt())
    }
}
