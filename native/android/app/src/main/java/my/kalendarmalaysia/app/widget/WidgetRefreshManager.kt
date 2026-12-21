package my.kalendarmalaysia.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object WidgetRefreshManager {
    suspend fun updateAll(context: Context) {
        DailyWidget().updateAll(context)
        PrayerWidget().updateAll(context)
        MonthWidget().updateAll(context)
        HolidayWidget().updateAll(context)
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
}

/** Refreshes prayerDays directly from official JAKIM e-Solat for the zone
    chosen in the app. On any failure the last valid snapshot is kept and
    its original updated-at time stays visible in the widget. */
class PrayerRefreshWorker(
    context: Context, params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val raw = WidgetRepository.readRaw(applicationContext)
            ?: return Result.success() // app not opened yet; nothing to refresh
        val snapshot = parseSnapshot(raw) ?: return Result.success()
        val zone = snapshot.zoneCode
        if (!Regex("^[A-Z]{3}\\d{2}$").matches(zone)) return Result.success()

        val today = LocalDate.now(MYT)
        val end = today.plusDays(13)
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
            merged.put("prayerDays", days)
            merged.getJSONObject("status").apply {
                put("prayerUpdatedAt", Instant.now().toString())
                put("prayerSource", "live")
                put("prayerZone", zone)
            }
            WidgetRepository.write(applicationContext, merged.toString())
            WidgetRefreshManager.updateAll(applicationContext)
            PrayerNotificationScheduler.reschedule(applicationContext)
            Result.success()
        } catch (e: Exception) {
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
