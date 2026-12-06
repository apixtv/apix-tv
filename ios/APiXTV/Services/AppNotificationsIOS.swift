import Foundation
import UserNotifications
#if os(iOS)
import BackgroundTasks
#endif

/// A notification written by the admin panel ("إرسال إشعار" → `app_notifications`).
struct PanelNotification: Codable, Identifiable, Hashable {
    let id: String
    let title: String
    let body: String
    let createdAt: String?
}

/// iOS side of the panel notifications and series "new episode" alerts (Android
/// NotificationService + SeriesNotifications):
/// • asks for notification permission when the app opens;
/// • picks up notifications sent from the panel while the app is open (every 60 s), when it
///   returns to the foreground, and in iOS background refresh, and shows them as system
///   notifications;
/// • checks followed series for a newly aired episode.
/// Delivery while the app is fully closed depends on iOS background refresh timing; instant
/// delivery to a closed app needs Apple Push (APNs) set up on the server.
@MainActor
final class AppNotificationsIOS: NSObject, ObservableObject {
    static let shared = AppNotificationsIOS()

    @Published private(set) var items: [PanelNotification] = []
    @Published private(set) var unreadCount = 0

    private let seenKey = "ios_panel_notifications_seen_v1"
    private let readKey = "ios_panel_notifications_read_v1"
    private let primedKey = "ios_panel_notifications_primed_v1"
    private var pollTimer: Timer?

    // MARK: Permission

    func requestPermission() async {
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        #if os(tvOS)
        _ = try? await center.requestAuthorization(options: [.badge])
        #else
        _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
        #endif
    }

    var isAuthorized: Bool {
        get async {
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            return settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
        }
    }

    // MARK: Lifecycle

    func start() {
        UNUserNotificationCenter.current().delegate = self
        Task {
            await requestPermission()
            await refresh()
            await SeriesFollowStoreIOS.checkForNewEpisodes()
            await ReleaseFollowStoreIOS.checkReleases()
        }
        pollTimer?.invalidate()
        pollTimer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { _ in
            Task { @MainActor in await AppNotificationsIOS.shared.refresh() }
        }
        #if os(iOS)
        BackgroundRefreshIOS.schedule()
        #endif
    }

    func appBecameActive() {
        Task {
            await refresh()
            await SeriesFollowStoreIOS.checkForNewEpisodes()
            await ReleaseFollowStoreIOS.checkReleases()
        }
    }

    // MARK: Panel notifications

    func refresh() async {
        guard let list = await Self.fetchPanelNotifications() else { return }
        items = list
        let defaults = UserDefaults.standard
        var seen = Set(defaults.stringArray(forKey: seenKey) ?? [])
        if !defaults.bool(forKey: primedKey) {
            // First run: older notifications go to the list only, never as a burst of alerts.
            seen.formUnion(list.map(\.id))
            defaults.set(true, forKey: primedKey)
        } else {
            for item in list.reversed() where !seen.contains(item.id) {
                Self.post(id: "panel-\(item.id)", title: item.title, body: item.body)
                seen.insert(item.id)
            }
        }
        defaults.set(Array(seen.suffix(300)), forKey: seenKey)
        let read = Set(defaults.stringArray(forKey: readKey) ?? [])
        unreadCount = list.filter { !read.contains($0.id) }.count
    }

    func markAllRead() {
        let defaults = UserDefaults.standard
        var read = Set(defaults.stringArray(forKey: readKey) ?? [])
        read.formUnion(items.map(\.id))
        defaults.set(Array(read.suffix(300)), forKey: readKey)
        unreadCount = 0
    }

    nonisolated static func fetchPanelNotifications() async -> [PanelNotification]? {
        let base = CloudConfig.baseURL.appending(path: "/rest/v1/app_notifications")
        guard let url = URL(string: base.absoluteString + "?select=id,title,body,created_at&order=created_at.desc&limit=30") else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 15)
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode,
              let rows = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return nil }
        return rows.compactMap { row in
            guard let id = row["id"] as? String else { return nil }
            return PanelNotification(id: id, title: row["title"] as? String ?? "",
                                     body: row["body"] as? String ?? "", createdAt: row["created_at"] as? String)
        }
    }

    nonisolated static func post(id: String, title: String, body: String) {
        #if !os(tvOS)
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let request = UNNotificationRequest(identifier: id, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
        #endif
    }

    /// Background refresh: new panel notifications + new episodes, without UI.
    static func backgroundCheck() async {
        await AppNotificationsIOS.shared.refresh()
        await SeriesFollowStoreIOS.checkForNewEpisodes()
        await ReleaseFollowStoreIOS.checkReleases()
    }
}

extension AppNotificationsIOS: UNUserNotificationCenterDelegate {
    /// Show panel / episode notifications as banners even while the app is open.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        #if os(tvOS)
        completionHandler([])
        #else
        completionHandler([.banner, .list, .sound])
        #endif
    }
}

#if os(iOS)
enum BackgroundRefreshIOS {
    static let identifier = "com.apix.app.ios.refresh"

    /// Must run before the app finishes launching (called from the App initializer).
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: nil) { task in
            guard let refresh = task as? BGAppRefreshTask else { task.setTaskCompleted(success: false); return }
            schedule()
            let work = Task {
                await AppNotificationsIOS.backgroundCheck()
                refresh.setTaskCompleted(success: true)
            }
            refresh.expirationHandler = { work.cancel() }
        }
    }

    static func schedule() {
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 20 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }
}
#endif

// MARK: - Series follow ("تفعيل إشعارات المسلسل", Android SeriesNotifications)

enum SeriesFollowStoreIOS {
    private static let key = "ios_series_follow_v1"

    struct Entry: Codable {
        let tmdbId: Int
        let title: String
        var last: String   // "season:episode" of the last aired episode already known
    }

    static func entries() -> [String: Entry] {
        guard let data = UserDefaults.standard.data(forKey: key),
              let value = try? JSONDecoder().decode([String: Entry].self, from: data) else { return [:] }
        return value
    }

    private static func save(_ value: [String: Entry]) {
        if let data = try? JSONEncoder().encode(value) { UserDefaults.standard.set(data, forKey: key) }
    }

    static func isFollowed(_ tmdbId: Int) -> Bool { tmdbId > 0 && entries()["\(tmdbId)"] != nil }

    static func setFollowed(_ item: MediaItem, enabled: Bool) async {
        guard item.tmdbId > 0, item.kind != .movie, !item.isMovieFormat else { return }
        var all = entries()
        if enabled {
            let last = await lastAiredEpisode(tmdbId: item.tmdbId) ?? ""
            all["\(item.tmdbId)"] = Entry(tmdbId: item.tmdbId, title: item.title, last: last)
        } else {
            all.removeValue(forKey: "\(item.tmdbId)")
        }
        save(all)
    }

    static func lastAiredEpisode(tmdbId: Int) async -> String? {
        guard let metadata = try? await MediaAPI().metadata("/3/tv/\(tmdbId)"),
              let episode = metadata["last_episode_to_air"] as? [String: Any] else { return nil }
        let date = episode["air_date"] as? String ?? ""
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        let today = formatter.string(from: Date())
        guard !date.isEmpty, date <= today,
              let season = episode["season_number"] as? Int, season >= 0,
              let number = episode["episode_number"] as? Int, number > 0 else { return nil }
        return "\(season):\(number)"
    }

    private static func isNewer(_ current: String, than known: String) -> Bool {
        let c = current.split(separator: ":").compactMap { Int($0) }
        let k = known.split(separator: ":").compactMap { Int($0) }
        guard c.count == 2 else { return false }
        guard k.count == 2 else { return false }
        return c[0] > k[0] || (c[0] == k[0] && c[1] > k[1])
    }

    private static let lastCheckKey = "ios_series_follow_last_check"

    /// Checks at most every 3 hours (Android checks every 6 h).
    static func checkForNewEpisodes() async {
        let defaults = UserDefaults.standard
        let lastCheck = defaults.double(forKey: lastCheckKey)
        guard Date().timeIntervalSince1970 - lastCheck > 3 * 3600 else { return }
        let followed = entries()
        guard !followed.isEmpty else { return }
        defaults.set(Date().timeIntervalSince1970, forKey: lastCheckKey)
        for (id, entry) in followed {
            guard let current = await lastAiredEpisode(tmdbId: entry.tmdbId) else { continue }
            // Re-read: un-following during the check must not be undone.
            var latest = entries()
            guard var saved = latest[id] else { continue }
            if !saved.last.isEmpty, isNewer(current, than: saved.last) {
                let parts = current.split(separator: ":")
                AppNotificationsIOS.post(
                    id: "episode-\(id)-\(current)",
                    title: "حلقة جديدة متوفرة!",
                    body: "\(entry.title) • S\(parts[0])E\(parts[1])"
                )
            }
            saved.last = current
            latest[id] = saved
            save(latest)
        }
    }
}

// MARK: - Release reminders ("نبّهني عند النزول", Android ReleaseNotifications)

/// Reminders for movies / series that are not out yet. iOS gets a local notification scheduled
/// on the release date itself, so it fires even while the app is closed; the background check
/// below is the safety net (and cleans up reminders whose date has passed).
enum ReleaseFollowStoreIOS {
    private static let key = "ios_release_follow_v1"

    struct Entry: Codable {
        let key: String
        let tmdbId: Int
        let title: String
        let date: String      // yyyy-MM-dd
        let movie: Bool
        var scheduled: Bool
    }

    static func releaseKey(_ item: MediaItem) -> String {
        (item.kind == .movie || item.isMovieFormat ? "movie:" : "tv:") + "\(item.tmdbId)"
    }

    static func entries() -> [String: Entry] {
        guard let data = UserDefaults.standard.data(forKey: key),
              let value = try? JSONDecoder().decode([String: Entry].self, from: data) else { return [:] }
        return value
    }

    private static func save(_ value: [String: Entry]) {
        if let data = try? JSONEncoder().encode(value) { UserDefaults.standard.set(data, forKey: key) }
    }

    static func isFollowed(_ item: MediaItem) -> Bool {
        item.tmdbId > 0 && entries()[releaseKey(item)] != nil
    }

    static func setFollowed(_ item: MediaItem, enabled: Bool) async {
        guard item.tmdbId > 0 else { return }
        let id = releaseKey(item)
        var all = entries()
        #if !os(tvOS)
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["release-\(id)"])
        #endif
        if enabled {
            let movie = item.kind == .movie || item.isMovieFormat
            let scheduled = await schedule(id: id, title: item.title, date: item.releaseDate, movie: movie)
            all[id] = Entry(key: id, tmdbId: item.tmdbId, title: item.title, date: item.releaseDate,
                            movie: movie, scheduled: scheduled)
        } else {
            all.removeValue(forKey: id)
        }
        save(all)
    }

    /// Local notification at 10:00 on the release day.
    private static func schedule(id: String, title: String, date: String, movie: Bool) async -> Bool {
        #if os(tvOS)
        return false
        #else
        let parts = date.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return false }
        var components = DateComponents()
        components.year = parts[0]; components.month = parts[1]; components.day = parts[2]
        components.hour = 10; components.minute = 0
        guard let fire = Calendar.current.date(from: components), fire > Date() else { return false }
        let content = UNMutableNotificationContent()
        content.title = "\(title) نزل الآن!"
        content.body = "\(movie ? "الفيلم" : "المسلسل") متاح الآن، يمكنك مشاهدته"
        content.sound = .default
        let trigger = UNCalendarNotificationTrigger(dateMatching: components, repeats: false)
        do {
            try await UNUserNotificationCenter.current().add(
                UNNotificationRequest(identifier: "release-\(id)", content: content, trigger: trigger))
            return true
        } catch {
            return false
        }
        #endif
    }

    /// Releases whose date arrived: alert once (unless the scheduled notification already did) and forget them.
    static func checkReleases() async {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        let today = formatter.string(from: Date())
        var all = entries()
        let due = all.values.filter { $0.date.count >= 10 && $0.date <= today }
        guard !due.isEmpty else { return }
        for entry in due {
            if !entry.scheduled {
                AppNotificationsIOS.post(id: "release-\(entry.key)", title: "\(entry.title) نزل الآن!",
                                         body: "\(entry.movie ? "الفيلم" : "المسلسل") متاح الآن، يمكنك مشاهدته")
            }
            all.removeValue(forKey: entry.key)
        }
        save(all)
    }
}
