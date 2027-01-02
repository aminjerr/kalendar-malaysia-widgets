package my.kalendarmalaysia.app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/* ---------------- Widget 5: day planner ---------------- */

object PlannerActionKeys {
    val TASK_ID = ActionParameters.Key<String>("task_id")
    val ORIGIN_ISO = ActionParameters.Key<String>("origin_iso")
    val IS_REPEAT = ActionParameters.Key<Boolean>("is_repeat")
    val ISO = ActionParameters.Key<String>("iso")
    val NEXT_DONE = ActionParameters.Key<Boolean>("next_done")
}

class PlannerToggleTaskAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val taskId = parameters[PlannerActionKeys.TASK_ID] ?: return
        val iso = parameters[PlannerActionKeys.ISO] ?: LocalDate.now(MYT).toString()
        val originIso = parameters[PlannerActionKeys.ORIGIN_ISO] ?: iso
        val isRepeat = parameters[PlannerActionKeys.IS_REPEAT] ?: false
        val nextDone = parameters[PlannerActionKeys.NEXT_DONE] ?: true
        if (WidgetRepository.togglePlannerTask(context, iso, taskId, originIso, isRepeat, nextDone)) {
            PlannerWidget().updateAll(context.applicationContext)
            KalendarWidgetPlugin.notifyPlannerWidgetChanged()
        }
    }
}

class PlannerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val theme = WidgetThemeResolver.resolveForPlanner(context)
        provideContent { PlannerContent(context, data, theme) }
    }
}

class PlannerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PlannerWidget()
}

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

@Composable
private fun PlannerContent(context: Context, data: Snapshot?, theme: ResolvedWidgetTheme) {
    Shell(context, "planner", theme = theme, query = "tab=checklist&date=today") { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val todayIso = LocalDate.now(MYT).toString()
        val pl = data.resolveTodayPlanner(todayIso)
        val size = LocalSize.current
        val compact = size.width < 200.dp || size.height < 160.dp
        val isDark = p.isDarkBackground
        val doneTextColor = if (isDark) Color(0x88FFFFFF) else Color(0x800F172A)
        val highRedColor = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
        val highRedInt = AndroidColor.parseColor(if (isDark) "#F87171" else "#DC2626")

        val doneTickBmp = WidgetThemeDrawables.renderTickCircleBitmap(done = true, isDarkBg = isDark)
        val openTickBmp = WidgetThemeDrawables.renderTickCircleBitmap(done = false, isDarkBg = isDark)
        val workDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("work"))
        val personalDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("personal"))
        val ibadahDotBmp = WidgetThemeDrawables.renderDotBitmap(plannerCatColorInt("ibadah"))
        val highDotBmp = WidgetThemeDrawables.renderDotBitmap(highRedInt)

        val ratio = if (pl.total > 0) pl.completed.toFloat() / pl.total.toFloat() else 0f
        val barBmp = WidgetThemeDrawables.renderProgressBarBitmap(ratio, isDark)
        val dateLabel = plannerShortDate(todayIso, data.en)
        val titleStr = if (data.en) "Today's Planner" else "Planner Hari Ini"

        val hDp = size.height.value
        val wide = size.width >= 215.dp
        val headerHeightDp = if (wide) 22f else 34f
        val chromeDp = (if (compact) 20f else 28f) + headerHeightDp + 16f
        val rowDp = if (compact) 24f else 27f
        val maxRows = (((hDp - chromeDp) / rowDp).toInt()).coerceIn(2, 12)

        Column(GlanceModifier.fillMaxSize()) {
            // Header row + right completion count (tapping opens Planner Checklist today)
            Row(
                GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (wide) {
                    Row(
                        GlanceModifier.defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            titleStr,
                            style = style(if (compact) 12 else 13, p.primary, true),
                            maxLines = 1
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        Text(
                            "· $dateLabel",
                            style = style(if (compact) 10 else 11, p.muted, false),
                            maxLines = 1
                        )
                    }
                } else {
                    Column(GlanceModifier.defaultWeight()) {
                        Text(
                            titleStr,
                            style = style(11, p.primary, true),
                            maxLines = 1
                        )
                        Text(
                            dateLabel,
                            style = style(10, p.muted, false),
                            maxLines = 1
                        )
                    }
                }
                if (pl.total > 0) {
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        "${pl.completed}/${pl.total}",
                        style = style(if (compact) 12 else 13, p.accent, true),
                        maxLines = 1
                    )
                }
            }

            Spacer(GlanceModifier.height(5.dp))
            Image(
                provider = ImageProvider(barBmp),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                contentScale = ContentScale.FillBounds
            )
            Spacer(GlanceModifier.height(6.dp))

            if (pl.tasks.isEmpty()) {
                Box(
                    GlanceModifier.fillMaxWidth().defaultWeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (data.en) "No tasks for today" else "Tiada tugasan hari ini",
                        style = style(if (compact) 11 else 12, p.muted, false, TextAlign.Center),
                        maxLines = 2
                    )
                }
            } else {
                val allTasks = pl.tasks
                val hasOverflow = allTasks.size > maxRows
                val itemLimit = if (hasOverflow) (maxRows - 1).coerceAtLeast(1) else allTasks.size
                val visibleTasks = allTasks.take(itemLimit)
                val hiddenTasks = allTasks.drop(itemLimit)
                val hiddenPending = hiddenTasks.count { !it.done }
                val hiddenDone = hiddenTasks.count { it.done }

                Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    visibleTasks.forEach { tk ->
                        val dotBmp = when (tk.category) {
                            "work" -> workDotBmp
                            "ibadah" -> ibadahDotBmp
                            else -> personalDotBmp
                        }
                        Row(
                            GlanceModifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                GlanceModifier
                                    .width(24.dp)
                                    .height(22.dp)
                                    .clickable(
                                        actionRunCallback<PlannerToggleTaskAction>(
                                            actionParametersOf(
                                                PlannerActionKeys.TASK_ID to tk.id,
                                                PlannerActionKeys.ORIGIN_ISO to tk.originIso,
                                                PlannerActionKeys.IS_REPEAT to tk.isRepeatInstance,
                                                PlannerActionKeys.ISO to pl.date,
                                                PlannerActionKeys.NEXT_DONE to !tk.done
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Image(
                                    provider = ImageProvider(if (tk.done) doneTickBmp else openTickBmp),
                                    contentDescription = null,
                                    modifier = GlanceModifier.width(16.dp).height(16.dp)
                                )
                            }

                            Row(
                                GlanceModifier
                                    .defaultWeight()
                                    .clickable(actionStartActivity(deepLink(context, "planner", "tab=checklist&date=today"))),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    provider = ImageProvider(dotBmp),
                                    contentDescription = null,
                                    modifier = GlanceModifier.width(6.dp).height(6.dp)
                                )
                                Spacer(GlanceModifier.width(6.dp))
                                Text(
                                    tk.title,
                                    GlanceModifier.defaultWeight(),
                                    style = TextStyle(
                                        fontSize = (if (compact) 11 else 12).sp,
                                        color = ColorProvider(if (tk.done) doneTextColor else p.primary),
                                        fontWeight = if (tk.done) FontWeight.Normal else FontWeight.Medium,
                                        textDecoration = if (tk.done) TextDecoration.LineThrough else null
                                    ),
                                    maxLines = 1
                                )
                                if (tk.priority == "high") {
                                    Spacer(GlanceModifier.width(5.dp))
                                    if (size.width >= 245.dp) {
                                        Text(
                                            if (data.en) "High" else "Tinggi",
                                            style = style(9, highRedColor, true),
                                            maxLines = 1
                                        )
                                    } else {
                                        Image(
                                            provider = ImageProvider(highDotBmp),
                                            contentDescription = null,
                                            modifier = GlanceModifier.width(6.dp).height(6.dp)
                                        )
                                    }
                                }
                                if (tk.time.isNotBlank()) {
                                    Spacer(GlanceModifier.width(5.dp))
                                    Text(
                                        tk.time,
                                        style = style(10, if (tk.done) doneTextColor else p.muted, false),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    if (hasOverflow) {
                        val overflowText = when {
                            hiddenPending > 0 && hiddenDone > 0 ->
                                if (data.en) "+$hiddenPending more · +$hiddenDone done"
                                else "+$hiddenPending lagi · +$hiddenDone selesai"
                            hiddenDone > 0 ->
                                if (data.en) "+$hiddenDone done" else "+$hiddenDone selesai"
                            else ->
                                if (data.en) "+$hiddenPending more" else "+$hiddenPending lagi"
                        }
                        Text(
                            overflowText,
                            GlanceModifier.padding(start = 24.dp, top = 2.dp),
                            style = style(10, p.muted, true),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
