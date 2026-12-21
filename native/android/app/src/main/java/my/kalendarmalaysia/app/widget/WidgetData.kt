package my.kalendarmalaysia.app.widget

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

val MYT: ZoneId = ZoneId.of("Asia/Kuala_Lumpur")

data class PrayerDay(
    val date: String, val imsak: String?, val fajr: String,
    val syuruk: String?, val dhuha: String?, val dhuhr: String,
    val asr: String, val maghrib: String, val isha: String
)

data class MonthDay(
    val date: String, val day: Int, val inMonth: Boolean,
    val isToday: Boolean, val markers: List<String>
)

data class HolidayItem(
    val title: String, val date: String, val end: String,
    val daysUntil: Int, val weekdayMs: String, val weekdayEn: String,
    val scope: String
)

data class SchoolItem(
    val title: String, val date: String, val end: String,
    val daysUntil: Int, val group: String
)

data class Snapshot(
    val raw: JSONObject,
    val language: String,
    val theme: String,
    val stateName: String, val zoneCode: String, val zoneName: String,
    val schoolGroup: String,
    val todayDate: String, val weekdayMs: String, val weekdayEn: String,
    val hijriLabelMs: String, val hijriLabelEn: String,
    val isPublicHoliday: Boolean, val isStateHoliday: Boolean,
    val isSchoolBreak: Boolean,
    val todayEvents: List<Pair<String, String>>, // title to category
    val prayerDays: List<PrayerDay>,
    val monthNameMs: String, val monthNameEn: String, val monthYear: Int,
    val monthDays: List<MonthDay>,
    val holidays: List<HolidayItem>,
    val schoolBreaks: List<SchoolItem>,
    val prayerUpdatedAt: String?, val prayerSource: String,
    val lastUpdatedAt: String?
) {
    val en get() = language == "en"
    fun weekday() = if (en) weekdayEn else weekdayMs
    fun hijriLabel() = if (en) hijriLabelEn else hijriLabelMs
    fun monthName() = if (en) monthNameEn else monthNameMs
    fun formatSyncTime(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return try {
            val zdt = java.time.Instant.parse(iso).atZone(MYT)
            "%04d-%02d-%02d %02d:%02d".format(
                zdt.year, zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute
            )
        } catch (_: Exception) {
            iso.take(16).replace('T', ' ')
        }
    }
}

private fun JSONObject.str(k: String): String = optString(k, "")
private fun JSONObject.strOrNull(k: String): String? =
    optString(k, "").ifBlank { null }
private fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).map { getJSONObject(it) }

fun parseSnapshot(json: String): Snapshot? = try {
    val o = JSONObject(json)
    if (o.optInt("schemaVersion") != 1) null else {
        val loc = o.getJSONObject("location")
        val today = o.getJSONObject("today")
        val hijri = today.getJSONObject("hijri")
        val month = o.getJSONObject("month")
        val status = o.getJSONObject("status")
        Snapshot(
            raw = o,
            language = o.str("language").ifBlank { "ms" },
            theme = o.str("theme").ifBlank { "system" },
            stateName = loc.str("stateName"), zoneCode = loc.str("zoneCode"),
            zoneName = loc.str("zoneName"), schoolGroup = loc.str("schoolGroup"),
            todayDate = today.str("date"),
            weekdayMs = today.str("weekdayMs"), weekdayEn = today.str("weekdayEn"),
            hijriLabelMs = hijri.str("labelMs"), hijriLabelEn = hijri.str("labelEn"),
            isPublicHoliday = today.optBoolean("isPublicHoliday"),
            isStateHoliday = today.optBoolean("isStateHoliday"),
            isSchoolBreak = today.optBoolean("isSchoolBreak"),
            todayEvents = today.optJSONArray("events")?.objects()
                ?.map { it.str("title") to it.str("category") } ?: emptyList(),
            prayerDays = o.optJSONArray("prayerDays")?.objects()?.map {
                PrayerDay(it.str("date"), it.strOrNull("imsak"), it.str("fajr"),
                    it.strOrNull("syuruk"), it.strOrNull("dhuha"), it.str("dhuhr"),
                    it.str("asr"), it.str("maghrib"), it.str("isha"))
            } ?: emptyList(),
            monthNameMs = month.str("nameMs"), monthNameEn = month.str("nameEn"),
            monthYear = month.optInt("year"),
            monthDays = month.optJSONArray("days")?.objects()?.map { d ->
                MonthDay(d.str("date"), d.optInt("day"), d.optBoolean("inMonth"),
                    d.optBoolean("isToday"),
                    d.optJSONArray("markers")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                    } ?: emptyList())
            } ?: emptyList(),
            holidays = o.optJSONArray("upcomingHolidays")?.objects()?.map {
                HolidayItem(it.str("title"), it.str("date"), it.str("end"),
                    it.optInt("daysUntil"), it.str("weekdayMs"),
                    it.str("weekdayEn"), it.str("scope"))
            } ?: emptyList(),
            schoolBreaks = o.optJSONArray("upcomingSchoolBreaks")?.objects()?.map {
                SchoolItem(it.str("title"), it.str("date"), it.str("end"),
                    it.optInt("daysUntil"), it.str("group"))
            } ?: emptyList(),
            prayerUpdatedAt = status.strOrNull("prayerUpdatedAt"),
            prayerSource = status.str("prayerSource").ifBlank { "none" },
            lastUpdatedAt = status.strOrNull("lastUpdatedAt")
        )
    }
} catch (e: Exception) { null }

private val Context.dataStore by preferencesDataStore(name = "kalendar_widget")

/** Shared widget storage. The web localStorage is never read by widgets. */
object WidgetRepository {
    private val KEY = stringPreferencesKey("widget_json")

    suspend fun write(context: Context, json: String) {
        context.dataStore.edit { it[KEY] = json }
    }

    suspend fun readRaw(context: Context): String? =
        context.dataStore.data.first()[KEY]

    suspend fun read(context: Context): Snapshot? =
        readRaw(context)?.let { parseSnapshot(it) }
}

data class PrayerPoint(
    val key: String, val nameMs: String, val nameEn: String,
    val date: String, val time: String, val at: ZonedDateTime
)

object PrayerCalc {
    private val FIELDS = listOf(
        Triple("fajr", "Subuh", "Subuh (Fajr)"),
        Triple("dhuhr", "Zohor", "Zohor (Dhuhr)"),
        Triple("asr", "Asar", "Asar (Asr)"),
        Triple("maghrib", "Maghrib", "Maghrib"),
        Triple("isha", "Isyak", "Isyak (Isha)")
    )

    private fun timeOf(day: PrayerDay, key: String): String = when (key) {
        "fajr" -> day.fajr; "dhuhr" -> day.dhuhr; "asr" -> day.asr
        "maghrib" -> day.maghrib; else -> day.isha
    }

    /** Next/current obligatory prayer in Malaysia time. Never negative:
        rolls to tomorrow's Subuh, then to later snapshot days. */
    fun nextPrayer(
        days: List<PrayerDay>,
        now: ZonedDateTime = ZonedDateTime.now(MYT)
    ): Pair<PrayerPoint?, PrayerPoint?> {
        var current: PrayerPoint? = null
        for (day in days.sortedBy { it.date }) {
            val date = try { LocalDate.parse(day.date) } catch (e: Exception) { continue }
            for ((key, ms, en) in FIELDS) {
                val t = timeOf(day, key)
                val at = try {
                    ZonedDateTime.of(date, LocalTime.parse(t), MYT)
                } catch (e: Exception) { continue }
                val point = PrayerPoint(key, ms, en, day.date, t, at)
                if (at.isAfter(now)) return current to point
                current = point
            }
        }
        return current to null
    }

    fun countdownText(next: PrayerPoint, en: Boolean,
                      now: ZonedDateTime = ZonedDateTime.now(MYT)): String {
        val mins = Duration.between(now, next.at).toMinutes().coerceAtLeast(0)
        val h = mins / 60; val m = mins % 60
        return when {
            mins < 1 -> if (en) "in under a minute" else "kurang 1 minit lagi"
            h > 0 -> if (en) "in ${h}h ${m}m" else "lagi ${h}j ${m}m"
            else -> if (en) "in ${m}m" else "lagi ${m} minit"
        }
    }
}
