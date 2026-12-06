import Foundation
import SwiftUI
import CryptoKit
import UIKit

@MainActor
final class AppViewModel: ObservableObject {
    enum LaunchState {
        case loading
        case gate
        case ready
        case blocked(BanVerdict)
    }

    @Published var launchState: LaunchState = .loading
    @Published var categories: [CategorySection] = []
    @Published var sideMenus: [String: [Channel]] = [:]
    @Published var sideMenuPins: [String: String] = [:]
    @Published var unlockedMenus: Set<String> = []
    @Published var selectedCategoryID: String?
    @Published var appSettings = AppSettings()
    @Published var gateConfig = GateConfig()
    @Published var searchQuery = ""
    @Published var errorMessage: String?
    /// Update published from the admin panel for iOS; RootView shows it (blocking when forced).
    @Published var iosUpdate: IosUpdateConfig?
    @Published var iosUpdateDismissed = false

    /// Set when an external `apix://` or `https://apix-panal.vercel.app/watch.html`
    /// link is opened. RootView observes this and presents the player full-screen.
    @Published var pendingExternalStream: ExternalStream?

    func openExternalStream(_ stream: ExternalStream) {
        pendingExternalStream = stream
    }

    func clearExternalStream() {
        pendingExternalStream = nil
    }

    private let api = CloudAPI()
    private let handshake = HandshakeService()
    private let bypassKey = "ios_gate_bypass_code"

    func bootstrap() async {
        if case .loading = launchState {} else { return }

        // === STRICT EMULATOR BAN (Per project policy) ===
        // Simulator is the primary RE environment → kill the app unless the
        // device UUID is on the developer allow-list in system_settings.
        // Jailbreak / root are allowed (legitimate TV-box users), only
        // SIMULATOR triggers the strict ban.
        #if !DEBUG
        if DeviceIntegrityIOS.isSimulator() {
            let devIds = await api.fetchDeveloperUUIDs()
            let myId = KeychainDeviceID.get()
            if DeviceIntegrityIOS.shouldStrictBan(deviceId: myId, developerUUIDs: devIds) {
                launchState = .blocked(BanVerdict(
                    status: "ENVIRONMENT_DANGER",
                    ban_until: nil,
                    ban_reason: "EMULATOR_BLOCKED",
                    telegram_url: nil,
                    message: "تشغيل التطبيق على المحاكيات غير مسموح"
                ))
                return
            }
        }
        #endif

        // 1) Hydrate UI INSTANTLY from the encrypted on-device cache so the
        //    user sees content even before the network call returns. This
        //    matches the Android behaviour and slashes Supabase egress for
        //    repeat app opens.
        let cachedChannels = SecureCacheManager.loadChannels()
        let cachedSubs = SecureCacheManager.loadSubChannels()
        if !cachedChannels.isEmpty {
            // Real names and panel order come from the last categories list we saw, so the
            // Live screen never opens on a nameless/out-of-order section while offline or on 304.
            categories = buildCategories(Self.loadCachedCategoryRows(), channels: cachedChannels.filter(\.isVisibleOnIOS))
            sideMenus = cachedSubs.mapValues { $0.filter(\.isVisibleOnIOS) }
            normalizeSelectedCategory()
            launchState = isAuthorized() ? .ready : .gate
        }

        async let verdict = handshake.validateCurrentDevice()
        async let bundle = api.fetchBundle()
        async let settings = api.fetchAppSettings()
        async let gate = gateConfigWithFallback()
        Task {
            let update = await api.fetchIosUpdate()
            iosUpdate = (update?.isNewerThanInstalled == true) ? update : nil
        }
        await revalidateVipAccess()

        let currentVerdict = await verdict
        if currentVerdict.status == "PERMA_BAN" || currentVerdict.status == "TEMP_BAN" || currentVerdict.status == "TAMPERED_MOD" {
            launchState = .blocked(currentVerdict)
            return
        }

        do {
            // Try the aggregated cached-data Edge Function first (single round
            // trip + ETag/304). Fall back to per-table REST when unavailable.
            let cats: [CategoryRow]
            let chans: [Channel]
            let menus: [SideMenu]
            let subs: [SubChannel]
            if let b = await bundle, !b.notModified {
                cats = b.categories
                chans = b.channels
                menus = b.sideMenus
                subs = b.subChannels
            } else if let b = await bundle, b.notModified, !cachedChannels.isEmpty {
                // 304 + we already hydrated UI from cache → just refresh
                // settings/gate and skip rebuilding the lists.
                appSettings = await settings
                gateConfig = await gate
                // Channels are unchanged, but categories (names/order/hidden) and side-menu PINs
                // are small: always refresh them so sections show in the panel's order.
                if let cats = try? await api.fetchCategories() {
                    Self.saveCachedCategoryRows(cats)
                    categories = buildCategories(cats, channels: cachedChannels.filter(\.isVisibleOnIOS))
                    normalizeSelectedCategory()
                }
                if let menus = try? await api.fetchSideMenus() {
                    sideMenuPins = Dictionary(uniqueKeysWithValues: menus.compactMap { menu in
                        if let pin = menu.pinCode, !pin.isEmpty { return (menu.id, pin) }
                        return nil
                    })
                }
                if !isAuthorized() {
                    launchState = .gate
                } else {
                    launchState = .ready
                }
                return
            } else {
                async let categoriesRows = api.fetchCategories()
                async let channelsRows = api.fetchChannels()
                async let sideMenusRows = api.fetchSideMenus()
                async let subChannelsRows = api.fetchSubChannels()
                cats = try await categoriesRows
                chans = try await channelsRows
                menus = try await sideMenusRows
                subs = try await subChannelsRows
            }
            appSettings = await settings
            gateConfig = await gate

            let visibleChannels = chans.filter(\.isVisibleOnIOS)
            Self.saveCachedCategoryRows(cats)
            categories = buildCategories(cats, channels: visibleChannels)
            normalizeSelectedCategory()

            let groupedSubs = Dictionary(grouping: subs.filter(\.isVisibleOnIOS), by: { $0.sideMenuId })
            sideMenus = Dictionary(uniqueKeysWithValues: menus.map { menu in
                let items = (groupedSubs[menu.id] ?? []).sorted { ($0.sortOrder ?? 0) < ($1.sortOrder ?? 0) }.map { $0.asChannel() }
                return (menu.id, items)
            })
            sideMenuPins = Dictionary(uniqueKeysWithValues: menus.compactMap { menu in
                if let pin = menu.pinCode, !pin.isEmpty { return (menu.id, pin) }
                return nil
            })

            // 2) Per-channel cache reconcile — replaces ONLY the channels
            //    whose cache_version bumped in the panel, leaves the rest alone.
            SecureCacheManager.reconcile(remote: visibleChannels)
            let groupedSubsForCache = Dictionary(grouping: subs.filter(\.isVisibleOnIOS), by: { $0.sideMenuId })
                .mapValues { list in list.map { $0.asChannel() } }
            SecureCacheManager.reconcileSubChannels(remote: groupedSubsForCache)

            if !isAuthorized() {
                launchState = .gate
            } else {
                launchState = .ready
            }
        } catch {
            errorMessage = error.localizedDescription
            // Offline mode: if we have cached content, stay on .ready so the
            // user can still browse categories + images + channels.
            if case .loading = launchState {
                launchState = isAuthorized() ? .ready : .gate
            }
        }
    }

    // MARK: - Live categories

    /// True once the viewer picked a section themselves; until then the first section is used.
    private var userPickedCategory = false

    func selectCategory(_ id: String) {
        userPickedCategory = true
        selectedCategoryID = id
    }

    /// Opening the Live screen always starts on the first section, like Android.
    func resetLiveCategory() {
        userPickedCategory = false
        selectedCategoryID = categories.first(where: { !$0.channels.isEmpty })?.id ?? categories.first?.id
    }

    private func normalizeSelectedCategory() {
        if userPickedCategory, let id = selectedCategoryID, categories.contains(where: { $0.id == id }) { return }
        selectedCategoryID = categories.first(where: { !$0.channels.isEmpty })?.id ?? categories.first?.id
    }

    private func buildCategories(_ rows: [CategoryRow], channels: [Channel]) -> [CategorySection] {
        let grouped = Dictionary(grouping: channels, by: { $0.categoryId ?? "" })
        guard !rows.isEmpty else {
            // No category list known yet (first offline launch): group by the channels' order.
            return grouped
                .sorted { ($0.value.map { $0.sortOrder ?? 0 }.min() ?? 0) < ($1.value.map { $0.sortOrder ?? 0 }.min() ?? 0) }
                .map { CategorySection(id: $0.key, name: "", sortOrder: 0,
                                       channels: $0.value.sorted { ($0.sortOrder ?? 0) < ($1.sortOrder ?? 0) }) }
        }
        return rows
            .filter { !($0.hidden ?? false) }
            .sorted { ($0.sortOrder ?? 0) < ($1.sortOrder ?? 0) }
            .map { row in
                CategorySection(
                    id: row.id,
                    name: row.name,
                    sortOrder: row.sortOrder ?? 0,
                    channels: (grouped[row.id] ?? []).sorted { ($0.sortOrder ?? 0) < ($1.sortOrder ?? 0) }
                )
            }
    }

    private static let categoryCacheKey = "ios_live_categories_v1"

    private static func loadCachedCategoryRows() -> [CategoryRow] {
        guard let data = UserDefaults.standard.data(forKey: categoryCacheKey),
              let rows = try? JSONDecoder().decode([CategoryRow].self, from: data) else { return [] }
        return rows
    }

    private static func saveCachedCategoryRows(_ rows: [CategoryRow]) {
        if let data = try? JSONEncoder().encode(rows) { UserDefaults.standard.set(data, forKey: categoryCacheKey) }
    }

    /// Android GateActivity flow: every code (master or VIP / activation) is checked by the
    /// `verify-access-code` edge function for this device; the master code is never on the device.
    /// Returns nil on success, otherwise the message to show.
    func verifyAccessCode(_ raw: String) async -> String? {
        let code = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !code.isEmpty else { return "أدخل كود الدخول" }
        let model = "Apple " + UIDevice.current.model
        guard let result = await api.verifyAccessCode(code: code, deviceId: KeychainDeviceID.get(), model: model) else {
            return "تعذر الاتصال بالسيرفر"
        }
        if result["success"] as? Bool == true {
            let d = UserDefaults.standard
            if result["is_master"] as? Bool == true {
                d.set(code, forKey: bypassKey)
            } else {
                d.set(code, forKey: vipCodeKey)
                d.set(result["username"] as? String ?? "", forKey: "ios_vip_username")
                d.set(result["expires_at"] as? String ?? "", forKey: "ios_vip_expires_at")
            }
            launchState = .ready
            return nil
        }
        return (result["message"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "كود غير صحيح"
    }

    private static func codeHash(_ code: String) -> String {
        let normalized = code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return SHA256.hash(data: Data(normalized.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    private let gateCacheKey = "ios_gate_config_cache_v1"

    /// Gate settings from the server; when the server is unreachable, the last settings seen,
    /// so an enabled gate is never skipped just because the request failed.
    private func gateConfigWithFallback() async -> GateConfig {
        let d = UserDefaults.standard
        if let fresh = await api.fetchGateConfigIfReachable() {
            d.set(["enabled": fresh.enabled, "title": fresh.title, "subtitle": fresh.subtitle,
                   "telegramUrl": fresh.telegramURL, "bypassHash": fresh.bypassHash], forKey: gateCacheKey)
            return fresh
        }
        guard let cached = d.dictionary(forKey: gateCacheKey) else { return GateConfig() }
        return GateConfig(
            enabled: cached["enabled"] as? Bool ?? false,
            title: cached["title"] as? String ?? "APiX TV",
            subtitle: cached["subtitle"] as? String ?? "",
            telegramURL: cached["telegramUrl"] as? String ?? "https://t.me/apix_tv",
            bypassHash: cached["bypassHash"] as? String ?? ""
        )
    }

    /// Android `GateActivity.revalidateBypass`: a VIP code stays valid only while this device is
    /// still linked to an active account. Removed/banned devices lose access at the next launch.
    /// Re-checks the saved VIP code with the server and refreshes the username / expiry shown
    /// in the account screen (the panel can extend or shorten an account at any time).
    func revalidateVipAccess() async {
        let d = UserDefaults.standard
        guard let code = d.string(forKey: vipCodeKey), !code.isEmpty else { return }
        guard let status = await api.checkVipDevice(code: code, deviceId: KeychainDeviceID.get()) else { return }
        if status.valid {
            if let username = status.username { d.set(username, forKey: "ios_vip_username") }
            if let expires = status.expiresAt { d.set(expires, forKey: "ios_vip_expires_at") }
            vipStatusVersion += 1
        } else {
            d.removeObject(forKey: vipCodeKey)
            d.removeObject(forKey: "ios_vip_username")
            d.removeObject(forKey: "ios_vip_expires_at")
            vipStatusVersion += 1
            if case .ready = launchState, !isAuthorized() { launchState = .gate }
        }
    }

    /// Bumped whenever the account details change, so open screens re-read them.
    @Published var vipStatusVersion = 0

    var isVipActive: Bool { hasVipAccess() }

    private let vipCodeKey = "ios_vip_access_code"
    /// Same rule as Android (GateActivity.isBypassed || VIP): until this device has entered the
    /// master code or a valid VIP / activation code, the app always opens on the gate screen.
    private func isAuthorized() -> Bool {
        if hasVipAccess() { return true }
        let stored = storedBypassCode()
        // The admin changing the master code revokes devices that entered the old one.
        return !stored.isEmpty && (gateConfig.bypassHash.isEmpty || Self.codeHash(stored) == gateConfig.bypassHash)
    }

    private func hasVipAccess() -> Bool {
        !(UserDefaults.standard.string(forKey: vipCodeKey) ?? "").isEmpty
    }

    func clearGateBypass() {
        UserDefaults.standard.removeObject(forKey: bypassKey)
    }

    func channelsForSelectedCategory() -> [Channel] {
        categories.first(where: { $0.id == selectedCategoryID })?.channels ?? []
    }

    func subChannels(for menuID: String) -> [Channel] {
        sideMenus[menuID] ?? []
    }

    func sideMenuPin(_ menuID: String) -> String? { sideMenuPins[menuID] }

    func isMenuUnlocked(_ menuID: String) -> Bool { unlockedMenus.contains(menuID) }

    func unlockMenu(_ menuID: String) { unlockedMenus.insert(menuID) }

    func allSearchResults() -> [Channel] {
        let allMain = categories.flatMap(\.channels)
        let allSub = sideMenus.values.flatMap { $0 }
        let all = Array(Set(allMain + allSub)).sorted { $0.name < $1.name }
        guard !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return [] }
        let query = searchQuery.lowercased()
        return all.filter { $0.name.lowercased().contains(query) }
    }

    private func storedBypassCode() -> String {
        UserDefaults.standard.string(forKey: bypassKey) ?? ""
    }
}
