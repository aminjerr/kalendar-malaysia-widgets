package my.kalendarmalaysia.app.widget

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.min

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
    val done: Boolean,
    val time: String = "",
    val createdAt: Long = 0L,
    val originIso: String = "",
    val isRepeatInstance: Boolean = false,
    val repeat: String = "none"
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
    val planner: PlannerSnapshot? = null,
    val snapshotVersion: Long = 0L,
    val updatedAtMs: Long = 0L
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

    /**
     * Single source of truth for today's Planner widget data.
     * Count and list always come from the exact same task list.
     * When snapshot date != today (midnight rollover), recomputes today's tasks & recurring
     * items from plannerRaw so stale yesterday data is never displayed.
     */
    fun resolveTodayPlanner(todayIso: String = LocalDate.now(MYT).toString()): PlannerSnapshot {
        if (planner != null && planner.date == todayIso) {
            val sorted = PlannerEngine.sortTasks(planner.tasks)
            return PlannerSnapshot(
                date = todayIso,
                total = sorted.size,
                completed = sorted.count { it.done },
                tasks = sorted,
                notePreview = planner.notePreview
            )
        }
        val plannerRaw = raw.optJSONObject("plannerRaw")
        if (plannerRaw != null) {
            return PlannerEngine.resolveForDate(plannerRaw, todayIso)
        }
        return PlannerSnapshot(
            date = todayIso,
            total = 0,
            completed = 0,
            tasks = emptyList(),
            notePreview = null
        )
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
                val pDate = p.str("date")
                val parsedTasks = p.optJSONArray("tasks")?.objects()?.map { tk ->
                    PlannerTask(
                        id = tk.str("id"),
                        title = tk.str("title"),
                        category = tk.str("category").ifBlank { "personal" },
                        priority = tk.str("priority").ifBlank { "medium" },
                        done = tk.optBoolean("done", false),
                        time = tk.str("time"),
                        createdAt = tk.optLong("createdAt", 0L),
                        originIso = tk.str("originIso").ifBlank { pDate },
                        isRepeatInstance = tk.optBoolean("isRepeatInstance", false),
                        repeat = tk.str("repeat").ifBlank { "none" }
                    )
                } ?: emptyList()
                val sorted = PlannerEngine.sortTasks(parsedTasks)
                PlannerSnapshot(
                    date = pDate,
                    total = sorted.size,
                    completed = sorted.count { it.done },
                    tasks = sorted,
                    notePreview = p.strOrNull("notePreview")
                )
            },
            snapshotVersion = o.optLong("snapshotVersion", 0L),
            updatedAtMs = o.optLong("updatedAt", 0L)
        )
    }
} catch (e: Exception) { null }

object PlannerEngine {
    private val TIME_RE = Regex("^(\\d{2}:\\d{2})")
    private val ISO_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun normalizeTime(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return TIME_RE.find(raw.trim())?.groupValues?.get(1) ?: ""
    }

    private fun priorityRank(pri: String): Int = when (pri) {
        "high" -> 0
        "low" -> 2
        else -> 1
    }

    fun sortTasks(list: List<PlannerTask>): List<PlannerTask> = list.sortedWith { a, b ->
        if (a.done != b.done) return@sortedWith if (a.done) 1 else -1
        val ta = a.time
        val tb = b.time
        if (ta.isNotEmpty() && tb.isNotEmpty() && ta != tb) return@sortedWith ta.compareTo(tb)
        if (ta.isNotEmpty() && tb.isEmpty()) return@sortedWith -1
        if (ta.isEmpty() && tb.isNotEmpty()) return@sortedWith 1
        val pa = priorityRank(a.priority)
        val pb = priorityRank(b.priority)
        if (pa != pb) return@sortedWith pa - pb
        a.createdAt.compareTo(b.createdAt)
    }

    private fun isRepeating(repeat: String): Boolean =
        repeat == "daily" || repeat == "weekly" || repeat == "monthly" || repeat == "yearly"

    private fun matchesMonthly(origDate: LocalDate, targetDate: LocalDate): Boolean =
        targetDate.dayOfMonth == min(origDate.dayOfMonth, targetDate.lengthOfMonth())

    fun resolveForDate(plannerRaw: JSONObject?, iso: String): PlannerSnapshot {
        if (plannerRaw == null) {
            return PlannerSnapshot(date = iso, total = 0, completed = 0, tasks = emptyList(), notePreview = null)
        }
        val targetDate = try { LocalDate.parse(iso) } catch (_: Exception) {
            return PlannerSnapshot(date = iso, total = 0, completed = 0, tasks = emptyList(), notePreview = null)
        }
        val dayObj = plannerRaw.optJSONObject(iso)
        val repDone = dayObj?.optJSONObject("repeatDone")
        val repSkip = dayObj?.optJSONObject("repeatSkip")
        val repOv = dayObj?.optJSONObject("repeatOverrides")

        val directIds = HashSet<String>()
        val items = ArrayList<PlannerTask>()

        val directArr = dayObj?.optJSONArray("tasks")
        if (directArr != null) {
            for (i in 0 until directArr.length()) {
                val raw = directArr.optJSONObject(i) ?: continue
                val id = raw.optString("id", "")
                if (id.isNotEmpty()) directIds.add(id)
                if (id.isNotEmpty() && repSkip?.optBoolean(id, false) == true) continue
                val ov = if (id.isNotEmpty()) repOv?.optJSONObject(id) else null
                val kind = (ov?.optString("kind", "")?.ifBlank { null }
                    ?: raw.optString("kind", "task").ifBlank { "task" })
                if (kind != "task") continue

                val repeat = raw.optString("repeat", "none").ifBlank { "none" }
                val rawTime = ov?.optString("time", "")?.ifBlank { null }
                    ?: ov?.optString("startHour", "")?.ifBlank { null }
                    ?: raw.optString("time", "").ifBlank { null }
                    ?: raw.optString("startHour", "")
                val title = (ov?.optString("title", "")?.ifBlank { null }
                    ?: raw.optString("title", "")).trim().ifBlank { "Tugasan" }
                val cat = (ov?.optString("category", "")?.ifBlank { null }
                    ?: raw.optString("category", "personal")).let {
                    if (it in setOf("work", "personal", "ibadah")) it else "personal"
                }
                val pri = (ov?.optString("priority", "")?.ifBlank { null }
                    ?: raw.optString("priority", "medium")).let {
                    if (it in setOf("high", "medium", "low")) it else "medium"
                }
                val done = if (isRepeating(repeat)) {
                    repDone?.optBoolean(id, false) == true
                } else {
                    raw.optBoolean("done", false)
                }
                items.add(
                    PlannerTask(
                        id = id,
                        title = title,
                        category = cat,
                        priority = pri,
                        done = done,
                        time = normalizeTime(rawTime),
                        createdAt = raw.optLong("createdAt", 0L),
                        originIso = iso,
                        isRepeatInstance = false,
                        repeat = repeat
                    )
                )
            }
        }

        val keys = plannerRaw.keys()
        while (keys.hasNext()) {
            val origIso = keys.next()
            if (origIso >= iso || !ISO_RE.matches(origIso)) continue
            val origDate = try { LocalDate.parse(origIso) } catch (_: Exception) { continue }
            val origDay = plannerRaw.optJSONObject(origIso) ?: continue
            val origArr = origDay.optJSONArray("tasks") ?: continue
            for (i in 0 until origArr.length()) {
                val raw = origArr.optJSONObject(i) ?: continue
                val id = raw.optString("id", "")
                if (id.isNotEmpty() && (directIds.contains(id) || repSkip?.optBoolean(id, false) == true)) continue
                val repeat = raw.optString("repeat", "none").ifBlank { "none" }
                val hit = when (repeat) {
                    "daily" -> true
                    "weekly" -> origDate.dayOfWeek == targetDate.dayOfWeek
                    "monthly" -> matchesMonthly(origDate, targetDate)
                    "yearly" -> origDate.monthValue == targetDate.monthValue && origDate.dayOfMonth == targetDate.dayOfMonth
                    else -> false
                }
                if (!hit) continue

                val ov = if (id.isNotEmpty()) repOv?.optJSONObject(id) else null
                val kind = (ov?.optString("kind", "")?.ifBlank { null }
                    ?: raw.optString("kind", "task").ifBlank { "task" })
                if (kind != "task") continue

                val rawTime = ov?.optString("time", "")?.ifBlank { null }
                    ?: ov?.optString("startHour", "")?.ifBlank { null }
                    ?: raw.optString("time", "").ifBlank { null }
                    ?: raw.optString("startHour", "")
                val title = (ov?.optString("title", "")?.ifBlank { null }
                    ?: raw.optString("title", "")).trim().ifBlank { "Tugasan" }
                val cat = (ov?.optString("category", "")?.ifBlank { null }
                    ?: raw.optString("category", "personal")).let {
                    if (it in setOf("work", "personal", "ibadah")) it else "personal"
                }
                val pri = (ov?.optString("priority", "")?.ifBlank { null }
                    ?: raw.optString("priority", "medium")).let {
                    if (it in setOf("high", "medium", "low")) it else "medium"
                }
                val done = repDone?.optBoolean(id, false) == true
                items.add(
                    PlannerTask(
                        id = id,
                        title = title,
                        category = cat,
                        priority = pri,
                        done = done,
                        time = normalizeTime(rawTime),
                        createdAt = raw.optLong("createdAt", 0L),
                        originIso = origIso,
                        isRepeatInstance = true,
                        repeat = repeat
                    )
                )
            }
        }

        val sorted = sortTasks(items)
        val note = dayObj?.optString("note", "")?.trim()?.take(120)?.ifBlank { null }
        return PlannerSnapshot(
            date = iso,
            total = sorted.size,
            completed = sorted.count { it.done },
            tasks = sorted,
            notePreview = note
        )
    }

    fun toJson(snap: PlannerSnapshot): JSONObject {
        val arr = JSONArray()
        snap.tasks.forEach { tk ->
            arr.put(
                JSONObject()
                    .put("id", tk.id)
                    .put("title", tk.title)
                    .put("time", tk.time)
                    .put("category", tk.category)
                    .put("priority", tk.priority)
                    .put("done", tk.done)
                    .put("originIso", tk.originIso)
                    .put("isRepeatInstance", tk.isRepeatInstance)
                    .put("repeat", tk.repeat)
                    .put("createdAt", tk.createdAt)
            )
        }
        return JSONObject()
            .put("date", snap.date)
            .put("total", snap.total)
            .put("completed", snap.completed)
            .put("tasks", arr)
            .apply {
                if (!snap.notePreview.isNullOrBlank()) put("notePreview", snap.notePreview)
            }
    }
}

object PendingPlannerToggleStore {
    private const val KEY_PENDING_TOGGLES = "pending_planner_toggles"

    @Synchronized
    fun enqueue(
        context: Context,
        iso: String,
        taskId: String,
        originIso: String,
        isRepeatInstance: Boolean,
        nextDone: Boolean
    ) {
        val prefs = context.applicationContext
            .getSharedPreferences(WidgetAppearanceStore.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PENDING_TOGGLES, null)
        val arr = try { if (raw.isNullOrBlank()) JSONArray() else JSONArray(raw) } catch (_: Exception) { JSONArray() }
        arr.put(
            JSONObject()
                .put("iso", iso)
                .put("id", taskId)
                .put("originIso", originIso)
                .put("isRepeatInstance", isRepeatInstance)
                .put("nextDone", nextDone)
                .put("ts", System.currentTimeMillis())
        )
        prefs.edit().putString(KEY_PENDING_TOGGLES, arr.toString()).commit()
    }

    @Synchronized
    fun consumeAll(context: Context): JSONArray {
        val prefs = context.applicationContext
            .getSharedPreferences(WidgetAppearanceStore.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PENDING_TOGGLES, null)
        prefs.edit().remove(KEY_PENDING_TOGGLES).commit()
        return try { if (raw.isNullOrBlank()) JSONArray() else JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }
}

data class PlannerWidgetState(
    val language: String,
    val planner: PlannerSnapshot,
    val snapshotVersion: Long,
    val updatedAtMs: Long
)

/**
 * Fast, synchronous, process-safe storage for the compact Planner widget snapshot.
 * Uses SharedPreferences.commit() so the latest snapshot is guaranteed persisted
 * before AppWidgetManager.updateAppWidget() runs. Never keeps a static/singleton
 * snapshot cache in memory; every read fetches fresh state.
 * Monotonic snapshotVersion + updatedAtMs guard prevents older snapshots from
 * overwriting newer ones during races.
 */
object PlannerSnapshotStore {
    const val PREFS_NAME = "kalendar_planner_snapshot_prefs"
    private const val KEY_JSON = "planner_snapshot_json"
    private const val KEY_VERSION = "planner_snapshot_version"
    private const val KEY_UPDATED_AT = "planner_snapshot_updated_at"
    private const val KEY_LANG = "planner_language"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    internal fun parseVersion(o: JSONObject): Long {
        val v = o.optLong("snapshotVersion", 0L)
        if (v > 0L) return v
        return parseUpdatedAtMs(o)
    }

    internal fun parseUpdatedAtMs(o: JSONObject): Long {
        val rawNum = o.opt("updatedAt")
        if (rawNum is Number) {
            val l = rawNum.toLong()
            if (l > 0L) return l
        }
        val rawStr = (rawNum as? String)?.ifBlank { null }
            ?: o.optString("generatedAt", "").ifBlank { null }
            ?: o.optJSONObject("status")?.optString("lastUpdatedAt", "")?.ifBlank { null }
        if (!rawStr.isNullOrBlank()) {
            try {
                return java.time.Instant.parse(rawStr).toEpochMilli()
            } catch (_: Exception) {
                rawStr.toLongOrNull()?.let { if (it > 0L) return it }
            }
        }
        return 0L
    }

    private fun extractCompactPlannerJson(root: JSONObject, version: Long, updatedAtMs: Long): String {
        val compact = JSONObject()
        compact.put("schemaVersion", 1)
        compact.put("snapshotVersion", version)
        compact.put("updatedAt", updatedAtMs)
        compact.put("timezone", "Asia/Kuala_Lumpur")
        compact.put("language", root.optString("language", "ms").ifBlank { "ms" })
        val gen = root.optString("generatedAt", "").ifBlank {
            java.time.Instant.ofEpochMilli(updatedAtMs.coerceAtLeast(System.currentTimeMillis())).toString()
        }
        compact.put("generatedAt", gen)
        root.optJSONObject("planner")?.let { compact.put("planner", it) }
        root.optJSONObject("plannerRaw")?.let { compact.put("plannerRaw", it) }
        return compact.toString()
    }

    @Synchronized
    fun readVersion(context: Context): Long =
        prefs(context).getLong(KEY_VERSION, 0L)

    @Synchronized
    fun readUpdatedAtMs(context: Context): Long =
        prefs(context).getLong(KEY_UPDATED_AT, 0L)

    @Synchronized
    fun readRaw(context: Context): String? =
        prefs(context).getString(KEY_JSON, null)

    /**
     * Atomically commits the compact Planner snapshot if and only if it is not older
     * than the currently stored snapshot. Returns true when written, false if ignored as stale.
     */
    @Synchronized
    fun writeIfNewer(context: Context, json: String): Boolean {
        val root = try { JSONObject(json) } catch (_: Exception) { return false }
        if (root.optInt("schemaVersion", 1) != 1) return false
        val p = prefs(context)
        val curVersion = p.getLong(KEY_VERSION, 0L)
        val curUpdatedAt = p.getLong(KEY_UPDATED_AT, 0L)

        var incomingVersion = parseVersion(root)
        var incomingUpdatedAt = parseUpdatedAtMs(root)
        if (incomingUpdatedAt <= 0L) incomingUpdatedAt = System.currentTimeMillis()
        if (incomingVersion <= 0L) incomingVersion = maxOf(incomingUpdatedAt, curVersion + 1L)

        // Strict race protection: stale snapshot must NEVER overwrite a newer snapshot.
        if (curVersion > 0L && incomingVersion < curVersion) {
            return false
        }
        if (curVersion > 0L && incomingVersion == curVersion && incomingUpdatedAt < curUpdatedAt) {
            return false
        }

        val lang = root.optString("language", "ms").ifBlank { "ms" }
        val compact = extractCompactPlannerJson(root, incomingVersion, incomingUpdatedAt)
        return p.edit()
            .putString(KEY_JSON, compact)
            .putLong(KEY_VERSION, incomingVersion)
            .putLong(KEY_UPDATED_AT, incomingUpdatedAt)
            .putString(KEY_LANG, lang)
            .commit()
    }

    /**
     * Always reads the latest committed Planner state fresh from SharedPreferences.
     * Recomputes today's tasks and recurring items for [todayIso] from plannerRaw when
     * the date rolls over at midnight.
     */
    @Synchronized
    fun readFresh(context: Context, todayIso: String = LocalDate.now(MYT).toString()): PlannerWidgetState? {
        val p = prefs(context)
        val raw = p.getString(KEY_JSON, null) ?: return null
        val root = try { JSONObject(raw) } catch (_: Exception) { return null }
        val lang = root.optString("language", p.getString(KEY_LANG, "ms") ?: "ms").ifBlank { "ms" }
        val version = p.getLong(KEY_VERSION, parseVersion(root))
        val updatedAtMs = p.getLong(KEY_UPDATED_AT, parseUpdatedAtMs(root))
        val plannerObj = root.optJSONObject("planner")
        val plannerDate = plannerObj?.optString("date", "").orEmpty()

        val resolved = if (plannerObj != null && plannerDate == todayIso) {
            val parsedTasks = plannerObj.optJSONArray("tasks")?.objects()?.map { tk ->
                PlannerTask(
                    id = tk.str("id"),
                    title = tk.str("title"),
                    category = tk.str("category").ifBlank { "personal" },
                    priority = tk.str("priority").ifBlank { "medium" },
                    done = tk.optBoolean("done", false),
                    time = tk.str("time"),
                    createdAt = tk.optLong("createdAt", 0L),
                    originIso = tk.str("originIso").ifBlank { todayIso },
                    isRepeatInstance = tk.optBoolean("isRepeatInstance", false),
                    repeat = tk.str("repeat").ifBlank { "none" }
                )
            } ?: emptyList()
            val sorted = PlannerEngine.sortTasks(parsedTasks)
            PlannerSnapshot(
                date = todayIso,
                total = sorted.size,
                completed = sorted.count { it.done },
                tasks = sorted,
                notePreview = plannerObj.strOrNull("notePreview")
            )
        } else {
            val pRaw = root.optJSONObject("plannerRaw")
            PlannerEngine.resolveForDate(pRaw, todayIso)
        }

        return PlannerWidgetState(
            language = lang,
            planner = resolved,
            snapshotVersion = version,
            updatedAtMs = updatedAtMs
        )
    }

    /**
     * Toggles a task directly in the committed Planner snapshot with a strictly
     * higher monotonic version. Returns the updated compact JSON string or null on failure.
     */
    @Synchronized
    fun toggleTaskAndCommit(
        context: Context,
        iso: String,
        taskId: String,
        originIso: String,
        isRepeatInstance: Boolean,
        nextDone: Boolean,
        fallbackRawJson: String? = null
    ): String? {
        val p = prefs(context)
        val rawJson = p.getString(KEY_JSON, null) ?: fallbackRawJson ?: return null
        val root = try { JSONObject(rawJson) } catch (_: Exception) { return null }
        val pRaw = root.optJSONObject("plannerRaw") ?: JSONObject().also { root.put("plannerRaw", it) }
        val dayObj = pRaw.optJSONObject(iso) ?: JSONObject().also { pRaw.put(iso, it) }

        val srcIso = originIso.ifBlank { iso }
        val srcDay = pRaw.optJSONObject(srcIso)
        val srcArr = srcDay?.optJSONArray("tasks")
        var taskRepeat = "none"
        if (srcArr != null) {
            for (i in 0 until srcArr.length()) {
                val tk = srcArr.optJSONObject(i) ?: continue
                if (tk.optString("id") == taskId) {
                    taskRepeat = tk.optString("repeat", "none")
                    break
                }
            }
        }
        val repeating = isRepeatInstance || taskRepeat in setOf("daily", "weekly", "monthly", "yearly")
        if (repeating) {
            val repDone = dayObj.optJSONObject("repeatDone") ?: JSONObject().also { dayObj.put("repeatDone", it) }
            repDone.put(taskId, nextDone)
        } else {
            val arr = dayObj.optJSONArray("tasks")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val tk = arr.optJSONObject(i) ?: continue
                    if (tk.optString("id") == taskId) {
                        tk.put("done", nextDone)
                        break
                    }
                }
            }
        }

        val recomputed = PlannerEngine.resolveForDate(pRaw, iso)
        val oldPreview = root.optJSONObject("planner")?.optString("notePreview", "")?.ifBlank { null }
        val finalSnap = if (recomputed.notePreview == null && oldPreview != null) {
            recomputed.copy(notePreview = oldPreview)
        } else {
            recomputed
        }

        val curVersion = p.getLong(KEY_VERSION, parseVersion(root))
        val nowMs = System.currentTimeMillis()
        val nextVersion = maxOf(nowMs, curVersion + 1L)
        val lang = root.optString("language", p.getString(KEY_LANG, "ms") ?: "ms").ifBlank { "ms" }
        root.put("planner", PlannerEngine.toJson(finalSnap))
        val compact = extractCompactPlannerJson(root, nextVersion, nowMs)

        val ok = p.edit()
            .putString(KEY_JSON, compact)
            .putLong(KEY_VERSION, nextVersion)
            .putLong(KEY_UPDATED_AT, nowMs)
            .putString(KEY_LANG, lang)
            .commit()
        if (!ok) return null
        PendingPlannerToggleStore.enqueue(context, iso, taskId, srcIso, isRepeatInstance, nextDone)
        return compact
    }
}

private val Context.dataStore by preferencesDataStore(name = "kalendar_widget")

/** Shared widget storage. The web localStorage is never read by widgets. */
object WidgetRepository {
    private val KEY = stringPreferencesKey("widget_json")
    private val mutex = Mutex()

    suspend fun write(context: Context, json: String): Boolean {
        return mutex.withLock {
            val incoming = try { JSONObject(json) } catch (_: Exception) { return@withLock false }
            val incomingVer = PlannerSnapshotStore.parseVersion(incoming)
            val incomingUpd = PlannerSnapshotStore.parseUpdatedAtMs(incoming)

            val existingRaw = context.dataStore.data.first()[KEY]
            val existing = existingRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
            val existingVer = existing?.let { PlannerSnapshotStore.parseVersion(it) } ?: 0L
            val existingUpd = existing?.let { PlannerSnapshotStore.parseUpdatedAtMs(it) } ?: 0L

            // Never let a strictly older snapshot overwrite a newer one in DataStore.
            if (existing != null && incomingVer > 0L && existingVer > 0L && incomingVer < existingVer) {
                return@withLock false
            }
            if (existing != null && incomingVer > 0L && incomingVer == existingVer && incomingUpd < existingUpd) {
                return@withLock false
            }

            // Preserve any strictly newer Planner state committed in PlannerSnapshotStore.
            val plannerStoreVer = PlannerSnapshotStore.readVersion(context)
            if (plannerStoreVer > incomingVer) {
                val latestPlannerRaw = PlannerSnapshotStore.readRaw(context)
                val latestPlannerObj = latestPlannerRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
                if (latestPlannerObj != null) {
                    latestPlannerObj.optJSONObject("planner")?.let { incoming.put("planner", it) }
                    latestPlannerObj.optJSONObject("plannerRaw")?.let { incoming.put("plannerRaw", it) }
                    incoming.put("snapshotVersion", plannerStoreVer)
                    incoming.put("updatedAt", maxOf(incomingUpd, PlannerSnapshotStore.readUpdatedAtMs(context)))
                }
            }

            val finalJson = incoming.toString()
            context.dataStore.edit { it[KEY] = finalJson }
            if (incoming.has("planner") || incoming.has("plannerRaw")) {
                PlannerSnapshotStore.writeIfNewer(context, finalJson)
            }
            true
        }
    }

    /**
     * Merges a compact Planner snapshot into DataStore without losing calendar/prayer/location
     * data and without allowing an older snapshot version to overwrite a newer one.
     */
    suspend fun mergePlannerOnly(context: Context, plannerJson: String): Boolean = mutex.withLock {
        val incoming = try { JSONObject(plannerJson) } catch (_: Exception) { return@withLock false }
        val incomingVer = PlannerSnapshotStore.parseVersion(incoming)
        val incomingUpd = PlannerSnapshotStore.parseUpdatedAtMs(incoming)

        val existingRaw = context.dataStore.data.first()[KEY] ?: return@withLock false
        val root = try { JSONObject(existingRaw) } catch (_: Exception) { return@withLock false }
        val existingVer = PlannerSnapshotStore.parseVersion(root)
        val existingUpd = PlannerSnapshotStore.parseUpdatedAtMs(root)

        if (incomingVer > 0L && existingVer > 0L && incomingVer < existingVer) return@withLock false
        if (incomingVer > 0L && incomingVer == existingVer && incomingUpd < existingUpd) return@withLock false

        incoming.optJSONObject("planner")?.let { root.put("planner", it) }
        incoming.optJSONObject("plannerRaw")?.let { root.put("plannerRaw", it) }
        if (incoming.has("language")) root.put("language", incoming.optString("language", "ms"))
        root.put("snapshotVersion", incomingVer)
        root.put("updatedAt", incomingUpd)
        context.dataStore.edit { it[KEY] = root.toString() }
        true
    }

    /**
     * Safely merges refreshed JAKIM prayer data into the LATEST stored snapshot while
     * preserving the newest Planner tasks/ticks/version.
     */
    suspend fun mergePrayerUpdate(
        context: Context,
        stateCode: String,
        stateName: String,
        zoneCode: String,
        zoneName: String,
        schoolGroup: String,
        days: JSONArray,
        prayerUpdatedAt: String
    ): Boolean = mutex.withLock {
        val raw = context.dataStore.data.first()[KEY] ?: return@withLock false
        val merged = try { JSONObject(raw) } catch (_: Exception) { return@withLock false }
        val loc = merged.optJSONObject("location") ?: JSONObject().also { merged.put("location", it) }
        loc.put("stateCode", stateCode)
        loc.put("stateName", stateName)
        loc.put("zoneCode", zoneCode)
        loc.put("zoneName", zoneName)
        loc.put("schoolGroup", schoolGroup)
        merged.put("prayerDays", days)
        val status = merged.optJSONObject("status") ?: JSONObject().also { merged.put("status", it) }
        status.put("prayerUpdatedAt", prayerUpdatedAt)
        status.put("prayerSource", "live")
        status.put("prayerZone", zoneCode)

        // Preserve any newer Planner state committed while network request was in flight.
        val plannerStoreVer = PlannerSnapshotStore.readVersion(context)
        val mergedVer = PlannerSnapshotStore.parseVersion(merged)
        if (plannerStoreVer > mergedVer) {
            val latestPlannerRaw = PlannerSnapshotStore.readRaw(context)
            val latestPlannerObj = latestPlannerRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
            if (latestPlannerObj != null) {
                latestPlannerObj.optJSONObject("planner")?.let { merged.put("planner", it) }
                latestPlannerObj.optJSONObject("plannerRaw")?.let { merged.put("plannerRaw", it) }
                merged.put("snapshotVersion", plannerStoreVer)
                merged.put("updatedAt", maxOf(PlannerSnapshotStore.parseUpdatedAtMs(merged), PlannerSnapshotStore.readUpdatedAtMs(context)))
            }
        }
        context.dataStore.edit { it[KEY] = merged.toString() }
        true
    }

    suspend fun readRaw(context: Context): String? =
        context.dataStore.data.first()[KEY]

    suspend fun read(context: Context): Snapshot? =
        readRaw(context)?.let { parseSnapshot(it) }

    suspend fun togglePlannerTask(
        context: Context,
        iso: String,
        taskId: String,
        originIso: String,
        isRepeatInstance: Boolean,
        nextDone: Boolean
    ): Boolean {
        val fallbackRaw = readRaw(context)
        val updatedCompact = PlannerSnapshotStore.toggleTaskAndCommit(
            context, iso, taskId, originIso, isRepeatInstance, nextDone, fallbackRaw
        ) ?: return false
        mergePlannerOnly(context, updatedCompact)
        return true
    }
}

/**
 * Single source of truth for Android widget glass mode.
 * Stored in SharedPreferences under key "glass_mode" with values:
 * "auto" (default), "cerah", or "gelap".
 * Survives app close, device reboot, and APK updates.
 */
object GlassModeStore {
    const val PREFS_NAME = WidgetAppearanceStore.PREFS_NAME
    const val KEY_GLASS_MODE = WidgetAppearanceStore.KEY_GLASS_MODE
    const val MODE_AUTO = WidgetAppearanceStore.MODE_AUTO
    const val MODE_LIGHT = WidgetAppearanceStore.MODE_LIGHT
    const val MODE_DARK = WidgetAppearanceStore.MODE_DARK
    const val MODE_CUSTOM = WidgetAppearanceStore.MODE_CUSTOM

    fun normalize(raw: String?): String = WidgetAppearanceStore.normalizeMode(raw)

    fun read(context: Context): String = WidgetAppearanceStore.readMode(context)

    fun write(context: Context, rawMode: String?): String =
        WidgetAppearanceStore.writeMode(context, rawMode)

    fun resolveIsDark(context: Context): Boolean =
        WidgetThemeResolver.resolve(context).isDarkBackground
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

    fun hasExplicitLocation(context: Context): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(KEY_ZONE_CODE)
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
