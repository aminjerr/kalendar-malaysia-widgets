package my.kalendarmalaysia.app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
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
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import my.kalendarmalaysia.app.R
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

private data class WidgetPalette(
    val isDark: Boolean,
    val bgRes: Int,
    val primary: Color,
    val accent: Color,
    val muted: Color,
    val todayBgRes: Int,
    val prayerHighlightRes: Int
)

private fun paletteFor(context: Context, isDark: Boolean, prayer: Boolean): WidgetPalette {
    return if (prayer) {
        if (isDark) {
            WidgetPalette(
                isDark = true,
                bgRes = R.drawable.widget_bg_green,
                primary = KMColors.White,
                accent = KMColors.Gold,
                muted = Color(0xFFDFF7E9),
                todayBgRes = R.drawable.widget_glass_today_dark,
                prayerHighlightRes = R.drawable.widget_glass_pill_dark
            )
        } else {
            WidgetPalette(
                isDark = false,
                bgRes = R.drawable.widget_bg_green_light,
                primary = Color(0xFF062618),
                accent = Color(0xFF0A5C35),
                muted = Color(0xFF1A4B33),
                todayBgRes = R.drawable.widget_glass_today_light,
                prayerHighlightRes = R.drawable.widget_glass_pill_light
            )
        }
    } else {
        if (isDark) {
            WidgetPalette(
                isDark = true,
                bgRes = R.drawable.widget_bg_navy,
                primary = KMColors.White,
                accent = KMColors.Gold,
                muted = Color(0xFFE5EEFF),
                todayBgRes = R.drawable.widget_glass_today_dark,
                prayerHighlightRes = R.drawable.widget_glass_pill_dark
            )
        } else {
            WidgetPalette(
                isDark = false,
                bgRes = R.drawable.widget_bg_light,
                primary = Color(0xFF081736),
                accent = Color(0xFF8C5200),
                muted = Color(0xFF284068),
                todayBgRes = R.drawable.widget_glass_today_light,
                prayerHighlightRes = R.drawable.widget_glass_pill_light
            )
        }
    }
}

private val MONTHS_MS = listOf(
    "Januari", "Februari", "Mac", "April", "Mei", "Jun",
    "Julai", "Ogos", "September", "Oktober", "November", "Disember"
)
private val MONTHS_EN = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)

private fun deepLink(context: Context, view: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("kalendar://$view"))
        .setPackage(context.packageName)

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
    prayer: Boolean,
    isDark: Boolean,
    content: @Composable (WidgetPalette) -> Unit
) {
    val palette = paletteFor(context, isDark, prayer)
    val compact = LocalSize.current.width < 200.dp || LocalSize.current.height < 160.dp
    Box(
        GlanceModifier.fillMaxSize()
            .background(ImageProvider(palette.bgRes))
            .cornerRadius(if (compact) 22.dp else 26.dp)
            .clickable(actionStartActivity(deepLink(context, view)))
            .padding(if (compact) 10.dp else 14.dp)
    ) { content(palette) }
}

@Composable
private fun EmptyState(en: Boolean, palette: WidgetPalette) {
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
        val isDark = GlassModeStore.resolveIsDark(context)
        provideContent { DailyContent(context, data, isDark) }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DailyWidget()
}

@Composable
private fun DailyContent(context: Context, data: Snapshot?, isDark: Boolean) {
    Shell(context, "home", prayer = false, isDark = isDark) { p ->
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
        val isDark = GlassModeStore.resolveIsDark(context)
        provideContent { PrayerContent(context, data, isDark) }
    }
}

class PrayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PrayerWidget()
}

@Composable
private fun PrayerContent(context: Context, data: Snapshot?, isDark: Boolean) {
    Shell(context, "prayer", prayer = true, isDark = isDark) { p ->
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
                                            GlanceModifier.background(ImageProvider(p.prayerHighlightRes))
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
        val isDark = GlassModeStore.resolveIsDark(context)
        provideContent { MonthContent(context, data, isDark) }
    }
}

class MonthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = MonthWidget()
}

@Composable
private fun MonthContent(context: Context, data: Snapshot?, isDark: Boolean) {
    Shell(context, "calendar", prayer = false, isDark = isDark) { p ->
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
                                    GlanceModifier.background(ImageProvider(p.todayBgRes))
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
                                        day.isToday -> KMColors.White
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
        val isDark = GlassModeStore.resolveIsDark(context)
        provideContent { HolidayContent(context, data, isDark) }
    }
}

class HolidayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = HolidayWidget()
}

@Composable
private fun HolidayContent(context: Context, data: Snapshot?, isDark: Boolean) {
    Shell(context, "holidays", prayer = false, isDark = isDark) { p ->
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

class PlannerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        val isDark = GlassModeStore.resolveIsDark(context)
        provideContent { PlannerContent(context, data, isDark) }
    }
}

class PlannerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PlannerWidget()
}

private fun plannerCatColor(cat: String): Color = when (cat) {
    "work" -> Color(0xFF4DA3FF)
    "ibadah" -> Color(0xFF2ECC71)
    else -> Color(0xFFB388FF)
}

@Composable
private fun PlannerContent(context: Context, data: Snapshot?, isDark: Boolean) {
    Shell(context, "planner", prayer = false, isDark = isDark) { p ->
        if (data == null) {
            EmptyState(false, p)
            return@Shell
        }
        val pl = data.planner
        val compact = LocalSize.current.width < 200.dp || LocalSize.current.height < 160.dp
        val maxTasks = when {
            LocalSize.current.height >= 240.dp -> 5
            LocalSize.current.height >= 170.dp -> 3
            else -> 2
        }
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (data.en) "DAY PLANNER" else "PERANCANG HARIAN",
                    GlanceModifier.defaultWeight(),
                    style = style(10, p.muted, true),
                    maxLines = 1
                )
                if (pl != null && pl.total > 0) {
                    Text(
                        "${pl.completed}/${pl.total}",
                        style = style(11, p.accent, true)
                    )
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            if (pl == null || pl.tasks.isEmpty()) {
                Text(
                    if (data.en) "No tasks for today" else "Tiada tugas hari ini",
                    style = style(if (compact) 12 else 14, p.primary, true)
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    if (data.en) "Tap to add your checklist" else "Ketik untuk tambah senarai tugas",
                    style = style(11, p.muted)
                )
            } else {
                pl.tasks.take(maxTasks).forEach { tk ->
                    val prefix = if (tk.done) "✓" else "○"
                    val txtColor = if (tk.done) p.muted else p.primary
                    Row(
                        GlanceModifier.fillMaxWidth().padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            prefix,
                            style = style(
                                if (compact) 11 else 12,
                                if (tk.done) p.muted else plannerCatColor(tk.category),
                                true
                            )
                        )
                        Spacer(GlanceModifier.width(5.dp))
                        Text(
                            tk.title,
                            GlanceModifier.defaultWeight(),
                            style = style(if (compact) 11 else 12, txtColor, !tk.done),
                            maxLines = 1
                        )
                    }
                }
                if (!compact && LocalSize.current.height >= 220.dp && !pl.notePreview.isNullOrBlank()) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        "“${pl.notePreview}”",
                        style = style(10, p.muted),
                        maxLines = 2
                    )
                }
            }
        }
    }
}
