import Foundation

// Mirrors src/widget-data.schema.json (schemaVersion 1).
// The same file is added to the KalendarWidgets extension target only;
// the app target writes the JSON through the Capacitor plugin.

let kAppGroup = "group.my.kalendarmalaysia.app"
let kWidgetJSONKey = "widget_json"
let kMYT = TimeZone(identifier: "Asia/Kuala_Lumpur")!

struct WidgetSnapshot: Decodable {
    struct Location: Decodable {
        let stateCode: String; let stateName: String
        let zoneCode: String; let zoneName: String; let schoolGroup: String
    }
    struct Hijri: Decodable {
        let day: Int; let month: Int
        let monthNameMs: String; let monthNameEn: String; let year: Int
        let labelMs: String; let labelEn: String
    }
    struct TodayEvent: Decodable {
        let title: String; let category: String
        let start: String; let end: String
    }
    struct Today: Decodable {
        let date: String; let weekdayMs: String; let weekdayEn: String
        let hijri: Hijri
        let isPublicHoliday: Bool; let isStateHoliday: Bool
        let isSchoolBreak: Bool; let events: [TodayEvent]
    }
    struct PrayerDay: Decodable {
        let date: String
        let imsak: String?; let fajr: String; let syuruk: String?
        let dhuha: String?; let dhuhr: String; let asr: String
        let maghrib: String; let isha: String; let hijri: String?
    }
    struct MonthDay: Decodable {
        let date: String; let day: Int; let inMonth: Bool
        let isToday: Bool; let markers: [String]
    }
    struct Month: Decodable {
        let year: Int; let month: Int
        let nameMs: String; let nameEn: String; let days: [MonthDay]
    }
    struct Holiday: Decodable {
        let title: String; let date: String; let end: String
        let weekdayMs: String; let weekdayEn: String
        let daysUntil: Int; let scope: String; let states: [String]
    }
    struct SchoolBreak: Decodable {
        let title: String; let date: String; let end: String
        let daysUntil: Int; let group: String
    }
    struct Status: Decodable {
        let lastUpdatedAt: String; let prayerUpdatedAt: String?
        let prayerSource: String; let prayerZone: String
    }
    struct PlannerTask: Decodable {
        let id: String; let title: String
        let category: String; let priority: String
        let done: Bool
    }
    struct Planner: Decodable {
        let date: String; let total: Int; let completed: Int
        let tasks: [PlannerTask]; let notePreview: String?
    }

    let schemaVersion: Int
    let generatedAt: String
    let language: String
    let theme: String
    let location: Location
    let today: Today
    let prayerDays: [PrayerDay]
    let month: Month
    let upcomingHolidays: [Holiday]
    let upcomingSchoolBreaks: [SchoolBreak]
    let planner: Planner?
    let status: Status

    var en: Bool { language == "en" }
}

enum WidgetStore {
    static func read() -> WidgetSnapshot? {
        guard let json = UserDefaults(suiteName: kAppGroup)?
                .string(forKey: kWidgetJSONKey),
              let data = json.data(using: .utf8),
              let snap = try? JSONDecoder().decode(WidgetSnapshot.self,
                                                   from: data),
              snap.schemaVersion == 1 else { return nil }
        return snap
    }
}

struct PrayerPoint {
    let key: String; let nameMs: String; let nameEn: String
    let time: String; let date: Date
}

enum PrayerCalc {
    private static let fields: [(String, String, String)] = [
        ("fajr", "Subuh", "Subuh (Fajr)"),
        ("dhuhr", "Zohor", "Zohor (Dhuhr)"),
        ("asr", "Asar", "Asar (Asr)"),
        ("maghrib", "Maghrib", "Maghrib"),
        ("isha", "Isyak", "Isyak (Isha)"),
    ]

    private static func time(_ day: WidgetSnapshot.PrayerDay,
                             _ key: String) -> String {
        switch key {
        case "fajr": return day.fajr
        case "dhuhr": return day.dhuhr
        case "asr": return day.asr
        case "maghrib": return day.maghrib
        default: return day.isha
        }
    }

    static func date(_ isoDay: String, _ hhmm: String) -> Date? {
        let f = DateFormatter()
        f.timeZone = kMYT
        f.dateFormat = "yyyy-MM-dd HH:mm"
        return f.date(from: "\(isoDay) \(hhmm)")
    }

    /// Next obligatory prayer in Malaysia time; rolls across days using
    /// the 14-day snapshot, so no negative countdown is possible.
    static func nextPrayer(_ days: [WidgetSnapshot.PrayerDay],
                           now: Date = Date()) -> PrayerPoint? {
        for day in days.sorted(by: { $0.date < $1.date }) {
            for (key, ms, en) in fields {
                let t = time(day, key)
                if let at = date(day.date, t), at > now {
                    return PrayerPoint(key: key, nameMs: ms, nameEn: en,
                                       time: t, date: at)
                }
            }
        }
        return nil
    }

    /// Timeline boundaries: every prayer time and midnight for 48 hours.
    static func boundaries(_ days: [WidgetSnapshot.PrayerDay],
                           now: Date = Date()) -> [Date] {
        var out: [Date] = []
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = kMYT
        if let midnight = cal.nextDate(after: now,
                matching: DateComponents(hour: 0, minute: 0),
                matchingPolicy: .nextTime) {
            out.append(midnight)
        }
        for day in days {
            for (key, _, _) in fields {
                if let at = date(day.date, time(day, key)),
                   at > now, at < now.addingTimeInterval(48 * 3600) {
                    out.append(at)
                }
            }
        }
        return Array(Set(out)).sorted()
    }
}
