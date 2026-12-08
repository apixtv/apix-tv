import Foundation

final class CloudAPI {
    private let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        return decoder
    }()

    /// Persisted ETag for the cached-data bundle (so 304s work across launches).
    private static let etagKey = "ios_cached_data_etag"

    /// `URL.appending(path:)` percent-encodes "?" (it becomes part of the path), which broke
    /// every REST/RPC call with query parameters. Split the query off and attach it as is.
    private func endpoint(_ path: String) -> URL {
        let parts = path.split(separator: "?", maxSplits: 1).map(String.init)
        let base = CloudConfig.baseURL.appending(path: parts.first ?? path)
        guard parts.count == 2 else { return base }
        return URL(string: base.absoluteString + "?" + parts[1]) ?? base
    }

    private func request(path: String) async throws -> Data {
        var request = URLRequest(url: endpoint(path))
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode else {
            throw URLError(.badServerResponse)
        }
        return data
    }

    // MARK: - Bundle (cached-data edge function)

    struct Bundle {
        let categories: [CategoryRow]
        let channels: [Channel]
        let sideMenus: [SideMenu]
        let subChannels: [SubChannel]
        /// True when the server returned 304 Not Modified — caller should use
        /// the locally cached bundle instead of re-decoding.
        let notModified: Bool
    }

    /// Fetches the aggregated bundle from the `cached-data` Edge Function with
    /// If-None-Match support. Returns `nil` on transport failure so callers can
    /// fall back to the per-table REST endpoints.
    func fetchBundle() async -> Bundle? {
        let url = CloudConfig.baseURL.appending(path: "/functions/v1/cached-data")
        var request = URLRequest(url: url)
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let prevEtag = UserDefaults.standard.string(forKey: Self.etagKey) {
            request.setValue(prevEtag, forHTTPHeaderField: "If-None-Match")
        }
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse else { return nil }
            if let newEtag = http.value(forHTTPHeaderField: "ETag") {
                UserDefaults.standard.set(newEtag, forKey: Self.etagKey)
            }
            if http.statusCode == 304 {
                return Bundle(categories: [], channels: [], sideMenus: [], subChannels: [], notModified: true)
            }
            guard 200..<300 ~= http.statusCode else { return nil }
            // cached-data is AES-256-GCM encrypted ({iv,data}). Decrypt first.
            let plain: Data
            do {
                plain = try PayloadCipher.decrypt(envelope: data)
            } catch {
                #if DEBUG
                print("CloudAPI.fetchBundle decrypt error:", error)
                #endif
                return nil
            }
            struct Wrapper: Decodable {
                let categories: [CategoryRow]
                let channels: [Channel]
                let sideMenus: [SideMenu]
                let subChannels: [SubChannel]
            }
            let w = try decoder.decode(Wrapper.self, from: plain)
            return Bundle(
                categories: w.categories,
                channels: w.channels,
                sideMenus: w.sideMenus,
                subChannels: w.subChannels,
                notModified: false,
            )
        } catch {
            #if DEBUG
            print("CloudAPI.fetchBundle decode error:", error)
            #endif
            return nil
        }
    }

    func fetchCategories() async throws -> [CategoryRow] {
        let data = try await request(path: "/rest/v1/categories?select=id,name,sort_order,hidden&order=sort_order.asc")
        return try decoder.decode([CategoryRow].self, from: data)
    }

    func fetchChannels() async throws -> [Channel] {
        let data = try await request(path: "/rest/v1/channels?select=*,cache_version,ios_stream,ios_action_type,pin_code,offline_cache_enabled&order=sort_order.asc")
        return try decoder.decode([Channel].self, from: data)
    }

    func fetchSideMenus() async throws -> [SideMenu] {
        let data = try await request(path: "/rest/v1/side_menus?select=id,name,sort_order,pin_code&order=sort_order.asc")
        return try decoder.decode([SideMenu].self, from: data)
    }

    func fetchSubChannels() async throws -> [SubChannel] {
        let data = try await request(path: "/rest/v1/sub_channels?select=*,cache_version,ios_stream,ios_action_type,pin_code,offline_cache_enabled&order=sort_order.asc")
        return try decoder.decode([SubChannel].self, from: data)
    }

    func fetchAppSettings() async -> AppSettings {
        guard let value = try? await fetchSettingValue(key: "appSettings") as? [String: Any] else { return AppSettings() }
        return AppSettings(showSettingsSection: value["showSettingsSection"] as? Bool ?? true)
    }

    /// POST /functions/v1/verify-access-code — same contract as Android SupabaseDataManager.
    func verifyAccessCode(code: String, deviceId: String, model: String) async -> [String: Any]? {
        var request = URLRequest(url: CloudConfig.baseURL.appending(path: "functions/v1/verify-access-code"))
        request.httpMethod = "POST"
        request.timeoutInterval = 20
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = try? JSONSerialization.data(withJSONObject: [
            "code": code, "device_id": deviceId, "model": model,
        ])
        guard let (data, _) = try? await URLSession.shared.data(for: request) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    func fetchGateConfig() async -> GateConfig {
        await fetchGateConfigIfReachable() ?? GateConfig()
    }

    /// nil when the server could not be reached (as opposed to "gate disabled"), so the app
    /// can fall back to the last gate settings it saw instead of silently skipping the gate.
    func fetchGateConfigIfReachable() async -> GateConfig? {
        // get_public_gate_config() returns the gate settings without the master code.
        let raw: Any?
        do {
            let data = try await request(path: "/rest/v1/rpc/get_public_gate_config")
            raw = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
        } catch { return nil }
        guard let value = raw as? [String: Any] else { return GateConfig() }
        return GateConfig(
            enabled: value["enabled"] as? Bool ?? false,
            title: value["title"] as? String ?? "APiX TV",
            subtitle: value["subtitle"] as? String ?? "",
            telegramURL: value["telegramUrl"] as? String ?? "https://t.me/apix_tv",
            bypassHash: value["bypassHash"] as? String ?? ""
        )
    }

    /// Android `checkVipDeviceStatus`: is this device still linked to the VIP code (account
    /// active, not expired, device not removed or banned)? Asked through check_vip_device(),
    /// so the VIP accounts list never leaves the server. nil = could not check.
    struct VipDeviceStatus {
        let valid: Bool
        let username: String?
        let expiresAt: String?
    }

    /// Live account state from the server (`check_vip_device`): validity, username and the
    /// current expiry date, so an expiry changed in the panel shows on the device too.
    func checkVipDevice(code: String, deviceId: String) async -> VipDeviceStatus? {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_."))
        let c = code.addingPercentEncoding(withAllowedCharacters: allowed) ?? code
        let d = deviceId.addingPercentEncoding(withAllowedCharacters: allowed) ?? deviceId
        guard let data = try? await request(path: "/rest/v1/rpc/check_vip_device?p_code=\(c)&p_device_id=\(d)"),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let valid = obj["valid"] as? Bool else { return nil }
        return VipDeviceStatus(valid: valid, username: obj["username"] as? String, expiresAt: obj["expires_at"] as? String)
    }

    /// iOS update settings from the admin panel (`system_settings.iosAppUpdate`).
    func fetchIosUpdate() async -> IosUpdateConfig? {
        guard let value = try? await fetchSettingValue(key: "iosAppUpdate") as? [String: Any] else { return nil }
        let config = IosUpdateConfig(
            isActive: value["isActive"] as? Bool ?? false,
            forceUpdate: value["forceUpdate"] as? Bool ?? false,
            versionName: value["versionName"] as? String ?? "",
            requiredBuild: (value["requiredBuild"] as? Int) ?? Int(value["requiredBuild"] as? String ?? "") ?? 0,
            message: value["message"] as? String ?? "",
            downloadUrl: value["downloadUrl"] as? String ?? ""
        )
        return config.isActive ? config : nil
    }

    /// Admin switch for the player's HDR colour button (system_settings.playerUiConfig.showHdrButton).
    func fetchShowHdrButton() async -> Bool? {
        guard let value = try? await fetchSettingValue(key: "playerUiConfig") as? [String: Any] else { return nil }
        if let flag = value["showHdrButton"] as? Bool { return flag }
        if let number = value["showHdrButton"] as? NSNumber { return number.boolValue }
        return false
    }

    private func fetchSettingValue(key: String) async throws -> Any? {
        let safeKey = key.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? key
        let data = try await request(path: "/rest/v1/system_settings?key=eq.\(safeKey)&select=value")
        guard let raw = try JSONSerialization.jsonObject(with: data) as? [[String: Any]],
              let first = raw.first else { return nil }
        return first["value"]
    }

    /// Fetches developer-allow-list UUIDs from `system_settings.developer_uuids`.
    /// Used by the strict emulator gate so the team can test on iOS Simulator.
    /// The value is expected to be a JSON array of strings.
    func fetchDeveloperUUIDs() async -> [String] {
        do {
            let value = try await fetchSettingValue(key: "developer_uuids")
            if let arr = value as? [String] { return arr }
            if let arr = value as? [Any] { return arr.compactMap { $0 as? String } }
        } catch {
            #if DEBUG
            print("fetchDeveloperUUIDs error:", error)
            #endif
        }
        return []
    }
}
