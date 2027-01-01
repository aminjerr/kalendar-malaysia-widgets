import SwiftUI
import WidgetKit

// Four home screen widgets sharing one snapshot from the App Group.
// Refresh respects the WidgetKit budget: timeline entries sit on prayer
// boundaries and midnight; the countdown uses Text(style: .relative),
// which the system updates without spending reload budget.

extension Color {
    static let kmNavy = Color(red: 0.043, green: 0.165, blue: 0.420)
    static let kmNavyDeep = Color(red: 0.027, green: 0.106, blue: 0.271)
    static let kmGreen = Color(red: 0.055, green: 0.478, blue: 0.263)
    static let kmGreenDeep = Color(red: 0.020, green: 0.239, blue: 0.133)
    static let kmGold = Color(red: 1.0, green: 0.788, blue: 0.302)
    static let kmMuted = Color(red: 0.725, green: 0.784, blue: 0.910)
    static let kmGreenMuted = Color(red: 0.749, green: 0.910, blue: 0.812)
    static func kmCategory(_ cat: String) -> Color {
        switch cat {
        case "federal": return Color(red: 1, green: 0.353, blue: 0.353)
        case "state": return Color(red: 1, green: 0.624, blue: 0.180)
        case "school": return .kmGold
        case "islamic": return Color(red: 0.180, green: 0.800, blue: 0.443)
        case "cultural": return Color(red: 0.702, green: 0.533, blue: 1)
        default: return Color(red: 0.302, green: 0.639, blue: 1)
        }
    }
}

struct KalendarEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
}

struct KalendarProvider: TimelineProvider {
    func placeholder(in context: Context) -> KalendarEntry {
        KalendarEntry(date: Date(), snapshot: WidgetStore.read())
    }
    func getSnapshot(in context: Context,
                     completion: @escaping (KalendarEntry) -> Void) {
        completion(KalendarEntry(date: Date(), snapshot: WidgetStore.read()))
    }
    func getTimeline(in context: Context,
                     completion: @escaping (Timeline<KalendarEntry>) -> Void) {
        let snap = WidgetStore.read()
        let now = Date()
        var dates = [now]
        if let snap {
            dates += PrayerCalc.boundaries(snap.prayerDays, now: now)
        }
        let entries = dates.map { KalendarEntry(date: $0, snapshot: snap) }
        completion(Timeline(entries: entries, policy: .atEnd))
    }
}

private struct EmptyView: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("KALENDAR MALAYSIA")
                .font(.caption.bold()).foregroundColor(.kmGold)
            Text("Buka aplikasi sekali untuk muatkan data widget.")
                .font(.caption).foregroundColor(.kmMuted)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
}

private func bg(_ prayer: Bool) -> LinearGradient {
    LinearGradient(colors: prayer ? [.kmGreen, .kmGreenDeep]
                                  : [.kmNavy, .kmNavyDeep],
                   startPoint: .topLeading, endPoint: .bottomTrailing)
}

/* ---------------- Widget 1: daily ---------------- */

struct DailyView: View {
    @Environment(\.widgetFamily) var family
    let entry: KalendarEntry
    var body: some View {
        Group {
            if let s = entry.snapshot {
                VStack(alignment: .leading, spacing: 2) {
                    Text((s.en ? s.today.weekdayEn : s.today.weekdayMs)
                            .uppercased())
                        .font(.caption2.bold()).foregroundColor(.kmMuted)
                    HStack(alignment: .center, spacing: 8) {
                        Text(String(s.today.date.suffix(2)).replacingOccurrences(
                                of: "^0", with: "", options: .regularExpression))
                            .font(.system(size: 44, weight: .bold))
                            .foregroundColor(.white)
                        VStack(alignment: .leading, spacing: 1) {
                            Text("\(s.en ? s.month.nameEn : s.month.nameMs) \(s.month.year)")
                                .font(.subheadline.bold()).foregroundColor(.white)
                            Text(s.en ? s.today.hijri.labelEn
                                      : s.today.hijri.labelMs)
                                .font(.subheadline.bold()).foregroundColor(.kmGold)
                        }
                    }
                    if s.today.isPublicHoliday || s.today.isStateHoliday
                        || s.today.isSchoolBreak {
                        Text("● " + (s.today.isPublicHoliday
                                ? (s.en ? "Public holiday" : "Cuti umum")
                                : s.today.isStateHoliday
                                ? (s.en ? "State holiday" : "Cuti negeri")
                                : (s.en ? "School break" : "Cuti sekolah")))
                            .font(.caption.bold()).foregroundColor(.kmGold)
                    }
                    ForEach(Array(s.today.events
                        .prefix(family == .systemLarge ? 3 : 1)
                        .enumerated()), id: \.offset) { _, e in
                        Text("● \(e.title)").font(.caption)
                            .foregroundColor(.kmCategory(e.category))
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity,
                       alignment: .topLeading)
            } else { EmptyView() }
        }
        .containerBackground(bg(false), for: .widget)
        .widgetURL(URL(string: "kalendar://home"))
    }
}

/* ---------------- Widget 2: prayer ---------------- */

struct PrayerView: View {
    @Environment(\.widgetFamily) var family
    let entry: KalendarEntry
    var body: some View {
        Group {
            if let s = entry.snapshot {
                let next = PrayerCalc.nextPrayer(s.prayerDays, now: entry.date)
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(s.location.zoneName) · \(s.location.zoneCode)")
                        .font(.caption2.bold()).foregroundColor(.kmGreenMuted)
                        .lineLimit(1)
                    if let next {
                        Text(s.en ? "NEXT PRAYER" : "SOLAT SETERUSNYA")
                            .font(.caption2.bold()).foregroundColor(.kmGreenMuted)
                        HStack(spacing: 8) {
                            Text(s.en ? next.nameEn : next.nameMs)
                                .font(.title2.bold()).foregroundColor(.white)
                                .lineLimit(1)
                            Text(next.time)
                                .font(.title2.bold()).foregroundColor(.kmGold)
                        }
                        // System-updated relative countdown; no per-second
                        // timeline entries are spent on this.
                        Text(next.date, style: .relative)
                            .font(.subheadline.bold()).foregroundColor(.white)
                        if family != .systemSmall,
                           let today = s.prayerDays.first {
                            Spacer(minLength: 4)
                            HStack {
                                ForEach([("Subuh", today.fajr),
                                         ("Zohor", today.dhuhr),
                                         ("Asar", today.asr),
                                         ("Maghrib", today.maghrib),
                                         ("Isyak", today.isha)],
                                        id: \.0) { name, time in
                                    VStack(spacing: 1) {
                                        Text(name).font(.caption2.bold())
                                            .foregroundColor(.kmGreenMuted)
                                        Text(time).font(.caption.bold())
                                            .foregroundColor(.white)
                                    }
                                    .frame(maxWidth: .infinity)
                                }
                            }
                        }
                    } else {
                        Text(s.en ? "Prayer times unavailable. Open the app to refresh."
                                  : "Waktu solat tidak tersedia. Buka aplikasi untuk kemas kini.")
                            .font(.subheadline.bold()).foregroundColor(.white)
                    }
                    if family == .systemLarge {
                        Text((s.status.prayerSource == "cache"
                                ? (s.en ? "Cached JAKIM data" : "Data JAKIM cache")
                                : "JAKIM e-Solat")
                             + (s.status.prayerUpdatedAt.map {
                                    " · \($0.prefix(10))" } ?? ""))
                            .font(.caption2).foregroundColor(.kmGreenMuted)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity,
                       alignment: .topLeading)
            } else { EmptyView() }
        }
        .containerBackground(bg(true), for: .widget)
        .widgetURL(URL(string: "kalendar://prayer"))
    }
}

/* ---------------- Widget 3: month ---------------- */

struct MonthView: View {
    let entry: KalendarEntry
    var body: some View {
        Group {
            if let s = entry.snapshot {
                VStack(alignment: .leading, spacing: 3) {
                    Text("\(s.en ? s.month.nameEn : s.month.nameMs) \(s.month.year)")
                        .font(.headline.bold()).foregroundColor(.white)
                    LazyVGrid(columns: Array(
                        repeating: GridItem(.flexible(), spacing: 2), count: 7),
                        spacing: 1) {
                        ForEach(s.en ? ["Mon","Tue","Wed","Thu","Fri","Sat","Sun"]
                                     : ["Isn","Sel","Rab","Kha","Jum","Sab","Ahd"],
                                id: \.self) { d in
                            Text(d).font(.caption2.bold())
                                .foregroundColor(.kmMuted)
                        }
                        ForEach(Array(s.month.days.enumerated()),
                                id: \.offset) { _, day in
                            VStack(spacing: 0) {
                                Text("\(day.day)")
                                    .font(.system(.caption, weight: day.isToday ? .bold : .regular))
                                    .foregroundColor(day.inMonth ? .white
                                                                  : .kmMuted)
                                    .frame(width: 22, height: 15)
                                    .background(day.isToday
                                        ? Color(red: 0.114, green: 0.435,
                                                blue: 0.949)
                                        : Color.clear)
                                    .clipShape(RoundedRectangle(cornerRadius: 6))
                                Circle()
                                    .fill(day.markers.first.map {
                                        Color.kmCategory($0) } ?? .clear)
                                    .frame(width: 3, height: 3)
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity,
                       alignment: .topLeading)
            } else { EmptyView() }
        }
        .containerBackground(bg(false), for: .widget)
        .widgetURL(URL(string: "kalendar://calendar"))
    }
}

/* ---------------- Widget 4: holiday ---------------- */

struct HolidayView: View {
    @Environment(\.widgetFamily) var family
    let entry: KalendarEntry
    var body: some View {
        Group {
            if let s = entry.snapshot {
                VStack(alignment: .leading, spacing: 2) {
                    Text(s.en ? "NEXT HOLIDAY" : "CUTI SETERUSNYA")
                        .font(.caption2.bold()).foregroundColor(.kmMuted)
                    if let h = s.upcomingHolidays.first {
                        Text(h.title).font(.headline.bold())
                            .foregroundColor(.white).lineLimit(2)
                        Text("\(s.en ? h.weekdayEn : h.weekdayMs), \(h.date)")
                            .font(.caption).foregroundColor(.kmMuted)
                        Text(h.daysUntil == 0 ? (s.en ? "Today" : "Hari ini")
                             : h.daysUntil == 1 ? (s.en ? "Tomorrow" : "Esok")
                             : (s.en ? "in \(h.daysUntil) days"
                                     : "lagi \(h.daysUntil) hari"))
                            .font(.title3.bold()).foregroundColor(.kmGold)
                        Text(h.scope == "federal"
                             ? (s.en ? "All states" : "Semua negeri")
                             : s.location.stateName)
                            .font(.caption).foregroundColor(.kmMuted)
                    } else {
                        Text(s.en ? "No upcoming holiday data."
                                  : "Tiada data cuti akan datang.")
                            .font(.subheadline.bold()).foregroundColor(.white)
                    }
                    if family == .systemLarge,
                       let b = s.upcomingSchoolBreaks.first {
                        Spacer(minLength: 6)
                        Text(s.en ? "SCHOOL (GROUP \(b.group))"
                                  : "SEKOLAH (KUMPULAN \(b.group))")
                            .font(.caption2.bold()).foregroundColor(.kmMuted)
                        Text(b.title).font(.subheadline.bold())
                            .foregroundColor(.white).lineLimit(2)
                        Text("\(b.date) · " + (b.daysUntil == 0
                                ? (s.en ? "ongoing" : "sedang berlangsung")
                                : (s.en ? "in \(b.daysUntil) days"
                                        : "lagi \(b.daysUntil) hari")))
                            .font(.caption).foregroundColor(.kmMuted)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity,
                       alignment: .topLeading)
            } else { EmptyView() }
        }
        .containerBackground(bg(false), for: .widget)
        .widgetURL(URL(string: "kalendar://holidays"))
    }
}

/* ---------------- Widget declarations ---------------- */

struct DailyWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "KalendarDaily",
                            provider: KalendarProvider()) { entry in
            DailyView(entry: entry)
        }
        .configurationDisplayName("Kalendar Harian")
        .description("Tarikh Masihi, Hijrah dan acara hari ini.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

struct PrayerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "KalendarPrayer",
                            provider: KalendarProvider()) { entry in
            PrayerView(entry: entry)
        }
        .configurationDisplayName("Waktu Solat")
        .description("Solat seterusnya dan waktu JAKIM zon anda.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

struct MonthWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "KalendarMonth",
                            provider: KalendarProvider()) { entry in
            MonthView(entry: entry)
        }
        .configurationDisplayName("Kalendar Bulanan")
        .description("Grid bulan dengan penanda cuti dan acara.")
        .supportedFamilies([.systemMedium, .systemLarge])
    }
}

struct HolidayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "KalendarHoliday",
                            provider: KalendarProvider()) { entry in
            HolidayView(entry: entry)
        }
        .configurationDisplayName("Cuti Akan Datang")
        .description("Cuti umum dan cuti sekolah seterusnya.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

/* ---------------- Widget 5: day planner ---------------- */

struct PlannerView: View {
    @Environment(\.widgetFamily) var family
    let entry: KalendarEntry

    private func catColor(_ cat: String) -> Color {
        switch cat {
        case "work": return Color(red: 0.302, green: 0.639, blue: 1)
        case "ibadah": return Color(red: 0.180, green: 0.800, blue: 0.443)
        default: return Color(red: 0.702, green: 0.533, blue: 1)
        }
    }

    var body: some View {
        Group {
            if let s = entry.snapshot {
                let pl = s.planner
                let maxTasks = family == .systemLarge ? 5 : (family == .systemMedium ? 3 : 2)
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Text(s.en ? "DAY PLANNER" : "PERANCANG HARIAN")
                            .font(.caption2.bold()).foregroundColor(.kmMuted)
                            .lineLimit(1)
                        Spacer(minLength: 4)
                        if let pl, pl.total > 0 {
                            Text("\(pl.completed)/\(pl.total)")
                                .font(.caption2.bold()).foregroundColor(.kmGold)
                        }
                    }
                    if let pl, !pl.tasks.isEmpty {
                        ForEach(Array(pl.tasks.prefix(maxTasks).enumerated()), id: \.offset) { _, tk in
                            HStack(spacing: 5) {
                                Text(tk.done ? "✓" : "○")
                                    .font(.caption.bold())
                                    .foregroundColor(tk.done ? .kmMuted : catColor(tk.category))
                                Text(tk.title)
                                    .font(.caption)
                                    .strikethrough(tk.done)
                                    .foregroundColor(tk.done ? .kmMuted : .white)
                                    .lineLimit(1)
                            }
                        }
                        if family == .systemLarge, let note = pl.notePreview, !note.isEmpty {
                            Spacer(minLength: 4)
                            Text("“\(note)”")
                                .font(.caption2)
                                .foregroundColor(.kmMuted)
                                .lineLimit(2)
                        }
                    } else {
                        Text(s.en ? "No tasks for today" : "Tiada tugas hari ini")
                            .font(.subheadline.bold()).foregroundColor(.white)
                        Text(s.en ? "Tap to add your checklist" : "Ketik untuk tambah senarai tugas")
                            .font(.caption2).foregroundColor(.kmMuted)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity,
                       alignment: .topLeading)
            } else { EmptyView() }
        }
        .containerBackground(bg(false), for: .widget)
        .widgetURL(URL(string: "kalendar://planner"))
    }
}

struct PlannerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "KalendarPlanner",
                            provider: KalendarProvider()) { entry in
            PlannerView(entry: entry)
        }
        .configurationDisplayName("Perancang Harian")
        .description("Senarai tugas harian, kemajuan dan nota refleksi.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

@main
struct KalendarWidgets: WidgetBundle {
    var body: some Widget {
        DailyWidget()
        PrayerWidget()
        MonthWidget()
        HolidayWidget()
        PlannerWidget()
    }
}
