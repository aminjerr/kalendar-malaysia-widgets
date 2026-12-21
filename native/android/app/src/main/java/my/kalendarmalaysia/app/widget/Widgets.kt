package my.kalendarmalaysia.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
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
    val Muted = Color(0xFFC9D8F7)
    val GreenMuted = Color(0xFFBFE8CF)
    val White = Color.White
    fun category(cat: String): Color = when (cat) {
        "federal" -> Color(0xFFFF5A5A)
        "state" -> Color(0xFFFF9F2E)
        "school" -> Color(0xFFFFC94D)
        "islamic" -> Color(0xFF2ECC71)
        "cultural" -> Color(0xFFB388FF)
        else -> Color(0xFF4DA3FF) // personal
    }
}

private val MONTHS_MS = listOf("Januari","Februari","Mac","April","Mei","Jun",
    "Julai","Ogos","September","Oktober","November","Disember")
private val MONTHS_EN = listOf("January","February","March","April","May",
    "June","July","August","September","October","November","December")

private fun deepLink(context: Context, view: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("kalendar://$view"))
        .setPackage(context.packageName)

private fun style(size: Int, color: Color = KMColors.White,
                  bold: Boolean = false,
                  align: TextAlign = TextAlign.Start) = TextStyle(
    fontSize = size.sp, color = ColorProvider(color),
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    textAlign = align
)

@Composable
private fun Shell(context: Context, view: String, prayer: Boolean,
                  content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize()
            .background(ImageProvider(
                if (prayer) R.drawable.widget_bg_green
                else R.drawable.widget_bg_navy))
            .cornerRadius(24.dp)
            .clickable(actionStartActivity(deepLink(context, view)))
            .padding(14.dp)
    ) { content() }
}

@Composable
private fun EmptyState(en: Boolean) {
    Column(GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically) {
        Text("KALENDAR MALAYSIA", style = style(13, KMColors.Gold, true))
        Spacer(GlanceModifier.height(4.dp))
        Text(if (en) "Open the app once to load widget data."
             else "Buka aplikasi sekali untuk muatkan data widget.",
            style = style(12, KMColors.Muted))
    }
}

/* ---------------- Widget 1: daily calendar ---------------- */

class DailyWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(120.dp, 120.dp), DpSize(250.dp, 120.dp), DpSize(250.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        provideContent { DailyContent(context, data) }
    }
}
class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DailyWidget()
}

@Composable
private fun DailyContent(context: Context, data: Snapshot?) {
    Shell(context, "home", prayer = false) {
        if (data == null) { EmptyState(false); return@Shell }
        val date = try { LocalDate.parse(data.todayDate) } catch (e: Exception) { null }
        val monthName = date?.let {
            (if (data.en) MONTHS_EN else MONTHS_MS)[it.monthValue - 1]
        } ?: ""
        val compact = LocalSize.current.width < 200.dp
        Column(GlanceModifier.fillMaxSize()) {
            Text(data.weekday().uppercase(), style = style(11, KMColors.Muted, true))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${date?.dayOfMonth ?: ""}", style = style(if (compact) 36 else 44, KMColors.White, true))
                Spacer(GlanceModifier.width(8.dp))
                Column {
                    Text("$monthName ${date?.year ?: ""}",
                        style = style(if (compact) 13 else 15, KMColors.White, true),
                        maxLines = 1)
                    Text(data.hijriLabel(),
                        style = style(if (compact) 11 else 13, KMColors.Gold, true),
                        maxLines = 1)
                }
            }
            val badge = when {
                data.isPublicHoliday ->
                    if (data.en) "Public holiday" else "Cuti umum"
                data.isStateHoliday ->
                    if (data.en) "State holiday" else "Cuti negeri"
                data.isSchoolBreak ->
                    if (data.en) "School break" else "Cuti sekolah"
                else -> null
            }
            if (badge != null) {
                Spacer(GlanceModifier.height(4.dp))
                Text("● $badge", style = style(12, KMColors.Gold, true))
            }
            if (LocalSize.current.height >= 200.dp) {
                Spacer(GlanceModifier.height(6.dp))
                data.todayEvents.take(3).forEach { (title, cat) ->
                    Text("● $title", style = style(12,
                        KMColors.category(cat)), maxLines = 1)
                }
                if (data.todayEvents.isEmpty()) {
                    Text(if (data.en) "No events today"
                         else "Tiada acara hari ini",
                        style = style(12, KMColors.Muted))
                }
            } else {
                data.todayEvents.firstOrNull()?.let { (title, cat) ->
                    Text("● ${if (compact) title.substringBefore(" (") else title}",
                        style = style(if (compact) 11 else 12,
                            KMColors.category(cat)), maxLines = 1)
                }
            }
        }
    }
}

/* ---------------- Widget 2: prayer times ---------------- */

class PrayerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(120.dp, 120.dp), DpSize(250.dp, 120.dp),
        DpSize(250.dp, 250.dp), DpSize(340.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        provideContent { PrayerContent(context, data) }
    }
}
class PrayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PrayerWidget()
}

@Composable
private fun PrayerContent(context: Context, data: Snapshot?) {
    Shell(context, "prayer", prayer = true) {
        if (data == null) { EmptyState(false); return@Shell }
        val (_, next) = PrayerCalc.nextPrayer(data.prayerDays)
        val big = LocalSize.current.height >= 190.dp &&
            LocalSize.current.width >= 200.dp
        Column(GlanceModifier.fillMaxSize()) {
            Text("${data.zoneName} · ${data.zoneCode}",
                style = style(if (big) 12 else 11, KMColors.GreenMuted, true),
                maxLines = 1)
            if (big) {
                Text(data.hijriLabel(),
                    style = style(12, KMColors.Gold, true), maxLines = 1)
                Spacer(GlanceModifier.height(6.dp))
            }
            if (next == null) {
                Spacer(GlanceModifier.height(6.dp))
                Text(if (data.en) "Prayer times unavailable. Open the app to refresh."
                     else "Waktu solat tidak tersedia. Buka aplikasi untuk kemas kini.",
                    style = style(13, KMColors.White, true))
            } else {
                Text(if (data.en) "NEXT PRAYER" else "SOLAT SETERUSNYA",
                    style = style(10, KMColors.GreenMuted, true))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (data.en) next.nameEn else next.nameMs,
                        style = style(if (big) 38 else 26, KMColors.White, true),
                        maxLines = 1)
                    Spacer(GlanceModifier.width(10.dp))
                    Text(next.time,
                        style = style(if (big) 38 else 26, KMColors.Gold, true))
                }
                // Render-time remaining time; Android refresh budget is
                // respected, this does not tick every second.
                Text(PrayerCalc.countdownText(next, data.en),
                    style = style(if (big) 18 else 14, KMColors.White, true))
                if (LocalSize.current.width >= 200.dp) {
                    val today = data.prayerDays.firstOrNull {
                        it.date == LocalDate.now(MYT).toString()
                    } ?: data.prayerDays.firstOrNull()
                    if (today != null) {
                        if (big) {
                            // Big layout: full schedule in two rows,
                            // next prayer highlighted in gold.
                            Spacer(GlanceModifier.height(14.dp))
                            listOf(
                                listOf("Subuh" to today.fajr,
                                    "Syuruk" to (today.syuruk ?: "--"),
                                    "Zohor" to today.dhuhr),
                                listOf("Asar" to today.asr,
                                    "Maghrib" to today.maghrib,
                                    "Isyak" to today.isha)
                            ).forEach { row ->
                                Row(GlanceModifier.fillMaxWidth()) {
                                    row.forEach { (name, time) ->
                                        val isNext = name == next.nameMs
                                        Column(
                                            GlanceModifier.defaultWeight()
                                                .background(
                                                    if (isNext) KMColors.Gold
                                                    else Color.Transparent)
                                                .cornerRadius(12.dp)
                                                .padding(vertical = 6.dp),
                                            horizontalAlignment =
                                                Alignment.CenterHorizontally
                                        ) {
                                            Text(name, style = style(11,
                                                if (isNext) KMColors.Navy
                                                else KMColors.GreenMuted,
                                                true, TextAlign.Center),
                                                maxLines = 1)
                                            Text(time, style = style(15,
                                                if (isNext) KMColors.Navy
                                                else KMColors.White,
                                                true, TextAlign.Center))
                                        }
                                    }
                                }
                                Spacer(GlanceModifier.height(6.dp))
                            }
                        } else {
                            Spacer(GlanceModifier.height(8.dp))
                            Row(GlanceModifier.fillMaxWidth()) {
                                listOf(
                                    "Subuh" to today.fajr, "Zohor" to today.dhuhr,
                                    "Asar" to today.asr, "Maghrib" to today.maghrib,
                                    "Isyak" to today.isha
                                ).forEach { (name, time) ->
                                    Column(GlanceModifier.defaultWeight(),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(name, style = style(10,
                                            KMColors.GreenMuted, true,
                                            TextAlign.Center), maxLines = 1)
                                        Text(time, style = style(12,
                                            KMColors.White, true,
                                            TextAlign.Center))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (LocalSize.current.height >= 200.dp) {
                Spacer(GlanceModifier.height(6.dp))
                val src = when (data.prayerSource) {
                    "live" -> if (data.en) "JAKIM e-Solat" else "JAKIM e-Solat"
                    "cache" -> if (data.en) "Cached JAKIM data" else "Data JAKIM cache"
                    else -> if (data.en) "No prayer data yet" else "Belum ada data solat"
                }
                Text(src + (data.prayerUpdatedAt?.let { " · ${it.take(10)}" } ?: ""),
                    style = style(10, KMColors.GreenMuted), maxLines = 1)
            }
        }
    }
}

/* ---------------- Widget 3: monthly calendar ---------------- */

class MonthWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(120.dp, 120.dp), DpSize(180.dp, 150.dp),
        DpSize(250.dp, 180.dp), DpSize(250.dp, 250.dp), DpSize(340.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        provideContent { MonthContent(context, data) }
    }
}
class MonthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = MonthWidget()
}

@Composable
private fun MonthContent(context: Context, data: Snapshot?) {
    Shell(context, "calendar", prayer = false) {
        if (data == null) { EmptyState(false); return@Shell }
        val compact = LocalSize.current.width < 200.dp
        Column(GlanceModifier.fillMaxSize()) {
            Text("${data.monthName()} ${data.monthYear}",
                style = style(if (compact) 13 else 16, KMColors.White, true),
                maxLines = 1)
            Spacer(GlanceModifier.height(4.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                (when {
                    compact && data.en -> listOf("M","T","W","T","F","S","S")
                    compact -> listOf("I","S","R","K","J","S","A")
                    data.en -> listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun")
                    else -> listOf("Isn","Sel","Rab","Kha","Jum","Sab","Ahd")
                })
                    .forEach { d ->
                        Text(d, GlanceModifier.defaultWeight(),
                            style = style(if (compact) 9 else 10,
                                KMColors.Muted, true, TextAlign.Center),
                            maxLines = 1)
                    }
            }
            data.monthDays.chunked(7).filter { week -> week.any { it.inMonth } }.forEach { week ->
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    week.forEach { day ->
                        val bg = if (day.isToday) Color(0xFF1D6FF2)
                                 else Color.Transparent
                        Column(
                            GlanceModifier.defaultWeight().fillMaxHeight()
                                .background(bg).cornerRadius(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${day.day}", style = style(if (compact) 10 else 12,
                                if (day.inMonth) KMColors.White
                                else KMColors.Muted,
                                day.isToday, TextAlign.Center))
                            val marker = day.markers.firstOrNull()
                            Text(if (marker != null) "●" else " ",
                                style = style(7,
                                    marker?.let { KMColors.category(it) }
                                        ?: Color.Transparent,
                                    false, TextAlign.Center))
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- Widget 4: upcoming holiday ---------------- */

class HolidayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(
        DpSize(120.dp, 120.dp), DpSize(250.dp, 120.dp), DpSize(250.dp, 250.dp)))
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetRepository.read(context)
        provideContent { HolidayContent(context, data) }
    }
}
class HolidayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = HolidayWidget()
}

@Composable
private fun HolidayContent(context: Context, data: Snapshot?) {
    Shell(context, "holidays", prayer = false) {
        if (data == null) { EmptyState(false); return@Shell }
        val next = data.holidays.firstOrNull()
        Column(GlanceModifier.fillMaxSize()) {
            Text(if (data.en) "NEXT HOLIDAY" else "CUTI SETERUSNYA",
                style = style(10, KMColors.Muted, true))
            if (next == null) {
                Text(if (data.en) "No upcoming holiday data."
                     else "Tiada data cuti akan datang.",
                    style = style(13, KMColors.White, true))
            } else {
                Text(next.title, style = style(17, KMColors.White, true),
                    maxLines = 2)
                Text("${if (data.en) next.weekdayEn else next.weekdayMs}, ${next.date}",
                    style = style(12, KMColors.Muted), maxLines = 1)
                Text(when {
                        next.daysUntil == 0 ->
                            if (data.en) "Today" else "Hari ini"
                        next.daysUntil == 1 ->
                            if (data.en) "Tomorrow" else "Esok"
                        else ->
                            if (data.en) "in ${next.daysUntil} days"
                            else "lagi ${next.daysUntil} hari"
                    }, style = style(20, KMColors.Gold, true))
                Text(if (next.scope == "federal")
                        (if (data.en) "All states" else "Semua negeri")
                     else data.stateName,
                    style = style(11, KMColors.Muted), maxLines = 1)
                if (LocalSize.current.height >= 170.dp) {
                    data.holidays.drop(1).take(2).forEach { h ->
                        Spacer(GlanceModifier.height(8.dp))
                        Text(h.title, style = style(13, KMColors.White, true),
                            maxLines = 1)
                        Text("${h.date} · " + when {
                                h.daysUntil == 1 ->
                                    if (data.en) "tomorrow" else "esok"
                                else ->
                                    if (data.en) "in ${h.daysUntil} days"
                                    else "lagi ${h.daysUntil} hari"
                            }, style = style(11, KMColors.Muted), maxLines = 1)
                    }
                }
            }
        }
    }
}
