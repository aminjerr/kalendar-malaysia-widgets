package my.kalendarmalaysia.app.planner

import android.content.Context
import my.kalendarmalaysia.app.widget.PlannerSnapshotStore
import my.kalendarmalaysia.app.widget.WidgetAppearanceStore
import my.kalendarmalaysia.app.widget.WidgetRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ScheduledPlannerAlarm(
    val key: String,
    val reqCode: Int,
    val notifId: Int,
    val itemId: String,
    val kind: String,
    val title: String,
    val occDate: String,
    val time: String,
    val originIso: String,
    val isRepeatInstance: Boolean,
    val repeat: String,
    val triggerAtMs: Long,
    val isSnoozed: Boolean = false
)

data class SnoozedPlannerEntry(
    val key: String,
    val itemId: String,
    val kind: String,
    val title: String,
    val occDate: String,
    val time: String,
    val originIso: String,
    val isRepeatInstance: Boolean,
    val repeat: String,
    val triggerAtMs: Long
)

data class FiredPlannerEntry(
    val firedAtMs: Long,
    val time: String
)

data class DigestHoliday(
    val title: String,
    val scope: String,
    val scopeLabel: String
)

data class DailyDigestDay(
    val date: String,
    val holidays: List<DigestHoliday>,
    val isPayday: Boolean
)

/**
 * SharedPreferences store for Planner reminder settings, active alarms, snoozes,
 * fired-reminder deduplication, and the 35-day holiday/payday morning digest.
 *
 * Intentionally keeps ZERO static in-memory cache of Planner tasks so every read
 * reflects the latest committed state from PlannerSnapshotStore / WidgetRepository.
 */
object PlannerNotificationStore {
    private const val KEY_ENABLED = "planner_notif_enabled"
    private const val KEY_ASKED_PERM = "planner_notif_asked_before"
    private const val KEY_SCHEDULED = "planner_notif_scheduled_json"
    private const val KEY_SNOOZED = "planner_notif_snoozed_json"
    private const val KEY_FIRED = "planner_notif_fired_json"
    private const val KEY_DIGEST = "planner_daily_digest_json"
    private const val KEY_LAST_COUNT = "planner_notif_last_count"
    private const val KEY_NEXT_LABEL = "planner_notif_last_next_label"
    private const val KEY_MORNING_NEXT_LABEL = "planner_morning_next_label"
    private const val KEY_LAST_EXACT = "planner_notif_last_exact"

    private const val FIRED_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(WidgetAppearanceStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    fun wasPermissionAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ASKED_PERM, false)

    fun markPermissionAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_ASKED_PERM, true).commit()
    }

    @Synchronized
    fun readScheduled(context: Context): List<ScheduledPlannerAlarm> {
        val raw = prefs(context).getString(KEY_SCHEDULED, null) ?: return emptyList()
        val arr = try { JSONArray(raw) } catch (_: Exception) { return emptyList() }
        val out = ArrayList<ScheduledPlannerAlarm>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key", "")
            val reqCode = o.optInt("reqCode", -1)
            if (key.isBlank() || reqCode < 0) continue
            out.add(
                ScheduledPlannerAlarm(
                    key = key,
                    reqCode = reqCode,
                    notifId = o.optInt("notifId", reqCode),
                    itemId = o.optString("itemId", ""),
                    kind = o.optString("kind", "task"),
                    title = o.optString("title", ""),
                    occDate = o.optString("occDate", ""),
                    time = o.optString("time", ""),
                    originIso = o.optString("originIso", ""),
                    isRepeatInstance = o.optBoolean("isRepeatInstance", false),
                    repeat = o.optString("repeat", "none"),
                    triggerAtMs = o.optLong("triggerAtMs", 0L),
                    isSnoozed = o.optBoolean("isSnoozed", false)
                )
            )
        }
        return out
    }

    @Synchronized
    fun saveScheduled(context: Context, list: List<ScheduledPlannerAlarm>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject()
                    .put("key", a.key)
                    .put("reqCode", a.reqCode)
                    .put("notifId", a.notifId)
                    .put("itemId", a.itemId)
                    .put("kind", a.kind)
                    .put("title", a.title)
                    .put("occDate", a.occDate)
                    .put("time", a.time)
                    .put("originIso", a.originIso)
                    .put("isRepeatInstance", a.isRepeatInstance)
                    .put("repeat", a.repeat)
                    .put("triggerAtMs", a.triggerAtMs)
                    .put("isSnoozed", a.isSnoozed)
            )
        }
        prefs(context).edit().putString(KEY_SCHEDULED, arr.toString()).commit()
    }

    @Synchronized
    fun readSnoozed(context: Context): MutableMap<String, SnoozedPlannerEntry> {
        val out = LinkedHashMap<String, SnoozedPlannerEntry>()
        val raw = prefs(context).getString(KEY_SNOOZED, null) ?: return out
        val obj = try { JSONObject(raw) } catch (_: Exception) { return out }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = obj.optJSONObject(k) ?: continue
            val triggerAt = o.optLong("triggerAtMs", 0L)
            if (triggerAt <= 0L) continue
            out[k] = SnoozedPlannerEntry(
                key = k,
                itemId = o.optString("itemId", ""),
                kind = o.optString("kind", "task"),
                title = o.optString("title", ""),
                occDate = o.optString("occDate", ""),
                time = o.optString("time", ""),
                originIso = o.optString("originIso", ""),
                isRepeatInstance = o.optBoolean("isRepeatInstance", false),
                repeat = o.optString("repeat", "none"),
                triggerAtMs = triggerAt
            )
        }
        return out
    }

    @Synchronized
    fun saveSnoozed(context: Context, map: Map<String, SnoozedPlannerEntry>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(
                k,
                JSONObject()
                    .put("itemId", v.itemId)
                    .put("kind", v.kind)
                    .put("title", v.title)
                    .put("occDate", v.occDate)
                    .put("time", v.time)
                    .put("originIso", v.originIso)
                    .put("isRepeatInstance", v.isRepeatInstance)
                    .put("repeat", v.repeat)
                    .put("triggerAtMs", v.triggerAtMs)
            )
        }
        prefs(context).edit().putString(KEY_SNOOZED, obj.toString()).commit()
    }

    @Synchronized
    fun putSnooze(context: Context, entry: SnoozedPlannerEntry) {
        val map = readSnoozed(context)
        map[entry.key] = entry
        saveSnoozed(context, map)
    }

    @Synchronized
    fun removeSnooze(context: Context, key: String) {
        val map = readSnoozed(context)
        if (map.remove(key) != null) {
            saveSnoozed(context, map)
        }
    }

    @Synchronized
    fun readFired(context: Context, nowMs: Long = System.currentTimeMillis()): MutableMap<String, FiredPlannerEntry> {
        val out = LinkedHashMap<String, FiredPlannerEntry>()
        val raw = prefs(context).getString(KEY_FIRED, null) ?: return out
        val obj = try { JSONObject(raw) } catch (_: Exception) { return out }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = obj.optJSONObject(k) ?: continue
            val at = o.optLong("firedAtMs", 0L)
            if (at <= 0L || nowMs - at > FIRED_RETENTION_MS) continue
            out[k] = FiredPlannerEntry(
                firedAtMs = at,
                time = o.optString("time", "")
            )
        }
        return out
    }

    @Synchronized
    fun markFired(context: Context, key: String, time: String, firedAtMs: Long = System.currentTimeMillis()) {
        val map = readFired(context, firedAtMs)
        map[key] = FiredPlannerEntry(firedAtMs = firedAtMs, time = time)
        saveFired(context, map)
    }

    @Synchronized
    fun saveFired(context: Context, map: Map<String, FiredPlannerEntry>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(
                k,
                JSONObject()
                    .put("firedAtMs", v.firedAtMs)
                    .put("time", v.time)
            )
        }
        prefs(context).edit().putString(KEY_FIRED, obj.toString()).commit()
    }

    @Synchronized
    fun saveDigestFromSnapshotJson(context: Context, json: String?): Boolean {
        if (json.isNullOrBlank()) return false
        val root = try { JSONObject(json) } catch (_: Exception) { return false }
        val digest = root.optJSONObject("dailyDigest") ?: return false
        val incomingUpdatedAt = digest.optLong("updatedAt", 0L)
        val existingRaw = prefs(context).getString(KEY_DIGEST, null)
        val existingObj = existingRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
        val existingUpdatedAt = existingObj?.optLong("updatedAt", 0L) ?: 0L
        if (existingObj != null && incomingUpdatedAt > 0L && existingUpdatedAt > incomingUpdatedAt) {
            return false
        }
        return prefs(context).edit().putString(KEY_DIGEST, digest.toString()).commit()
    }

    @Synchronized
    fun readDigestDay(context: Context, dateIso: String): DailyDigestDay {
        val raw = prefs(context).getString(KEY_DIGEST, null)
        val obj = raw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
        val dayObj = obj?.optJSONObject("days")?.optJSONObject(dateIso)
        if (dayObj == null) {
            return DailyDigestDay(date = dateIso, holidays = emptyList(), isPayday = false)
        }
        val hols = ArrayList<DigestHoliday>()
        val hArr = dayObj.optJSONArray("holidays")
        if (hArr != null) {
            for (i in 0 until hArr.length()) {
                val h = hArr.optJSONObject(i) ?: continue
                val title = h.optString("title", "").trim()
                if (title.isBlank()) continue
                val scope = h.optString("scope", "state").ifBlank { "state" }
                val scopeLabel = h.optString("scopeLabel", "").ifBlank {
                    if (scope == "federal") "Cuti Umum" else "Cuti Negeri"
                }
                hols.add(DigestHoliday(title = title, scope = scope, scopeLabel = scopeLabel))
            }
        }
        return DailyDigestDay(
            date = dateIso,
            holidays = hols,
            isPayday = dayObj.optBoolean("isPayday", false)
        )
    }

    @Synchronized
    fun saveStatus(
        context: Context,
        activeCount: Int,
        nextLabel: String?,
        morningNextLabel: String?,
        usedExact: Boolean
    ) {
        val ed = prefs(context).edit()
            .putInt(KEY_LAST_COUNT, activeCount)
            .putBoolean(KEY_LAST_EXACT, usedExact)
        if (nextLabel.isNullOrBlank()) ed.remove(KEY_NEXT_LABEL)
        else ed.putString(KEY_NEXT_LABEL, nextLabel)
        if (morningNextLabel.isNullOrBlank()) ed.remove(KEY_MORNING_NEXT_LABEL)
        else ed.putString(KEY_MORNING_NEXT_LABEL, morningNextLabel)
        ed.commit()
    }

    fun getLastCount(context: Context): Int =
        prefs(context).getInt(KEY_LAST_COUNT, 0)

    fun getNextLabel(context: Context): String? =
        prefs(context).getString(KEY_NEXT_LABEL, null)?.ifBlank { null }

    fun getMorningNextLabel(context: Context): String? =
        prefs(context).getString(KEY_MORNING_NEXT_LABEL, null)?.ifBlank { null }

    fun wasLastAlarmExact(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAST_EXACT, true)

    /**
     * Reads the freshest plannerRaw JSONObject directly from PlannerSnapshotStore,
     * falling back to WidgetRepository if PlannerSnapshotStore is empty.
     */
    suspend fun readFreshPlannerRaw(context: Context): JSONObject? {
        val fastRaw = PlannerSnapshotStore.readRaw(context)
        val fastObj = fastRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
        val fastPlanner = fastObj?.optJSONObject("plannerRaw")
        if (fastPlanner != null && fastPlanner.length() > 0) return fastPlanner

        val repoRaw = WidgetRepository.readRaw(context)
        val repoObj = repoRaw?.let { try { JSONObject(it) } catch (_: Exception) { null } }
        return repoObj?.optJSONObject("plannerRaw") ?: fastPlanner
    }

    /** Formats a trigger timestamp in device local timezone for UI status display. */
    fun formatTriggerLabel(triggerAtMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val zdt = Instant.ofEpochMilli(triggerAtMs).atZone(zone)
        val today = LocalDate.now(zone)
        val dayLabel = when (zdt.toLocalDate()) {
            today -> "Hari ini"
            today.plusDays(1) -> "Esok"
            else -> zdt.toLocalDate().toString()
        }
        val hm = "%02d:%02d".format(zdt.hour, zdt.minute)
        return "$dayLabel $hm"
    }
}
