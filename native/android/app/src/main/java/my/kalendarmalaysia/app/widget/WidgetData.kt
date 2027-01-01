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

data class PlannerTask(
    val id: String, val title: String,
    val category: String, val priority: String,
    val done: Boolean
)

data class PlannerSnapshot(
    val date: String, val total: Int, val completed: Int,
    val tasks: List<PlannerTask>, val notePreview: String?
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
    val lastUpdatedAt: String?,
    val planner: PlannerSnapshot? = null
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
            lastUpdatedAt = status.strOrNull("lastUpdatedAt"),
            planner = o.optJSONObject("planner")?.let { p ->
                PlannerSnapshot(
                    date = p.str("date"),
                    total = p.optInt("total", 0),
                    completed = p.optInt("completed", 0),
                    tasks = p.optJSONArray("tasks")?.objects()?.map { tk ->
                        PlannerTask(
                            id = tk.str("id"),
                            title = tk.str("title"),
                            category = tk.str("category").ifBlank { "personal" },
                            priority = tk.str("priority").ifBlank { "medium" },
                            done = tk.optBoolean("done", false)
                        )
                    } ?: emptyList(),
                    notePreview = p.strOrNull("notePreview")
                )
            }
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

/**
 * Single source of truth for Android widget glass mode.
 * Stored in SharedPreferences under key "glass_mode" with values:
 * "auto" (default), "cerah", or "gelap".
 * Survives app close, device reboot, and APK updates.
 */
object GlassModeStore {
    const val PREFS_NAME = "kalendar_widget_prefs"
    const val KEY_GLASS_MODE = "glass_mode"
    const val MODE_AUTO = "auto"
    const val MODE_LIGHT = "cerah"
    const val MODE_DARK = "gelap"

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "cerah", "light" -> MODE_LIGHT
        "gelap", "dark" -> MODE_DARK
        else -> MODE_AUTO
    }

    fun read(context: Context): String {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return normalize(prefs.getString(KEY_GLASS_MODE, MODE_AUTO))
    }

    fun write(context: Context, rawMode: String?): String {
        val mode = normalize(rawMode)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLASS_MODE, mode)
            .commit()
        return mode
    }

    fun resolveIsDark(context: Context): Boolean = when (read(context)) {
        MODE_DARK -> true
        MODE_LIGHT -> false
        else -> {
            val night = context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            night == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }
}

/**
 * Standalone location & JAKIM zone preferences stored in SharedPreferences
 * so the companion widget APK does not depend on PWA localStorage.
 */
object WidgetLocationStore {
    const val KEY_STATE_CODE = "widget_state_code"
    const val KEY_ZONE_CODE = "widget_zone_code"
    const val DEFAULT_STATE = "KUL"
    const val DEFAULT_ZONE = "WLY01"

    data class StateInfo(val code: String, val nameMs: String, val nameEn: String, val schoolGroup: String)
    data class ZoneInfo(val code: String, val stateCode: String, val name: String)

    val STATES: List<StateInfo> = listOf(
        StateInfo("JHR", "Johor", "Johor", "B"),
        StateInfo("KDH", "Kedah", "Kedah", "A"),
        StateInfo("KTN", "Kelantan", "Kelantan", "A"),
        StateInfo("MLK", "Melaka", "Malacca", "B"),
        StateInfo("NSN", "Negeri Sembilan", "Negeri Sembilan", "B"),
        StateInfo("PHG", "Pahang", "Pahang", "B"),
        StateInfo("PRK", "Perak", "Perak", "B"),
        StateInfo("PLS", "Perlis", "Perlis", "B"),
        StateInfo("PNG", "Pulau Pinang", "Penang", "B"),
        StateInfo("SBH", "Sabah", "Sabah", "B"),
        StateInfo("SWK", "Sarawak", "Sarawak", "B"),
        StateInfo("SGR", "Selangor", "Selangor", "B"),
        StateInfo("TRG", "Terengganu", "Terengganu", "A"),
        StateInfo("KUL", "W.P. Kuala Lumpur", "Kuala Lumpur", "B"),
        StateInfo("PJY", "W.P. Putrajaya", "Putrajaya", "B"),
        StateInfo("LBN", "W.P. Labuan", "Labuan", "B")
    )

    val ZONES: List<ZoneInfo> = listOf(
        ZoneInfo("JHR01", "JHR", "Pulau Aur dan Pulau Pemanggil"),
        ZoneInfo("JHR02", "JHR", "Johor Bahru, Kota Tinggi, Mersing, Kulai"),
        ZoneInfo("JHR03", "JHR", "Kluang dan Pontian"),
        ZoneInfo("JHR04", "JHR", "Batu Pahat, Muar, Segamat, Gemas Johor"),
        ZoneInfo("KDH01", "KDH", "Kota Setar, Pokok Sena, Kubang Pasu"),
        ZoneInfo("KDH02", "KDH", "Kuala Muda, Pendang, Yan"),
        ZoneInfo("KDH03", "KDH", "Padang Terap dan Sik"),
        ZoneInfo("KDH04", "KDH", "Baling"),
        ZoneInfo("KDH05", "KDH", "Kulim dan Bandar Baharu"),
        ZoneInfo("KDH06", "KDH", "Langkawi"),
        ZoneInfo("KDH07", "KDH", "Gunung Jerai"),
        ZoneInfo("KTN01", "KTN", "Kota Bharu, Bachok, Pasir Puteh, Tumpat, Pasir Mas, Tanah Merah, Machang, Kuala Krai"),
        ZoneInfo("KTN02", "KTN", "Jeli, Gua Musang, Lojing"),
        ZoneInfo("MLK01", "MLK", "Seluruh Negeri Melaka"),
        ZoneInfo("NGS01", "NSN", "Jempol dan Tampin"),
        ZoneInfo("NGS02", "NSN", "Kuala Pilah, Jelebu, Rembau"),
        ZoneInfo("NGS03", "NSN", "Port Dickson dan Seremban"),
        ZoneInfo("PHG01", "PHG", "Pulau Tioman"),
        ZoneInfo("PHG02", "PHG", "Kuantan, Pekan, Muadzam Shah"),
        ZoneInfo("PHG03", "PHG", "Maran, Chenor, Temerloh, Bera, Jengka, Jerantut"),
        ZoneInfo("PHG04", "PHG", "Bentong, Raub, Lipis"),
        ZoneInfo("PHG05", "PHG", "Bukit Tinggi, Genting Sempah, Janda Baik"),
        ZoneInfo("PHG06", "PHG", "Cameron Highlands, Bukit Fraser, Genting Highlands"),
        ZoneInfo("PHG07", "PHG", "Daerah Rompin"),
        ZoneInfo("PRK01", "PRK", "Tapah, Slim River, Tanjung Malim"),
        ZoneInfo("PRK02", "PRK", "Ipoh, Batu Gajah, Kampar, Sungai Siput, Kuala Kangsar"),
        ZoneInfo("PRK03", "PRK", "Pengkalan Hulu, Gerik, Lenggong"),
        ZoneInfo("PRK04", "PRK", "Temengor dan Belum"),
        ZoneInfo("PRK05", "PRK", "Teluk Intan, Bagan Datuk, Lumut, Sitiawan, Pangkor"),
        ZoneInfo("PRK06", "PRK", "Selama, Taiping, Bagan Serai, Parit Buntar"),
        ZoneInfo("PRK07", "PRK", "Bukit Larut"),
        ZoneInfo("PLS01", "PLS", "Seluruh Negeri Perlis"),
        ZoneInfo("PNG01", "PNG", "Seluruh Negeri Pulau Pinang"),
        ZoneInfo("SBH01", "SBH", "Sandakan (Timur)"),
        ZoneInfo("SBH02", "SBH", "Sandakan (Barat)"),
        ZoneInfo("SBH03", "SBH", "Tawau (Timur)"),
        ZoneInfo("SBH04", "SBH", "Tawau (Barat)"),
        ZoneInfo("SBH05", "SBH", "Kudat, Kota Marudu, Pitas, Pulau Banggi"),
        ZoneInfo("SBH06", "SBH", "Gunung Kinabalu"),
        ZoneInfo("SBH07", "SBH", "Pantai Barat: Kota Kinabalu, Penampang, Tuaran, Papar, Ranau"),
        ZoneInfo("SBH08", "SBH", "Pedalaman (Atas): Keningau, Tambunan, Nabawan"),
        ZoneInfo("SBH09", "SBH", "Pedalaman (Bawah): Beaufort, Sipitang, Tenom"),
        ZoneInfo("SWK01", "SWK", "Limbang, Sundar, Trusan, Lawas"),
        ZoneInfo("SWK02", "SWK", "Miri, Niah, Sibuti, Bekenu, Marudi"),
        ZoneInfo("SWK03", "SWK", "Bintulu, Tatau, Suai, Belaga"),
        ZoneInfo("SWK04", "SWK", "Sibu, Mukah, Kapit, Song"),
        ZoneInfo("SWK05", "SWK", "Sarikei, Belawai, Bintangor, Julau"),
        ZoneInfo("SWK06", "SWK", "Sri Aman, Betong, Lubok Antu"),
        ZoneInfo("SWK07", "SWK", "Samarahan, Simunjan, Serian"),
        ZoneInfo("SWK08", "SWK", "Kuching, Bau, Lundu, Sematan"),
        ZoneInfo("SWK09", "SWK", "Kampung Patarikan"),
        ZoneInfo("SGR01", "SGR", "Hulu Selangor, Gombak, Petaling/Shah Alam, Hulu Langat, Sepang"),
        ZoneInfo("SGR02", "SGR", "Sabak Bernam dan Kuala Selangor"),
        ZoneInfo("SGR03", "SGR", "Klang dan Kuala Langat"),
        ZoneInfo("TRG01", "TRG", "Kuala Terengganu, Marang, Kuala Nerus"),
        ZoneInfo("TRG02", "TRG", "Besut dan Setiu"),
        ZoneInfo("TRG03", "TRG", "Hulu Terengganu"),
        ZoneInfo("TRG04", "TRG", "Dungun dan Kemaman"),
        ZoneInfo("WLY01", "KUL", "Kuala Lumpur dan Putrajaya"),
        ZoneInfo("WLY02", "LBN", "Labuan")
    )

    fun stateByCode(code: String?): StateInfo =
        STATES.firstOrNull { it.code == code } ?: STATES.first { it.code == DEFAULT_STATE }

    fun zoneByCode(code: String?): ZoneInfo =
        ZONES.firstOrNull { it.code == code } ?: ZONES.first { it.code == DEFAULT_ZONE }

    fun zonesForState(stateCode: String): List<ZoneInfo> {
        val targetState = if (stateCode == "PJY") "KUL" else stateCode
        return ZONES.filter { it.stateCode == targetState }.ifEmpty { ZONES }
    }

    fun readState(context: Context): String {
        val prefs = context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
        return stateByCode(prefs.getString(KEY_STATE_CODE, DEFAULT_STATE)).code
    }

    fun readZone(context: Context): String {
        val prefs = context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
        return zoneByCode(prefs.getString(KEY_ZONE_CODE, DEFAULT_ZONE)).code
    }

    fun write(context: Context, stateCode: String, zoneCode: String) {
        val st = stateByCode(stateCode)
        val zn = zoneByCode(zoneCode)
        context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STATE_CODE, st.code)
            .putString(KEY_ZONE_CODE, zn.code)
            .commit()
    }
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
