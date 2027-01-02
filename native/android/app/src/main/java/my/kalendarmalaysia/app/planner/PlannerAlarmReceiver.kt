package my.kalendarmalaysia.app.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.KalendarWidgetPlugin
import my.kalendarmalaysia.app.widget.PlannerSnapshotStore
import my.kalendarmalaysia.app.widget.PlannerWidgetRenderer
import my.kalendarmalaysia.app.widget.WidgetRepository
import java.time.LocalDate
import java.time.ZoneId

/**
 * Handles Planner item reminder alarms, task actions ("Siap" & "Snooze 10 minit"),
 * and the daily 07:00 AM morning summary alarm.
 */
class PlannerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appCtx = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    PlannerNotificationScheduler.ACTION_PLANNER_REMINDER -> {
                        handleItemReminder(appCtx, intent)
                    }
                    PlannerNotificationScheduler.ACTION_MARK_DONE -> {
                        handleMarkDone(appCtx, intent)
                    }
                    PlannerNotificationScheduler.ACTION_SNOOZE_10M -> {
                        handleSnooze10m(appCtx, intent)
                    }
                    PlannerNotificationScheduler.ACTION_MORNING_SUMMARY -> {
                        handleMorningSummary(appCtx)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleItemReminder(context: Context, intent: Intent) {
        if (!PlannerNotificationStore.isEnabled(context)) return
        if (!PlannerNotificationScheduler.hasNotificationPermission(context)) return

        val itemId = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_ID).orEmpty()
        val occDate = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_DATE).orEmpty()
        if (itemId.isBlank() || occDate.isBlank()) return

        // Re-verify fresh item state so completed, deleted, or skipped items never notify.
        val plannerRaw = PlannerNotificationStore.readFreshPlannerRaw(context)
        val freshItem = PlannerNotificationScheduler
            .resolveAllItemsForDate(plannerRaw, occDate)
            .firstOrNull { it.id == itemId }

        if (freshItem == null || freshItem.done) {
            PlannerNotificationScheduler.rescheduleItemReminders(context)
            return
        }

        val itemKey = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_KEY)
            ?.ifBlank { "${freshItem.id}|${freshItem.date}" }
            ?: "${freshItem.id}|${freshItem.date}"
        val notifId = intent.getIntExtra(
            PlannerNotificationScheduler.EXTRA_NOTIF_ID,
            PlannerNotificationScheduler.stableRequestCode(itemKey)
        )
        val isSnoozed = intent.getBooleanExtra(PlannerNotificationScheduler.EXTRA_IS_SNOOZED, false)

        val shown = PlannerNotificationScheduler.showItemNotification(
            context = context,
            notifId = notifId,
            itemKey = itemKey,
            itemId = freshItem.id,
            kind = freshItem.kind,
            title = freshItem.title,
            occDate = freshItem.date,
            time = freshItem.time,
            originIso = freshItem.originIso,
            isRepeatInstance = freshItem.isRepeatInstance,
            repeat = freshItem.repeat,
            isSnoozed = isSnoozed
        )

        if (shown) {
            PlannerNotificationStore.markFired(context, itemKey, freshItem.time)
        }
        if (isSnoozed) {
            PlannerNotificationStore.removeSnooze(context, itemKey)
        }
        PlannerNotificationScheduler.rescheduleItemReminders(context)
    }

    private suspend fun handleMarkDone(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_ID).orEmpty()
        val occDate = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_DATE).orEmpty()
        val originIso = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ORIGIN_ISO).orEmpty()
        val isRepeat = intent.getBooleanExtra(PlannerNotificationScheduler.EXTRA_IS_REPEAT, false)
        val itemKey = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_KEY)
            ?.ifBlank { "$itemId|$occDate" }
            ?: "$itemId|$occDate"
        val notifId = intent.getIntExtra(
            PlannerNotificationScheduler.EXTRA_NOTIF_ID,
            PlannerNotificationScheduler.stableRequestCode(itemKey)
        )

        try { NotificationManagerCompat.from(context).cancel(notifId) } catch (_: Exception) {}
        PlannerNotificationStore.removeSnooze(context, itemKey)

        if (itemId.isNotBlank() && occDate.isNotBlank()) {
            val fallbackRaw = WidgetRepository.readRaw(context)
            val updatedCompact = PlannerSnapshotStore.toggleTaskAndCommit(
                context = context,
                iso = occDate,
                taskId = itemId,
                originIso = originIso.ifBlank { occDate },
                isRepeatInstance = isRepeat,
                nextDone = true,
                fallbackRawJson = fallbackRaw
            )
            if (updatedCompact != null) {
                WidgetRepository.mergePlannerOnly(context, updatedCompact)
            }
            PlannerWidgetRenderer.updateAll(context)
            KalendarWidgetPlugin.notifyPlannerWidgetChanged()
        }

        PlannerNotificationScheduler.rescheduleItemReminders(context)
    }

    private suspend fun handleSnooze10m(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_ID).orEmpty()
        val occDate = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_DATE).orEmpty()
        val kind = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_KIND).orEmpty().ifBlank { "task" }
        val title = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_TITLE).orEmpty()
        val time = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_TIME).orEmpty()
        val originIso = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ORIGIN_ISO).orEmpty()
        val isRepeat = intent.getBooleanExtra(PlannerNotificationScheduler.EXTRA_IS_REPEAT, false)
        val repeat = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_REPEAT).orEmpty().ifBlank { "none" }
        val itemKey = intent.getStringExtra(PlannerNotificationScheduler.EXTRA_ITEM_KEY)
            ?.ifBlank { "$itemId|$occDate" }
            ?: "$itemId|$occDate"
        val notifId = intent.getIntExtra(
            PlannerNotificationScheduler.EXTRA_NOTIF_ID,
            PlannerNotificationScheduler.stableRequestCode(itemKey)
        )

        try { NotificationManagerCompat.from(context).cancel(notifId) } catch (_: Exception) {}

        if (itemId.isNotBlank() && occDate.isNotBlank()) {
            val triggerAtMs = System.currentTimeMillis() + (PlannerNotificationScheduler.SNOOZE_MINUTES * 60_000L)
            PlannerNotificationStore.putSnooze(
                context,
                SnoozedPlannerEntry(
                    key = itemKey,
                    itemId = itemId,
                    kind = kind,
                    title = title,
                    occDate = occDate,
                    time = time,
                    originIso = originIso.ifBlank { occDate },
                    isRepeatInstance = isRepeat,
                    repeat = repeat,
                    triggerAtMs = triggerAtMs
                )
            )
            PlannerNotificationScheduler.rescheduleItemReminders(context)
        }
    }

    private suspend fun handleMorningSummary(context: Context) {
        if (PlannerNotificationStore.isEnabled(context) &&
            PlannerNotificationScheduler.hasNotificationPermission(context)
        ) {
            PlannerNotificationScheduler.postMorningSummary(
                context = context,
                targetDate = LocalDate.now(ZoneId.systemDefault()),
                isTest = false
            )
        }
        // Always schedule next day's 07:00 AM alarm while toggle is enabled
        PlannerNotificationScheduler.scheduleMorningSummary(context)
    }
}
