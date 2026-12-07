import Foundation

/// Occasion rail on the home and movies screens («أفلام رأس السنة»، «أفلام الهالوين»…), the
/// iOS port of Android `SeasonalEvents.kt`. An occasion is active from `windowDays` days before
/// its date until `windowDays` days after it; with no active occasion the rail is not shown.
struct SeasonalEvent: Hashable {
    let id: String
    let title: String
    /// Well-known films for this occasion: their TMDB keywords define the list.
    var seeds: [(String, String)] = []
    /// Keyword-name fragments (lower-case English, as TMDB names them) to pick from the seeds.
    var keywordHints: [String] = []
    /// Used when no keyword was found: TMDB genre ids joined with "|".
    var fallbackGenres: String = "10751"

    static func == (lhs: SeasonalEvent, rhs: SeasonalEvent) -> Bool { lhs.id == rhs.id }
    func hash(into hasher: inout Hasher) { hasher.combine(id) }
}

enum SeasonalEvents {
    static let windowDays = 5
    private static let zone = TimeZone(identifier: "Asia/Baghdad") ?? .current

    static let all: [SeasonalEvent] = [
        SeasonalEvent(id: "new_year", title: "أفلام رأس السنة",
                      seeds: [("New Year's Eve", "2011"), ("About Time", "2013"), ("When Harry Met Sally...", "1989")],
                      keywordHints: ["new year"], fallbackGenres: "10749|35"),
        SeasonalEvent(id: "christmas", title: "أفلام الكريسماس",
                      seeds: [("Home Alone", "1990"), ("Elf", "2003"), ("The Holiday", "2006")],
                      keywordHints: ["christmas", "santa claus"], fallbackGenres: "10751|35"),
        SeasonalEvent(id: "halloween", title: "أفلام الهالوين",
                      seeds: [("Halloween", "1978"), ("Hocus Pocus", "1993"), ("Trick 'r Treat", "2007")],
                      keywordHints: ["halloween"], fallbackGenres: "27"),
        SeasonalEvent(id: "valentine", title: "أفلام عيد الحب",
                      seeds: [("Valentine's Day", "2010"), ("Love Actually", "2003")],
                      keywordHints: ["valentine"], fallbackGenres: "10749"),
        SeasonalEvent(id: "mothers_day", title: "أفلام عيد الأم",
                      seeds: [("Mother's Day", "2016"), ("Lady Bird", "2017")],
                      keywordHints: ["mother's day", "mother daughter", "mother son"], fallbackGenres: "18|10751"),
        SeasonalEvent(id: "eid_fitr", title: "أفلام عيد الفطر", fallbackGenres: "10751|35"),
        SeasonalEvent(id: "eid_adha", title: "أفلام عيد الأضحى", fallbackGenres: "10751|35"),
    ]

    static func byID(_ id: String) -> SeasonalEvent? { all.first { $0.id == id } }
    static func browseKey(_ event: SeasonalEvent) -> String { "seasonal:\(event.id)" }
    static func fromKey(_ key: String) -> SeasonalEvent? {
        key.hasPrefix("seasonal:") ? byID(String(key.dropFirst("seasonal:".count))) : nil
    }

    private static var gregorian: Calendar {
        var c = Calendar(identifier: .gregorian); c.timeZone = zone; return c
    }

    /// Whole days since 1970 for a date as seen in Baghdad.
    private static func dayNumber(_ date: Date) -> Int {
        let parts = gregorian.dateComponents([.year, .month, .day], from: date)
        return dayNumber(parts.year ?? 1970, parts.month ?? 1, parts.day ?? 1)
    }

    private static func dayNumber(_ year: Int, _ month: Int, _ day: Int) -> Int {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let date = utc.date(from: DateComponents(year: year, month: month, day: day)) ?? Date(timeIntervalSince1970: 0)
        return Int(floor(date.timeIntervalSince1970 / 86_400))
    }

    /// Gregorian day numbers of a Hijri date (Umm al-Qura) around `gregorianYear`.
    private static func hijri(_ gregorianYear: Int, month: Int, day: Int) -> [Int] {
        var islamic = Calendar(identifier: .islamicUmmAlQura)
        islamic.timeZone = zone
        guard let jan1 = gregorian.date(from: DateComponents(year: gregorianYear, month: 1, day: 1)) else { return [] }
        let startYear = islamic.component(.year, from: jan1)
        return (startYear - 1...startYear + 1).compactMap { hy in
            islamic.date(from: DateComponents(year: hy, month: month, day: day)).map { dayNumber($0) }
        }
    }

    private static func occurrences(_ event: SeasonalEvent, year: Int) -> [Int] {
        switch event.id {
        case "new_year": return [dayNumber(year, 1, 1), dayNumber(year + 1, 1, 1)]
        case "christmas": return [dayNumber(year, 12, 25)]
        case "halloween": return [dayNumber(year, 10, 31)]
        case "valentine": return [dayNumber(year, 2, 14)]
        case "mothers_day": return [dayNumber(year, 3, 21)]
        case "eid_fitr": return hijri(year, month: 10, day: 1)
        case "eid_adha": return hijri(year, month: 12, day: 10)
        default: return []
        }
    }

    /// The occasion to show today, or nil. Several active at once (Christmas / New Year): the
    /// nearest one still ahead wins, so «رأس السنة» takes over 5 days before 1 January.
    static func active(now: Date = Date()) -> SeasonalEvent? {
        let today = dayNumber(now)
        let year = gregorian.component(.year, from: now)
        let hits = all.flatMap { event in occurrences(event, year: year).map { (event, $0 - today) } }
            .filter { abs($0.1) <= windowDays }
        if let ahead = hits.filter({ $0.1 >= 0 }).min(by: { $0.1 < $1.1 }) { return ahead.0 }
        return hits.max(by: { $0.1 < $1.1 })?.0
    }
}
