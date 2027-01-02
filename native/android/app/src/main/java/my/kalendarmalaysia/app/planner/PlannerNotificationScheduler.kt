package my.kalendarmalaysia.app.planner

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import my.kalendarmalaysia.app.R
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.min

data class ResolvedPlannerItem(
    val id: String,
    val kind: String,
    val title: String,
    val date: String,
    val time: String,
    val done: Boolean,
    val originIso: String,
    val isRepeatInstance: Boolean,
    val repeat: String
)

data class MorningSummaryContent(
    val title: String,
    val collapsedText: String,
    val expandedText: String,
    val lines: List<String>
)

/**
 * Separate notification scheduler for:
 *  - Part A: Planner item reminders (channel "Planner", rules for event/task/birthday, 35 days ahead)
 *  - Part B: Daily 07:00 AM morning summary notification (dedicated ID 77000, skips empty days)
 *
 * Completely independent from Azan ("azan_alert_channel") and PrayerAlarmReceiver.
 */
object PlannerNotificationScheduler {
    const val CHANNEL_ID = "planner_reminder_channel"
    const val CHANNEL_NAME = "Planner"

    const val ACTION_PLANNER_REMINDER = "my.kalendarmalaysia.app.ACTION_PLANNER_REMINDER"
    const val ACTION_MARK_DONE = "my.kalendarmalaysia.app.ACTION_PLANNER_MARK_DONE"
    const val ACTION_SNOOZE_10M = "my.kalendarmalaysia.app.ACTION_PLANNER_SNOOZE_10M"
    const val ACTION_MORNING_SUMMARY = "my.kalendarmalaysia.app.ACTION_PLANNER_MORNING_SUMMARY"

    const val EXTRA_ITEM_KEY = "item_key"
    const val EXTRA_ITEM_ID = "item_id"
    const val EXTRA_ITEM_KIND = "item_kind"
    const val EXTRA_ITEM_TITLE = "item_title"
    const val EXTRA_ITEM_DATE = "item_date"
    const val EXTRA_ITEM_TIME = "item_time"
    const val EXTRA_ORIGIN_ISO = "origin_iso"
    const val EXTRA_IS_REPEAT = "is_repeat"
    const val EXTRA_REPEAT = "repeat"
    const val EXTRA_NOTIF_ID = "notif_id"
    const val EXTRA_IS_SNOOZED = "is_snoozed"

    const val MORNING_SUMMARY_NOTIF_ID = 77000
    const val MORNING_SUMMARY_REQ_CODE = 77001
    private const val TEST_PLANNER_NOTIF_ID = 77002
    private const val REQ_CODE_BASE = 600000
    private const val REQ_CODE_SPAN = 90000

    private const val HORIZON_DAYS = 35L
    private const val MORNING_HOUR = 7
    private const val MORNING_MINUTE = 0
    private const val ALL_DAY_HOUR = 9
    private const val ALL_DAY_MINUTE = 0
    private const val EVENT_LEAD_MINUTES = 15L
    const val SNOOZE_MINUTES = 10L
    private const val MAX_SYSTEM_ALARMS = 180

    private val ISO_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_RE = Regex("^(\\d{2}):(\\d{2})")

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ch = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Peringatan acara, tugasan, hari jadi dan ringkasan pagi Planner."
            enableVibration(true)
            enableLights(true)
            setSound(soundUri, attrs)
        }
        nm.createNotificationChannel(ch)
    }

    fun hasNotificationPermission(context: Context): Boolean =
        AzanSettingsStore.hasNotificationPermission(context)

    fun canScheduleExact(context: Context): Boolean =
        AzanSettingsStore.hasExactAlarmPermission(context)

    fun stableRequestCode(key: String, used: Set<Int> = emptySet()): Int {
        var code = REQ_CODE_BASE + (abs(key.hashCode()) % REQ_CODE_SPAN)
        var guard = 0
        while (used.contains(code) && guard < 1000) {
            code = REQ_CODE_BASE + ((code - REQ_CODE_BASE + 1) % REQ_CODE_SPAN)
            guard++
        }
        return code
    }

    private fun normalizeTime(raw: String?): String {
        val m = TIME_RE.find(raw?.trim().orEmpty()) ?: return ""
        val h = m.groupValues[1].toIntOrNull() ?: return ""
        val min = m.groupValues[2].toIntOrNull() ?: return ""
        if (h !in 0..23 || min !in 0..59) return ""
        return "%02d:%02d".format(h, min)
    }

    private fun parseLocalTime(hm: String): LocalTime? {
        val norm = normalizeTime(hm)
        if (norm.isEmpty()) return null
        return try { LocalTime.parse(norm) } catch (_: Exception) { null }
    }

    private fun isRepeating(repeat: String): Boolean =
        repeat == "daily" || repeat == "weekly" || repeat == "monthly" || repeat == "yearly"

    private fun matchesMonthly(origDate: LocalDate, targetDate: LocalDate): Boolean =
        targetDate.dayOfMonth == min(origDate.dayOfMonth, targetDate.lengthOfMonth())

    /**
     * Resolves ALL non-note Planner items (task, event, birthday) for [iso],
     * matching plTasksForDate in the PWA including repeats, skips, overrides, and done state.
     */
    fun resolveAllItemsForDate(plannerRaw: JSONObject?, iso: String): List<ResolvedPlannerItem> {
        if (plannerRaw == null) return emptyList()
        val targetDate = try { LocalDate.parse(iso) } catch (_: Exception) { return emptyList() }
        val dayObj = plannerRaw.optJSONObject(iso)
        val repDone = dayObj?.optJSONObject("repeatDone")
        val repSkip = dayObj?.optJSONObject("repeatSkip")
        val repOv = dayObj?.optJSONObject("repeatOverrides")

        val directIds = HashSet<String>()
        val items = ArrayList<ResolvedPlannerItem>()

        fun buildItem(raw: JSONObject, originIso: String, isRepeatInstance: Boolean): ResolvedPlannerItem? {
            val id = raw.optString("id", "").trim()
            if (id.isEmpty()) return null
            if (repSkip?.optBoolean(id, false) == true) return null
            val ov = repOv?.optJSONObject(id)
            val kind = (ov?.optString("kind", "")?.ifBlank { null }
                ?: raw.optString("kind", "task").ifBlank { "task" }).lowercase()
            if (kind !in setOf("task", "event", "birthday")) return null // Never notify for notes

            val repeat = raw.optString("repeat", "none").ifBlank { "none" }
            val rawTime = ov?.optString("time", "")?.ifBlank { null }
                ?: ov?.optString("startHour", "")?.ifBlank { null }
                ?: raw.optString("time", "").ifBlank { null }
                ?: raw.optString("startHour", "")
            val time = normalizeTime(rawTime)
            val titleDefault = when (kind) {
                "event" -> "Acara"
                "birthday" -> "Hari Jadi"
                else -> "Tugasan"
            }
            val title = (ov?.optString("title", "")?.ifBlank { null }
                ?: raw.optString("title", "")).trim().ifBlank { titleDefault }
            val done = if (isRepeatInstance || isRepeating(repeat)) {
                repDone?.optBoolean(id, false) == true
            } else {
                raw.optBoolean("done", false)
            }
            return ResolvedPlannerItem(
                id = id,
                kind = kind,
                title = title,
                date = iso,
                time = time,
                done = done,
                originIso = originIso,
                isRepeatInstance = isRepeatInstance,
                repeat = repeat
            )
        }

        val directArr = dayObj?.optJSONArray("tasks")
        if (directArr != null) {
            for (i in 0 until directArr.length()) {
                val raw = directArr.optJSONObject(i) ?: continue
                val id = raw.optString("id", "").trim()
                if (id.isNotEmpty()) directIds.add(id)
                buildItem(raw, iso, false)?.let { items.add(it) }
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
                val id = raw.optString("id", "").trim()
                if (id.isEmpty() || directIds.contains(id)) continue
                val repeat = raw.optString("repeat", "none").ifBlank { "none" }
                val hit = when (repeat) {
                    "daily" -> true
                    "weekly" -> origDate.dayOfWeek == targetDate.dayOfWeek
                    "monthly" -> matchesMonthly(origDate, targetDate)
                    "yearly" -> origDate.monthValue == targetDate.monthValue && origDate.dayOfMonth == targetDate.dayOfMonth
                    else -> false
                }
                if (!hit) continue
                buildItem(raw, origIso, true)?.let { items.add(it) }
            }
        }

        return items
    }

    /**
     * Computes exact reminder trigger time in device local timezone according to rules:
     *  - event with time: 15 min before start; if remaining < 15 min, at start time (unless already fired for same time)
     *  - task with time: at task time
     *  - task without time: null (no notification)
     *  - event without time (Sepanjang hari): 09:00 on event day
     *  - birthday: 09:00 on birthday day
     */
    fun computeReminderAtMs(
        item: ResolvedPlannerItem,
        nowMs: Long,
        zone: ZoneId,
        alreadyFiredForSameTime: Boolean
    ): Long? {
        if (item.done) return null
        val occDate = try { LocalDate.parse(item.date) } catch (_: Exception) { return null }
        return when (item.kind) {
            "task" -> {
                val lt = parseLocalTime(item.time) ?: return null
                val startMs = ZonedDateTime.of(occDate, lt, zone).toInstant().toEpochMilli()
                if (startMs > nowMs) startMs else null
            }
            "event" -> {
                val lt = parseLocalTime(item.time)
                if (lt != null) {
                    val startZdt = ZonedDateTime.of(occDate, lt, zone)
                    val leadMs = startZdt.minusMinutes(EVENT_LEAD_MINUTES).toInstant().toEpochMilli()
                    val startMs = startZdt.toInstant().toEpochMilli()
                    when {
                        leadMs > nowMs -> leadMs
                        startMs > nowMs && !alreadyFiredForSameTime -> startMs
                        else -> null
                    }
                } else {
                    val morningMs = ZonedDateTime.of(occDate, LocalTime.of(ALL_DAY_HOUR, ALL_DAY_MINUTE), zone)
                        .toInstant().toEpochMilli()
                    if (morningMs > nowMs) morningMs else null
                }
            }
            "birthday" -> {
                val morningMs = ZonedDateTime.of(occDate, LocalTime.of(ALL_DAY_HOUR, ALL_DAY_MINUTE), zone)
                    .toInstant().toEpochMilli()
                if (morningMs > nowMs) morningMs else null
            }
            else -> null
        }
    }

    private fun piFlags(extra: Int = PendingIntent.FLAG_UPDATE_CURRENT): Int =
        extra or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun scheduleExactOrFallback(
        context: Context,
        am: AlarmManager,
        triggerAtMs: Long,
        pi: PendingIntent
    ): Boolean {
        val exactAllowed = canScheduleExact(context)
        return try {
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                true
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                false
            }
        } catch (_: SecurityException) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } catch (_: Exception) {
                try { am.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi) } catch (_: Exception) {}
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun cancelAlarmByReqCode(context: Context, am: AlarmManager, reqCode: Int, action: String) {
        val intent = Intent(context, PlannerAlarmReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            piFlags(PendingIntent.FLAG_NO_CREATE)
        )
        if (pi != null) {
            try { am.cancel(pi) } catch (_: Exception) {}
            try { pi.cancel() } catch (_: Exception) {}
        }
    }

    fun cancelAll(context: Context) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        PlannerNotificationStore.readScheduled(appCtx).forEach { prev ->
            cancelAlarmByReqCode(appCtx, am, prev.reqCode, ACTION_PLANNER_REMINDER)
        }
        cancelAlarmByReqCode(appCtx, am, MORNING_SUMMARY_REQ_CODE, ACTION_MORNING_SUMMARY)
        PlannerNotificationStore.saveScheduled(appCtx, emptyList())
        PlannerNotificationStore.saveStatus(
            context = appCtx,
            activeCount = 0,
            nextLabel = null,
            morningNextLabel = null,
            usedExact = canScheduleExact(appCtx)
        )
    }

    /**
     * Reschedules BOTH Part A (Planner item reminders) and Part B (07:00 AM morning summary).
     * Safe to call repeatedly: cancels stale alarms, keeps stable requestCodes, never duplicates.
     */
    suspend fun rescheduleAll(context: Context): Int {
        val appCtx = context.applicationContext
        ensureChannel(appCtx)
        if (!PlannerNotificationStore.isEnabled(appCtx)) {
            cancelAll(appCtx)
            return 0
        }
        val itemCount = rescheduleItemReminders(appCtx)
        scheduleMorningSummary(appCtx)
        return itemCount
    }

    suspend fun rescheduleItemReminders(context: Context): Int {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return 0
        val prevList = PlannerNotificationStore.readScheduled(appCtx)

        if (!PlannerNotificationStore.isEnabled(appCtx) || !hasNotificationPermission(appCtx)) {
            prevList.forEach { cancelAlarmByReqCode(appCtx, am, it.reqCode, ACTION_PLANNER_REMINDER) }
            PlannerNotificationStore.saveScheduled(appCtx, emptyList())
            PlannerNotificationStore.saveStatus(
                context = appCtx,
                activeCount = 0,
                nextLabel = null,
                morningNextLabel = if (PlannerNotificationStore.isEnabled(appCtx)) {
                    PlannerNotificationStore.getMorningNextLabel(appCtx)
                } else null,
                usedExact = canScheduleExact(appCtx)
            )
            return 0
        }

        val zone = ZoneId.systemDefault()
        val nowMs = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val plannerRaw = PlannerNotificationStore.readFreshPlannerRaw(appCtx)
        val snoozedMap = PlannerNotificationStore.readSnoozed(appCtx)
        val firedMap = PlannerNotificationStore.readFired(appCtx, nowMs)
        var snoozedDirty = false
        var firedDirty = false

        val desired = ArrayList<ScheduledPlannerAlarm>()
        val usedReqCodes = HashSet<Int>()
        val existingReqByKey = prevList.associate { it.key to it.reqCode }
        val activeItemKeys = HashSet<String>()

        for (offset in 0L until HORIZON_DAYS) {
            val iso = today.plusDays(offset).toString()
            val items = resolveAllItemsForDate(plannerRaw, iso)
            for (item in items) {
                val key = "${item.id}|${item.date}"
                activeItemKeys.add(key)

                // If user changed the item's time, invalidate old fired/snooze state so the new time fires.
                val firedEntry = firedMap[key]
                val firedSameTime = firedEntry != null && firedEntry.time == item.time
                if (firedEntry != null && firedEntry.time != item.time) {
                    firedMap.remove(key)
                    firedDirty = true
                }

                val snoozeEntry = snoozedMap[key]
                if (item.done) {
                    if (snoozeEntry != null) {
                        snoozedMap.remove(key)
                        snoozedDirty = true
                    }
                    continue
                }
                if (snoozeEntry != null && (snoozeEntry.time != item.time || snoozeEntry.triggerAtMs <= nowMs)) {
                    snoozedMap.remove(key)
                    snoozedDirty = true
                }

                val activeSnooze = snoozedMap[key]
                val triggerAtMs = if (activeSnooze != null && activeSnooze.triggerAtMs > nowMs) {
                    activeSnooze.triggerAtMs
                } else {
                    computeReminderAtMs(item, nowMs, zone, firedSameTime)
                } ?: continue

                val preferred = existingReqByKey[key]
                val reqCode = if (preferred != null && !usedReqCodes.contains(preferred)) {
                    preferred
                } else {
                    stableRequestCode(key, usedReqCodes)
                }
                usedReqCodes.add(reqCode)

                desired.add(
                    ScheduledPlannerAlarm(
                        key = key,
                        reqCode = reqCode,
                        notifId = reqCode,
                        itemId = item.id,
                        kind = item.kind,
                        title = item.title,
                        occDate = item.date,
                        time = item.time,
                        originIso = item.originIso,
                        isRepeatInstance = item.isRepeatInstance,
                        repeat = item.repeat,
                        triggerAtMs = triggerAtMs,
                        isSnoozed = activeSnooze != null && activeSnooze.triggerAtMs > nowMs
                    )
                )
            }
        }

        // Remove snoozes belonging to deleted/skipped items
        val snoozeIter = snoozedMap.entries.iterator()
        while (snoozeIter.hasNext()) {
            val e = snoozeIter.next()
            if (!activeItemKeys.contains(e.key) || e.value.triggerAtMs <= nowMs) {
                snoozeIter.remove()
                snoozedDirty = true
            }
        }
        if (snoozedDirty) PlannerNotificationStore.saveSnoozed(appCtx, snoozedMap)
        if (firedDirty) PlannerNotificationStore.saveFired(appCtx, firedMap)

        val capped = desired.sortedBy { it.triggerAtMs }.take(MAX_SYSTEM_ALARMS)
        val nextReqCodes = capped.map { it.reqCode }.toSet()

        // Cancel alarms that are no longer active (edited out, completed, deleted, or past)
        prevList.forEach { old ->
            if (!nextReqCodes.contains(old.reqCode)) {
                cancelAlarmByReqCode(appCtx, am, old.reqCode, ACTION_PLANNER_REMINDER)
            }
        }

        var usedExact = canScheduleExact(appCtx)
        capped.forEach { alarm ->
            val intent = Intent(appCtx, PlannerAlarmReceiver::class.java).apply {
                action = ACTION_PLANNER_REMINDER
                putExtra(EXTRA_ITEM_KEY, alarm.key)
                putExtra(EXTRA_ITEM_ID, alarm.itemId)
                putExtra(EXTRA_ITEM_KIND, alarm.kind)
                putExtra(EXTRA_ITEM_TITLE, alarm.title)
                putExtra(EXTRA_ITEM_DATE, alarm.occDate)
                putExtra(EXTRA_ITEM_TIME, alarm.time)
                putExtra(EXTRA_ORIGIN_ISO, alarm.originIso)
                putExtra(EXTRA_IS_REPEAT, alarm.isRepeatInstance)
                putExtra(EXTRA_REPEAT, alarm.repeat)
                putExtra(EXTRA_NOTIF_ID, alarm.notifId)
                putExtra(EXTRA_IS_SNOOZED, alarm.isSnoozed)
            }
            val pi = PendingIntent.getBroadcast(appCtx, alarm.reqCode, intent, piFlags())
            val exact = scheduleExactOrFallback(appCtx, am, alarm.triggerAtMs, pi)
            if (!exact) usedExact = false
        }

        PlannerNotificationStore.saveScheduled(appCtx, capped)
        val nextAlarm = capped.firstOrNull()
        val nextLabel = nextAlarm?.let {
            val timeLabel = PlannerNotificationStore.formatTriggerLabel(it.triggerAtMs, zone)
            "Seterusnya: ${it.title} ($timeLabel)"
        }
        PlannerNotificationStore.saveStatus(
            context = appCtx,
            activeCount = capped.size,
            nextLabel = nextLabel,
            morningNextLabel = PlannerNotificationStore.getMorningNextLabel(appCtx),
            usedExact = usedExact
        )
        return capped.size
    }

    /**
     * Schedules the daily 07:00 AM morning summary alarm in the phone's local timezone.
     */
    fun scheduleMorningSummary(context: Context): Long? {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        if (!PlannerNotificationStore.isEnabled(appCtx) || !hasNotificationPermission(appCtx)) {
            cancelAlarmByReqCode(appCtx, am, MORNING_SUMMARY_REQ_CODE, ACTION_MORNING_SUMMARY)
            PlannerNotificationStore.saveStatus(
                context = appCtx,
                activeCount = PlannerNotificationStore.getLastCount(appCtx),
                nextLabel = PlannerNotificationStore.getNextLabel(appCtx),
                morningNextLabel = null,
                usedExact = canScheduleExact(appCtx)
            )
            return null
        }

        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var target = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(MORNING_HOUR, MORNING_MINUTE), zone)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        val triggerAtMs = target.toInstant().toEpochMilli()

        val intent = Intent(appCtx, PlannerAlarmReceiver::class.java).apply {
            action = ACTION_MORNING_SUMMARY
        }
        val pi = PendingIntent.getBroadcast(appCtx, MORNING_SUMMARY_REQ_CODE, intent, piFlags())
        val exact = scheduleExactOrFallback(appCtx, am, triggerAtMs, pi)

        val nextMorningLabel = "Ringkasan pagi: ${PlannerNotificationStore.formatTriggerLabel(triggerAtMs, zone)}"
        PlannerNotificationStore.saveStatus(
            context = appCtx,
            activeCount = PlannerNotificationStore.getLastCount(appCtx),
            nextLabel = PlannerNotificationStore.getNextLabel(appCtx),
            morningNextLabel = nextMorningLabel,
            usedExact = exact && PlannerNotificationStore.wasLastAlarmExact(appCtx)
        )
        return triggerAtMs
    }

    private fun kindLabelMs(kind: String): String = when (kind) {
        "event" -> "Acara"
        "birthday" -> "Hari Jadi"
        else -> "Tugasan"
    }

    private fun buildPlannerOpenIntent(context: Context, kind: String, time: String, occDate: String): PendingIntent {
        val tab = if (kind == "event" && time.isNotBlank()) "timeline" else "checklist"
        val uri = Uri.parse("kalendar://planner?tab=$tab&date=$occDate")
        val launch = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val reqCode = stableRequestCode("open|$occDate|$tab|$kind")
        return PendingIntent.getActivity(context, reqCode, launch, piFlags())
    }

    private fun buildCalendarOpenIntent(context: Context, dateIso: String): PendingIntent {
        val uri = Uri.parse("kalendar://calendar?date=$dateIso")
        val launch = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(context, MORNING_SUMMARY_REQ_CODE + 10, launch, piFlags())
    }

    private fun largeAppIcon(context: Context) = try {
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_kalendar)
    } catch (_: Exception) {
        null
    }

    fun showItemNotification(
        context: Context,
        notifId: Int,
        itemKey: String,
        itemId: String,
        kind: String,
        title: String,
        occDate: String,
        time: String,
        originIso: String,
        isRepeatInstance: Boolean,
        repeat: String,
        isSnoozed: Boolean
    ): Boolean {
        val appCtx = context.applicationContext
        if (!hasNotificationPermission(appCtx)) return false
        ensureChannel(appCtx)

        val timeText = when {
            kind == "birthday" -> "09:00"
            time.isNotBlank() -> time
            else -> "Sepanjang hari"
        }
        val body = buildString {
            append(kindLabelMs(kind))
            append(" · ")
            append(timeText)
            if (isSnoozed) append(" (Snooze)")
        }

        val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title.ifBlank { kindLabelMs(kind) })
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(buildPlannerOpenIntent(appCtx, kind, time, occDate))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        largeAppIcon(appCtx)?.let { builder.setLargeIcon(it) }

        // Task ONLY: add safe "Siap" and "Snooze 10 minit" actions.
        // Event & Birthday: tap only (no action buttons).
        if (kind == "task" && itemId.isNotBlank()) {
            val doneIntent = Intent(appCtx, PlannerAlarmReceiver::class.java).apply {
                action = ACTION_MARK_DONE
                putExtra(EXTRA_ITEM_KEY, itemKey)
                putExtra(EXTRA_ITEM_ID, itemId)
                putExtra(EXTRA_ITEM_DATE, occDate)
                putExtra(EXTRA_ORIGIN_ISO, originIso)
                putExtra(EXTRA_IS_REPEAT, isRepeatInstance)
                putExtra(EXTRA_NOTIF_ID, notifId)
            }
            val donePi = PendingIntent.getBroadcast(
                appCtx,
                stableRequestCode("done|$itemKey"),
                doneIntent,
                piFlags()
            )
            builder.addAction(0, "Siap", donePi)

            val snoozeIntent = Intent(appCtx, PlannerAlarmReceiver::class.java).apply {
                action = ACTION_SNOOZE_10M
                putExtra(EXTRA_ITEM_KEY, itemKey)
                putExtra(EXTRA_ITEM_ID, itemId)
                putExtra(EXTRA_ITEM_KIND, kind)
                putExtra(EXTRA_ITEM_TITLE, title)
                putExtra(EXTRA_ITEM_DATE, occDate)
                putExtra(EXTRA_ITEM_TIME, time)
                putExtra(EXTRA_ORIGIN_ISO, originIso)
                putExtra(EXTRA_IS_REPEAT, isRepeatInstance)
                putExtra(EXTRA_REPEAT, repeat)
                putExtra(EXTRA_NOTIF_ID, notifId)
            }
            val snoozePi = PendingIntent.getBroadcast(
                appCtx,
                stableRequestCode("snooze|$itemKey"),
                snoozeIntent,
                piFlags()
            )
            builder.addAction(0, "Snooze 10 minit", snoozePi)
        }

        return try {
            NotificationManagerCompat.from(appCtx).notify(notifId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun sendTestNotification(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (!hasNotificationPermission(appCtx)) return false
        ensureChannel(appCtx)
        val today = LocalDate.now(ZoneId.systemDefault()).toString()
        val nowHm = "%02d:%02d".format(
            ZonedDateTime.now(ZoneId.systemDefault()).hour,
            ZonedDateTime.now(ZoneId.systemDefault()).minute
        )
        val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle("Ujian Notifikasi Planner")
            .setContentText("Acara · $nowHm · Saluran Planner berfungsi.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(buildPlannerOpenIntent(appCtx, "task", nowHm, today))
        largeAppIcon(appCtx)?.let { builder.setLargeIcon(it) }
        return try {
            NotificationManagerCompat.from(appCtx).notify(TEST_PLANNER_NOTIF_ID, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Builds the Part B 07:00 AM morning summary content for [targetDate].
     * Returns null when there are NO holidays, payday, tomorrow holiday/payday,
     * birthdays, events, or incomplete tasks — so no notification is posted on empty days.
     */
    suspend fun buildMorningSummaryContent(
        context: Context,
        targetDate: LocalDate = LocalDate.now(ZoneId.systemDefault())
    ): MorningSummaryContent? {
        val appCtx = context.applicationContext
        val todayIso = targetDate.toString()
        val tomorrowIso = targetDate.plusDays(1).toString()

        val todayDigest = PlannerNotificationStore.readDigestDay(appCtx, todayIso)
        val tomorrowDigest = PlannerNotificationStore.readDigestDay(appCtx, tomorrowIso)
        val plannerRaw = PlannerNotificationStore.readFreshPlannerRaw(appCtx)
        val todayItems = resolveAllItemsForDate(plannerRaw, todayIso)

        val lines = ArrayList<String>()

        // 1. Holidays today (state-aware, clearly labeled Cuti Umum / Cuti Negeri)
        todayDigest.holidays.forEach { h ->
            lines.add("${h.scopeLabel}: ${h.title}")
        }

        // 2. Payday today (exact app salary logic)
        if (todayDigest.isPayday) {
            lines.add("Hari ini gaji")
        }

        // 3. Holidays tomorrow
        tomorrowDigest.holidays.forEach { h ->
            lines.add("Esok ${h.scopeLabel}: ${h.title}")
        }

        // 4. Payday tomorrow
        if (tomorrowDigest.isPayday) {
            lines.add("Esok gaji")
        }

        // 5. Birthdays today
        todayItems
            .filter { it.kind == "birthday" && !it.done }
            .forEach { b ->
                lines.add("Hari Jadi: ${b.title}")
            }

        // 6. Events today (sorted by time; all-day after timed or clearly marked)
        val eventsToday = todayItems
            .filter { it.kind == "event" && !it.done }
            .sortedWith(compareBy<ResolvedPlannerItem> { it.time.isBlank() }.thenBy { it.time }.thenBy { it.title })
        eventsToday.forEach { ev ->
            if (ev.time.isNotBlank()) {
                lines.add("${ev.time} ${ev.title}")
            } else {
                lines.add("Sepanjang hari: ${ev.title}")
            }
        }

        // 7. Incomplete tasks today + earliest timed incomplete task
        val incompleteTasks = todayItems.filter { it.kind == "task" && !it.done }
        if (incompleteTasks.isNotEmpty()) {
            val earliestTimed = incompleteTasks
                .filter { it.time.isNotBlank() }
                .minByOrNull { it.time }
            if (earliestTimed != null) {
                lines.add("${incompleteTasks.size} tugasan hari ini (terawal ${earliestTimed.time} ${earliestTimed.title})")
            } else {
                lines.add("${incompleteTasks.size} tugasan hari ini")
            }
        }

        if (lines.isEmpty()) return null

        val collapsed = lines.joinToString(". ") + "."
        val expanded = lines.joinToString("\n")
        return MorningSummaryContent(
            title = "Kalendar Malaysia hari ini",
            collapsedText = collapsed,
            expandedText = expanded,
            lines = lines
        )
    }

    /**
     * Posts the single daily morning summary notification (ID 77000) with BigTextStyle.
     * On empty days: skips posting completely unless [isTest] is true.
     */
    suspend fun postMorningSummary(
        context: Context,
        targetDate: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        isTest: Boolean = false
    ): Boolean {
        val appCtx = context.applicationContext
        if (!hasNotificationPermission(appCtx)) return false
        ensureChannel(appCtx)

        val content = buildMorningSummaryContent(appCtx, targetDate)
        if (content == null && !isTest) {
            return false
        }

        val title = content?.title ?: "Kalendar Malaysia hari ini"
        val collapsed = content?.collapsedText
            ?: "Tiada cuti, gaji, hari jadi, acara atau tugasan hari ini (ujian sahaja; pukul 7 pagi tidak akan keluar notifikasi pada hari kosong)."
        val expanded = content?.expandedText ?: collapsed

        val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title)
            .setContentText(collapsed)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(buildCalendarOpenIntent(appCtx, targetDate.toString()))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        largeAppIcon(appCtx)?.let { builder.setLargeIcon(it) }

        return try {
            NotificationManagerCompat.from(appCtx).notify(MORNING_SUMMARY_NOTIF_ID, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
