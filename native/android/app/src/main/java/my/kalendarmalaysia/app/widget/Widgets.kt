package my.kalendarmalaysia.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import my.kalendarmalaysia.app.KalendarWidgetPlugin
import my.kalendarmalaysia.app.R
import java.time.DayOfWeek
import java.time.LocalDate

object KMColors {
    val Navy = Color(0xFF0B2A6B)
    val Gold = Color(0xFFFFC94D)
    val GoldDark = Color(0xFFB36B00)
    val Muted = Color(0xFFC9D8F7)
    val MutedLight = Color(0xFF4F6489)
    val GreenMuted = Color(0xFFBFE8CF)
    val GreenMutedLight = Color(0xFF2E6F4E)
    val GreenAccent = Color(0xFF0F7A4A)
    val White = Color.White
    val Ink = Color(0xFF0B1F4A)
    val TodayBgDark = Color(0xFF1D6FF2)
    val TodayBgLight = Color(0xFF0B2A6B)
    val PrayerHighlightDark = Color(0x33FFFFFF)
    val PrayerHighlightLight = Color(0xFFCBEBD6)

    fun category(cat: String): Color = when (cat) {
        "federal" -> Color(0xFFFF5A5A)
        "state" -> Color(0xFFFF9F2E)
        "school" -> Color(0xFFFFC94D)
        "islamic" -> Color(0xFF2ECC71)
        "cultural" -> Color(0xFFB388FF)
        else -> Color(0xFF4DA3FF) // personal
    }
}

private fun paletteFor(context: Context): ResolvedWidgetTheme =
    WidgetThemeResolver.resolve(context)

private val MONTHS_MS = listOf(
    "Januari", "Februari", "Mac", "April", "Mei", "Jun",
    "Julai", "Ogos", "September", "Oktober", "November", "Disember"
)
private val MONTHS_EN = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)

private fun deepLink(context: Context, view: String, query: String? = null): Intent {
    val uri = if (query.isNullOrBlank()) "kalendar://$view" else "kalendar://$view?$query"
    return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        .setPackage(context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

private fun style(
    size: Int,
    color: Color = KMColors.White,
    bold: Boolean = false,
    align: TextAlign = TextAlign.Start
) = TextStyle(
    fontSize = size.sp,
    color = ColorProvider(color),
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    textAlign = align
)

@Composable
private fun Shell(
    context: Context,
    view: String,
    theme: ResolvedWidgetTheme,
    query: String? = null,
    content: @Composable (ResolvedWidgetTheme) -> Unit
) {
    val size = LocalSize.current
    val compact = size.width < 200.dp || size.height < 160.dp
    val radiusDp = if (compact) 22f else 26f
    val bgBitmap = WidgetThemeDrawables.renderCardBitmap(
        theme = theme,
        widthDp = size.width.value.coerceAtLeast(110f),
        heightDp = size.height.value.coerceAtLeast(110f),
        radiusDp = radiusDp
    )
    Box(
        GlanceModifier.fillMaxSize()
            .background(ImageProvider(bgBitmap))
            .cornerRadius(radiusDp.dp)
            .clickable(actionStartActivity(deepLink(context, view, query)))
            .padding(if (compact) 10.dp else 14.dp)
    ) { content(theme) }
}

@Composable
private fun EmptyState(en: Boolean, palette: ResolvedWidgetTheme) {
    Column(
        GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KALENDAR MALAYSIA", style = style(13, palette.accent, true))
        Spacer(GlanceModifier.height(4.dp))
        Text(
            if (en) "Open the app once to load widget data."
            else "Buka aplikasi sekali untuk muatkan data widget.",
            style = style(12, palette.muted)
        )
    }
}

/* ---------------- Widget 1: daily calendar ---------------- */

class DailyWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val theme = paletteFor(context)
        provideContent { DailyContent(context, data, theme) }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DailyWidget()
}

@Composable
private fun DailyContent(context: Context, data: Snapshot?, theme: ResolvedWidgetTheme) {
    Shell(context, "calendar", theme = theme) { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val date = try { LocalDate.parse(data.todayDate) } catch (_: Exception) { null }
        val monthName = date?.let {
            (if (data.en) MONTHS_EN else MONTHS_MS)[it.monthValue - 1]
        } ?: ""
        val compact = LocalSize.current.width < 200.dp
        Column(GlanceModifier.fillMaxSize()) {
            Text(data.weekday().uppercase(), style = style(11, p.muted, true))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${date?.dayOfMonth ?: ""}",
                    style = style(if (compact) 36 else 44, p.primary, true)
                )
                Spacer(GlanceModifier.width(8.dp))
                Column {
                    Text(
                        "$monthName ${date?.year ?: ""}",
                        style = style(if (compact) 13 else 15, p.primary, true),
                        maxLines = 1
                    )
                    Text(
                        data.hijriLabel(),
                        style = style(if (compact) 11 else 13, p.accent, true),
                        maxLines = 1
                    )
                }
            }
            val badge = when {
                data.isPublicHoliday -> if (data.en) "Public holiday" else "Cuti umum"
                data.isStateHoliday -> if (data.en) "State holiday" else "Cuti negeri"
                data.isSchoolBreak -> if (data.en) "School break" else "Cuti sekolah"
                else -> null
            }
            if (badge != null) {
                Spacer(GlanceModifier.height(4.dp))
                Text("● $badge", style = style(12, p.accent, true))
            }
            if (LocalSize.current.height >= 200.dp) {
                Spacer(GlanceModifier.height(6.dp))
                data.todayEvents.take(3).forEach { (title, cat) ->
                    Text(
                        "● $title",
                        style = style(12, KMColors.category(cat)),
                        maxLines = 1
                    )
                }
                if (data.todayEvents.isEmpty()) {
                    Text(
                        if (data.en) "No events today" else "Tiada acara hari ini",
                        style = style(12, p.muted)
                    )
                }
            } else {
                data.todayEvents.firstOrNull()?.let { (title, cat) ->
                    Text(
                        "● ${if (compact) title.substringBefore(" (") else title}",
                        style = style(if (compact) 11 else 12, KMColors.category(cat)),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/* ---------------- Widget 2: prayer times ---------------- */

class PrayerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val theme = paletteFor(context)
        provideContent { PrayerContent(context, data, theme) }
    }
}

class PrayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PrayerWidget()
}

@Composable
private fun PrayerContent(context: Context, data: Snapshot?, theme: ResolvedWidgetTheme) {
    Shell(context, "prayer", theme = theme) { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val (current, next) = PrayerCalc.nextPrayer(data.prayerDays)
        Column(GlanceModifier.fillMaxSize()) {
            Text(
                "${data.zoneName} · ${data.zoneCode}",
                style = style(11, p.muted, true),
                maxLines = 1
            )
            if (next == null) {
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    if (data.en) "Prayer times unavailable. Open the app to refresh."
                    else "Waktu solat tidak tersedia. Buka aplikasi untuk kemas kini.",
                    style = style(13, p.primary, true)
                )
            } else {
                val label = if (current != null) {
                    val curLabel = if (data.en) current.nameEn else current.nameMs
                    if (data.en) "NOW: $curLabel · NEXT" else "SEMASA: $curLabel · SETERUSNYA"
                } else {
                    if (data.en) "NEXT PRAYER" else "SOLAT SETERUSNYA"
                }
                val compact = LocalSize.current.width < 200.dp || LocalSize.current.height < 160.dp
                Text(label, style = style(if (compact) 9 else 10, p.muted, true), maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (data.en) next.nameEn else next.nameMs,
                        style = style(if (compact) 18 else 24, p.primary, true),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width(if (compact) 5.dp else 8.dp))
                    Text(next.time, style = style(if (compact) 18 else 24, p.accent, true))
                }
                Text(
                    PrayerCalc.countdownText(next, data.en),
                    style = style(if (compact) 11 else 13, p.primary, true),
                    maxLines = 1
                )
                if (LocalSize.current.width >= 200.dp) {
                    val today = data.prayerDays.firstOrNull {
                        it.date == LocalDate.now(MYT).toString()
                    } ?: data.prayerDays.firstOrNull()
                    if (today != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        Row(GlanceModifier.fillMaxWidth()) {
                            listOf(
                                Triple("fajr", "Subuh", today.fajr),
                                Triple("dhuhr", "Zohor", today.dhuhr),
                                Triple("asr", "Asar", today.asr),
                                Triple("maghrib", "Maghrib", today.maghrib),
                                Triple("isha", "Isyak", today.isha)
                            ).forEach { (key, name, time) ->
                                val isNext = next.key == key && next.date == today.date
                                val slotMod = GlanceModifier.defaultWeight()
                                    .then(
                                        if (isNext) {
                                            val pillBmp = WidgetThemeDrawables.renderPillBitmap(
                                                fillColorInt = p.pillBgInt,
                                                borderColorInt = WidgetThemeResolver.withAlpha(p.accentRawInt, 120),
                                                radiusPx = 22f
                                            )
                                            GlanceModifier.background(ImageProvider(pillBmp))
                                        } else {
                                            GlanceModifier
                                        }
                                    )
                                    .cornerRadius(11.dp)
                                    .padding(vertical = 4.dp)
                                Column(
                                    slotMod,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        name,
                                        style = style(
                                            10,
                                            if (isNext) p.accent else p.muted,
                                            true,
                                            TextAlign.Center
                                        ),
                                        maxLines = 1
                                    )
                                    Text(
                                        time,
                                        style = style(
                                            12,
                                            if (isNext) p.accent else p.primary,
                                            true,
                                            TextAlign.Center
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (LocalSize.current.height >= 180.dp) {
                Spacer(GlanceModifier.height(6.dp))
                val src = when (data.prayerSource) {
                    "live" -> "JAKIM e-Solat"
                    "cache" -> if (data.en) "Cached JAKIM data" else "Data JAKIM cache"
                    else -> if (data.en) "No prayer data yet" else "Belum ada data solat"
                }
                val ts = data.formatSyncTime(data.prayerUpdatedAt ?: data.lastUpdatedAt)
                Text(
                    src + (ts?.let { " · $it" } ?: ""),
                    style = style(10, p.muted),
                    maxLines = 1
                )
            }
        }
    }
}

/* ---------------- Widget 3: monthly calendar ---------------- */

class MonthWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val theme = paletteFor(context)
        provideContent { MonthContent(context, data, theme) }
    }
}

class MonthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = MonthWidget()
}

@Composable
private fun MonthContent(context: Context, data: Snapshot?, theme: ResolvedWidgetTheme) {
    Shell(context, "calendar", theme = theme) { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val compact = LocalSize.current.width < 200.dp
        Column(GlanceModifier.fillMaxSize()) {
            Text(
                "${data.monthName()} ${data.monthYear}",
                style = style(if (compact) 13 else 16, p.primary, true),
                maxLines = 1
            )
            Spacer(GlanceModifier.height(4.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                (when {
                    compact && data.en -> listOf("M", "T", "W", "T", "F", "S", "S")
                    compact -> listOf("I", "S", "R", "K", "J", "S", "A")
                    data.en -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                    else -> listOf("Isn", "Sel", "Rab", "Kha", "Jum", "Sab", "Ahd")
                }).forEach { d ->
                    Text(
                        d,
                        GlanceModifier.defaultWeight(),
                        style = style(if (compact) 9 else 10, p.muted, true, TextAlign.Center),
                        maxLines = 1
                    )
                }
            }
            data.monthDays.chunked(7).filter { week -> week.any { it.inMonth } }.forEach { week ->
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    week.forEach { day ->
                        val cellMod = GlanceModifier.defaultWeight().fillMaxHeight()
                            .then(
                                if (day.isToday) {
                                    val todayBmp = WidgetThemeDrawables.renderPillBitmap(
                                        fillColorInt = p.todayBgInt,
                                        borderColorInt = 0,
                                        radiusPx = 20f
                                    )
                                    GlanceModifier.background(ImageProvider(todayBmp))
                                } else {
                                    GlanceModifier
                                }
                            )
                            .cornerRadius(9.dp)
                        Column(
                            cellMod,
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${day.day}",
                                style = style(
                                    if (compact) 10 else 12,
                                    when {
                                        day.isToday -> p.todayText
                                        day.inMonth -> p.primary
                                        else -> p.muted
                                    },
                                    day.isToday,
                                    TextAlign.Center
                                )
                            )
                            val marker = day.markers.firstOrNull()
                            Text(
                                if (marker != null) "●" else " ",
                                style = style(
                                    7,
                                    marker?.let { KMColors.category(it) } ?: Color.Transparent,
                                    false,
                                    TextAlign.Center
                                )
                            )
                        }
                    }
                }
            }
            if (!compact && LocalSize.current.height >= 210.dp) {
                val holidayCount = data.monthDays.count {
                    it.inMonth && (it.markers.contains("federal") || it.markers.contains("state"))
                }
                val summary = if (data.en) {
                    "● Public/State holidays this month: $holidayCount"
                } else {
                    "● Cuti umum/negeri bulan ini: $holidayCount"
                }
                Spacer(GlanceModifier.height(2.dp))
                Text(summary, style = style(10, p.muted), maxLines = 1)
            }
        }
    }
}

/* ---------------- Widget 4: upcoming holiday ---------------- */

class HolidayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val theme = paletteFor(context)
        provideContent { HolidayContent(context, data, theme) }
    }
}

class HolidayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = HolidayWidget()
}

@Composable
private fun HolidayContent(context: Context, data: Snapshot?, theme: ResolvedWidgetTheme) {
    Shell(context, "holidays", theme = theme) { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val next = data.holidays.firstOrNull()
        Column(GlanceModifier.fillMaxSize()) {
            Text(
                if (data.en) "NEXT HOLIDAY" else "CUTI SETERUSNYA",
                style = style(10, p.muted, true)
            )
            if (next == null) {
                Text(
                    if (data.en) "No upcoming holiday data."
                    else "Tiada data cuti akan datang.",
                    style = style(13, p.primary, true)
                )
            } else {
                val compact = LocalSize.current.width < 200.dp || LocalSize.current.height < 160.dp
                Text(next.title, style = style(if (compact) 13 else 17, p.primary, true), maxLines = 2)
                Text(
                    "${if (data.en) next.weekdayEn else next.weekdayMs}, ${next.date}",
                    style = style(if (compact) 10 else 12, p.muted),
                    maxLines = 1
                )
                Text(
                    when {
                        next.daysUntil == 0 -> if (data.en) "Today" else "Hari ini"
                        next.daysUntil == 1 -> if (data.en) "Tomorrow" else "Esok"
                        else -> if (data.en) "in ${next.daysUntil} days" else "lagi ${next.daysUntil} hari"
                    },
                    style = style(if (compact) 16 else 20, p.accent, true)
                )
                Text(
                    if (next.scope == "federal") {
                        if (data.en) "All states" else "Semua negeri"
                    } else data.stateName,
                    style = style(if (compact) 10 else 11, p.muted),
                    maxLines = 1
                )
                if (LocalSize.current.height >= 170.dp) {
                    data.holidays.drop(1).take(2).forEach { h ->
                        Spacer(GlanceModifier.height(8.dp))
                        Text(h.title, style = style(13, p.primary, true), maxLines = 1)
                        Text(
                            "${h.date} · " + when {
                                h.daysUntil == 0 -> if (data.en) "today" else "hari ini"
                                h.daysUntil == 1 -> if (data.en) "tomorrow" else "esok"
                                else -> if (data.en) "in ${h.daysUntil} days" else "lagi ${h.daysUntil} hari"
                            },
                            style = style(11, p.muted),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/* ---------------- Widget 5: day planner (direct AppWidgetProvider + RemoteViews) ---------------- */

private fun plannerCatColorInt(cat: String): Int = when (cat) {
    "work" -> AndroidColor.parseColor("#3B82F6")
    "ibadah" -> AndroidColor.parseColor("#10B981")
    else -> AndroidColor.parseColor("#A855F7")
}

private val SHORT_MONTHS_MS = listOf("Jan", "Feb", "Mac", "Apr", "Mei", "Jun", "Jul", "Ogo", "Sep", "Okt", "Nov", "Dis")
private val SHORT_MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

private fun plannerShortDate(iso: String, en: Boolean): String {
    val d = try { LocalDate.parse(iso) } catch (_: Exception) { LocalDate.now(MYT) }
    val dow = when (d.dayOfWeek) {
        DayOfWeek.MONDAY -> if (en) "Mon" else "Isn"
        DayOfWeek.TUESDAY -> if (en) "Tue" else "Sel"
        DayOfWeek.WEDNESDAY -> if (en) "Wed" else "Rab"
        DayOfWeek.THURSDAY -> if (en) "Thu" else "Kha"
        DayOfWeek.FRIDAY -> if (en) "Fri" else "Jum"
        DayOfWeek.SATURDAY -> if (en) "Sat" else "Sab"
        DayOfWeek.SUNDAY -> if (en) "Sun" else "Ahd"
    }
    val mon = (if (en) SHORT_MONTHS_EN else SHORT_MONTHS_MS).getOrElse(d.monthValue - 1) { "" }
    return "$dow, ${d.dayOfMonth} $mon"
}

/**
 * Direct, synchronous, zero-WorkManager renderer for ALL installed Planner widget IDs.
 * Every call reads the latest snapshot fresh from PlannerSnapshotStore (falling back
 * to WidgetRepository only if PlannerSnapshotStore has not yet been populated) and
 * immediately pushes RemoteViews via AppWidgetManager.updateAppWidget().
 */
object PlannerWidgetRenderer {
    const val ACTION_TOGGLE_TASK = "my.kalendarmalaysia.app.ACTION_PLANNER_TOGGLE_TASK"
    const val EXTRA_TASK_ID = "task_id"
    const val EXTRA_ORIGIN_ISO = "origin_iso"
    const val EXTRA_IS_REPEAT = "is_repeat"
    const val EXTRA_ISO = "iso"
    const val EXTRA_NEXT_DONE = "next_done"

    private fun readLatestFreshState(context: Context, todayIso: String): PlannerWidgetState? {
        PlannerSnapshotStore.readFresh(context, todayIso)?.let { return it }
        // Fallback when upgrading from an older install before first Planner write.
        val snap = try { runBlocking { WidgetRepository.read(context) } } catch (_: Exception) { null }
            ?: return null
        return PlannerWidgetState(
            language = snap.language,
            planner = snap.resolveTodayPlanner(todayIso),
            snapshotVersion = snap.snapshotVersion,
            updatedAtMs = snap.updatedAtMs
        )
    }

    /** Updates every installed Planner widget ID across all sizes and modes. */
    fun updateAll(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PlannerWidgetReceiver::class.java))
        if (ids.isEmpty()) return
        updateIds(appCtx, ids, mgr)
    }

    /** Updates the specified Planner widget IDs immediately using the freshest committed snapshot. */
    fun updateIds(
        context: Context,
        appWidgetIds: IntArray,
        appWidgetManager: AppWidgetManager = AppWidgetManager.getInstance(context.applicationContext)
    ) {
        if (appWidgetIds.isEmpty()) return
        val appCtx = context.applicationContext
        val todayIso = LocalDate.now(MYT).toString()
        val freshState = readLatestFreshState(appCtx, todayIso)
        val theme = WidgetThemeResolver.resolveForPlanner(appCtx)

        for (appWidgetId in appWidgetIds) {
            val options = try { appWidgetManager.getAppWidgetOptions(appWidgetId) } catch (_: Exception) { null }
            val views = buildRemoteViews(appCtx, appWidgetId, options, freshState, theme, todayIso)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun resolveWidgetSizeDp(context: Context, options: Bundle?): Pair<Float, Float> {
        val orientation = context.resources.configuration.orientation
        val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val maxW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        val width = if (orientation == Configuration.ORIENTATION_LANDSCAPE && maxW > 0) maxW.toFloat()
            else if (minW > 0) minW.toFloat() else 220f
        val height = if (orientation == Configuration.ORIENTATION_PORTRAIT && maxH > 0) maxH.toFloat()
            else if (minH > 0) minH.toFloat() else 140f
        return width.coerceAtLeast(110f) to height.coerceAtLeast(110f)
    }

    private fun openPlannerPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
        val intent = deepLink(context, "planner", "tab=checklist&date=today")
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getActivity(context, 40000 + appWidgetId, intent, flags)
    }

    private fun toggleTaskPendingIntent(
        context: Context,
        appWidgetId: Int,
        rowIndex: Int,
        iso: String,
        task: PlannerTask
    ): PendingIntent {
        val intent = Intent(context, PlannerWidgetReceiver::class.java).apply {
            action = ACTION_TOGGLE_TASK
            data = Uri.parse("kalendar-planner-toggle://$appWidgetId/$rowIndex/${Uri.encode(iso)}/${Uri.encode(task.id)}")
            putExtra(EXTRA_TASK_ID, task.id)
            putExtra(EXTRA_ORIGIN_ISO, task.originIso.ifBlank { iso })
            putExtra(EXTRA_IS_REPEAT, task.isRepeatInstance)
            putExtra(EXTRA_ISO, iso)
            putExtra(EXTRA_NEXT_DONE, !task.done)
        }
        val reqCode = ((appWidgetId * 31) + rowIndex + task.id.hashCode()) and 0x7FFFFFFF
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getBroadcast(context, reqCode, intent, flags)
    }

    private fun buildRemoteViews(
        context: Context,
        appWidgetId: Int,
        options: Bundle?,
        freshState: PlannerWidgetState?,
        theme: ResolvedWidgetTheme,
        todayIso: String
    ): RemoteViews {
        val (wDp, hDp) = resolveWidgetSizeDp(context, options)
        val compact = wDp < 200f || hDp < 160f
        val wide = wDp >= 215f
        val radiusDp = if (compact) 22f else 26f
        val padPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            if (compact) 10f else 14f,
            context.resources.displayMetrics
        ).toInt()
        val rowPadV = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            if (compact) 2f else 3f,
            context.resources.displayMetrics
        ).toInt()

        val views = RemoteViews(context.packageName, R.layout.widget_planner)
        val bgBmp = WidgetThemeDrawables.renderPlannerCardBitmap(
            theme = theme,
            widthDp = wDp,
            heightDp = hDp,
            radiusDp = radiusDp
        )
        views.setImageViewBitmap(R.id.planner_bg, bgBmp)
        views.setViewPadding(R.id.planner_content, padPx, padPx, padPx, padPx)

        val openPi = openPlannerPendingIntent(context, appWidgetId)
        views.setOnClickPendingIntent(R.id.planner_root, openPi)
        views.setOnClickPendingIntent(R.id.planner_content, openPi)
        views.setOnClickPendingIntent(R.id.planner_header, openPi)

        if (freshState == null) {
            views.setViewVisibility(R.id.planner_header_wide, View.GONE)
            views.setViewVisibility(R.id.planner_header_compact, View.VISIBLE)
            views.setTextViewText(R.id.planner_title_compact, "KALENDAR MALAYSIA")
            views.setTextColor(R.id.planner_title_compact, theme.accentTextInt)
            views.setTextViewText(R.id.planner_date_compact, "")
            views.setViewVisibility(R.id.planner_count, View.GONE)
            views.setViewVisibility(R.id.planner_progress_bar, View.GONE)
            views.setViewVisibility(R.id.planner_rows, View.GONE)
            views.setViewVisibility(R.id.planner_empty, View.VISIBLE)
            views.setTextViewText(R.id.planner_empty, "Buka aplikasi sekali untuk muatkan data widget.")
            views.setTextColor(R.id.planner_empty, theme.mutedTextInt)
            return views
        }

        val en = freshState.language == "en"
        val pl = freshState.planner
        val isDark = theme.isDarkBackground
        val doneTextInt = if (isDark) 0x88FFFFFF.toInt() else 0x800F172A.toInt()
        val highRedInt = AndroidColor.parseColor(if (isDark) "#F87171" else "#DC2626")

        val titleStr = if (en) "Today's Planner" else "Planner Hari Ini"
        val dateLabel = plannerShortDate(todayIso, en)

        if (wide) {
            views.setViewVisibility(R.id.planner_header_wide, View.VISIBLE)
            views.setViewVisibility(R.id.planner_header_compact, View.GONE)
            views.setTextViewText(R.id.planner_title_wide, titleStr)
            views.setTextColor(R.id.planner_title_wide, theme.primaryTextInt)
            views.setTextViewTextSize(R.id.planner_title_wide, TypedValue.COMPLEX_UNIT_SP, if (compact) 12f else 13f)
            views.setTextViewText(R.id.planner_date_wide, "· $dateLabel")
            views.setTextColor(R.id.planner_date_wide, theme.mutedTextInt)
            views.setTextViewTextSize(R.id.planner_date_wide, TypedValue.COMPLEX_UNIT_SP, if (compact) 10f else 11f)
        } else {
            views.setViewVisibility(R.id.planner_header_wide, View.GONE)
            views.setViewVisibility(R.id.planner_header_compact, View.VISIBLE)
            views.setTextViewText(R.id.planner_title_compact, titleStr)
            views.setTextColor(R.id.planner_title_compact, theme.primaryTextInt)
            views.setTextViewText(R.id.planner_date_compact, dateLabel)
            views.setTextColor(R.id.planner_date_compact, theme.mutedTextInt)
        }

        if (pl.total > 0) {
            views.setViewVisibility(R.id.planner_count, View.VISIBLE)
            views.setTextViewText(R.id.planner_count, "${pl.completed}/${pl.total}")
            views.setTextColor(R.id.planner_count, theme.accentTextInt)
            views.setTextViewTextSize(R.id.planner_count, TypedValue.COMPLEX_UNIT_SP, if (compact) 12f else 13f)
        } else {
            views.setViewVisibility(R.id.planner_count, View.GONE)
        }

        val ratio = if (pl.total > 0) pl.completed.toFloat() / pl.total.toFloat() else 0f
        views.setViewVisibility(R.id.planner_progress_bar, View.VISIBLE)
        views.setImageViewBitmap(
            R.id.planner_progress_bar,
            WidgetThemeDrawables.renderProgressBarBitmap(ratio, isDark)
        )

        views.removeAllViews(R.id.planner_rows)
        if (pl.tasks.isEmpty()) {
            views.setViewVisibility(R.id.planner_rows, View.GONE)
            views.setViewVisibility(R.id.planner_empty, View.VISIBLE)
            views.setTextViewText(
                R.id.planner_empty,
                if (en) "No tasks for today" else "Tiada tugasan hari ini"
            )
            views.setTextColor(R.id.planner_empty, theme.mutedTextInt)
            views.setTextViewTextSize(R.id.planner_empty, TypedValue.COMPLEX_UNIT_SP, if (compact) 11f else 12f)
            return views
        }

        views.setViewVisibility(R.id.planner_empty, View.GONE)
        views.setViewVisibility(R.id.planner_rows, View.VISIBLE)

        val doneTickBmp = WidgetThemeDrawables.renderTickCircleBitmap(done = true, isDarkBg = isDark)
        val openTickBmp = WidgetThemeDrawables.renderTickCircleBitmap(done = false, isDarkBg = isDark)
        val workDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("work"))
        val personalDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("personal"))
        val ibadahDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("ibadah"))
        val highDotBmp = WidgetThemeDrawables.renderDotBitmap(highRedInt)

        val headerHeightDp = if (wide) 22f else 34f
        val chromeDp = (if (compact) 20f else 28f) + headerHeightDp + 16f
        val rowDp = if (compact) 24f else 27f
        val maxRows = (((hDp - chromeDp) / rowDp).toInt()).coerceIn(2, 12)

        val allTasks = pl.tasks
        val hasOverflow = allTasks.size > maxRows
        val itemLimit = if (hasOverflow) (maxRows - 1).coerceAtLeast(1) else allTasks.size
        val visibleTasks = allTasks.take(itemLimit)
        val hiddenTasks = allTasks.drop(itemLimit)
        val hiddenPending = hiddenTasks.count { !it.done }
        val hiddenDone = hiddenTasks.count { it.done }

        visibleTasks.forEachIndexed { idx, tk ->
            val row = RemoteViews(context.packageName, R.layout.widget_planner_row)
            row.setViewPadding(R.id.planner_row_root, 0, rowPadV, 0, rowPadV)
            row.setImageViewBitmap(R.id.planner_row_check_img, if (tk.done) doneTickBmp else openTickBmp)
            row.setOnClickPendingIntent(
                R.id.planner_row_check_wrap,
                toggleTaskPendingIntent(context, appWidgetId, idx, pl.date, tk)
            )
            row.setOnClickPendingIntent(R.id.planner_row_body, openPi)

            val dotBmp = when (tk.category) {
                "work" -> workDotBmp
                "ibadah" -> ibadahDotBmp
                else -> personalDotBmp
            }
            row.setImageViewBitmap(R.id.planner_row_cat_dot, dotBmp)

            val displayTitle: CharSequence = if (tk.done) {
                SpannableString(tk.title).apply {
                    setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else {
                tk.title
            }
            row.setTextViewText(R.id.planner_row_title, displayTitle)
            row.setTextColor(R.id.planner_row_title, if (tk.done) doneTextInt else theme.primaryTextInt)
            row.setTextViewTextSize(R.id.planner_row_title, TypedValue.COMPLEX_UNIT_SP, if (compact) 11f else 12f)

            if (tk.priority == "high") {
                if (wDp >= 245f) {
                    row.setViewVisibility(R.id.planner_row_pri_text, View.VISIBLE)
                    row.setViewVisibility(R.id.planner_row_pri_dot, View.GONE)
                    row.setTextViewText(R.id.planner_row_pri_text, if (en) "High" else "Tinggi")
                    row.setTextColor(R.id.planner_row_pri_text, highRedInt)
                } else {
                    row.setViewVisibility(R.id.planner_row_pri_text, View.GONE)
                    row.setViewVisibility(R.id.planner_row_pri_dot, View.VISIBLE)
                    row.setImageViewBitmap(R.id.planner_row_pri_dot, highDotBmp)
                }
            } else {
                row.setViewVisibility(R.id.planner_row_pri_text, View.GONE)
                row.setViewVisibility(R.id.planner_row_pri_dot, View.GONE)
            }

            if (tk.time.isNotBlank()) {
                row.setViewVisibility(R.id.planner_row_time, View.VISIBLE)
                row.setTextViewText(R.id.planner_row_time, tk.time)
                row.setTextColor(R.id.planner_row_time, if (tk.done) doneTextInt else theme.mutedTextInt)
            } else {
                row.setViewVisibility(R.id.planner_row_time, View.GONE)
            }

            views.addView(R.id.planner_rows, row)
        }

        if (hasOverflow) {
            val overflowText = when {
                hiddenPending > 0 && hiddenDone > 0 ->
                    if (en) "+$hiddenPending more · +$hiddenDone done"
                    else "+$hiddenPending lagi · +$hiddenDone selesai"
                hiddenDone > 0 ->
                    if (en) "+$hiddenDone done" else "+$hiddenDone selesai"
                else ->
                    if (en) "+$hiddenPending more" else "+$hiddenPending lagi"
            }
            val overflowRow = RemoteViews(context.packageName, R.layout.widget_planner_overflow)
            overflowRow.setTextViewText(R.id.planner_overflow_text, overflowText)
            overflowRow.setTextColor(R.id.planner_overflow_text, theme.mutedTextInt)
            overflowRow.setOnClickPendingIntent(R.id.planner_overflow_text, openPi)
            views.addView(R.id.planner_rows, overflowRow)
        }

        return views
    }
}

class PlannerWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // Always read the latest committed snapshot fresh from disk; no static cache.
        PlannerWidgetRenderer.updateIds(context, appWidgetIds, appWidgetManager)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        PlannerWidgetRenderer.updateIds(context, intArrayOf(appWidgetId), appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PlannerWidgetRenderer.ACTION_TOGGLE_TASK) {
            val taskId = intent.getStringExtra(PlannerWidgetRenderer.EXTRA_TASK_ID) ?: return
            val iso = intent.getStringExtra(PlannerWidgetRenderer.EXTRA_ISO) ?: LocalDate.now(MYT).toString()
            val originIso = intent.getStringExtra(PlannerWidgetRenderer.EXTRA_ORIGIN_ISO) ?: iso
            val isRepeat = intent.getBooleanExtra(PlannerWidgetRenderer.EXTRA_IS_REPEAT, false)
            val nextDone = intent.getBooleanExtra(PlannerWidgetRenderer.EXTRA_NEXT_DONE, true)

            val appCtx = context.applicationContext
            val fallbackRaw = if (PlannerSnapshotStore.readRaw(appCtx) == null) {
                try { runBlocking { WidgetRepository.readRaw(appCtx) } } catch (_: Exception) { null }
            } else null

            val updatedCompact = PlannerSnapshotStore.toggleTaskAndCommit(
                appCtx, iso, taskId, originIso, isRepeat, nextDone, fallbackRaw
            )
            if (updatedCompact != null) {
                // Immediately push updated RemoteViews to ALL Planner widget IDs.
                PlannerWidgetRenderer.updateAll(appCtx)
                KalendarWidgetPlugin.notifyPlannerWidgetChanged()
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        WidgetRepository.mergePlannerOnly(appCtx, updatedCompact)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }
        super.onReceive(context, intent)
    }
}

