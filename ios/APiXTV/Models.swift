import Foundation

struct CategoryRow: Codable {
    let id: String
    let name: String
    let sortOrder: Int?
    let hidden: Bool?
}

struct Channel: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let imageUrl: String?
    let sortOrder: Int?
    let actionType: String?
    let hidden: Bool?
    let sideMenuId: String?
    let externalUrl: String?
    let preferredPlayer: String?
    let iosActionType: String?
    let webStream: StreamConfig?
    let androidStream: AndroidStreamConfig?
    let iosStream: IosStreamConfig?
    let androidActionType: String?
    let categoryId: String?
    let pinCode: String?
    let offlineCacheEnabled: Bool?
    let cacheVersion: Int?
    let forcedAspectRatio: String?
    let lockAspectRatio: Bool?
    /// Admin panel "hide on iPhone only" (channels.hidden_ios); Android/Windows ignore it.
    var hiddenIos: Bool? = nil

    /// Shown on iOS: not hidden everywhere and not hidden for iOS specifically.
    var isVisibleOnIOS: Bool { !(hidden ?? false) && !(hiddenIos ?? false) }

    var playbackURL: String? {
        iosStream?.url ?? webStream?.url ?? androidStream?.url
    }

    var effectiveTitle: String { name }

    var usesWebView: Bool {
        let action = (iosActionType ?? "").lowercased()
        if action == "webview" { return true }
        if action == "native" { return false }
        let url = playbackURL?.lowercased() ?? ""
        // DASH (.mpd) and any clear-key DRM stream cannot use AVPlayer →
        // must fall back to the WebView shaka/dashjs player.
        if url.contains(".mpd") { return true }
        if iosStream?.drmKeyId != nil || iosStream?.drmKey != nil { return true }
        if webStream?.drm?.clearKeyCombined?.isEmpty == false { return true }
        return false
    }

    /// Headers that should be attached to AVURLAsset / WKWebView requests.
    /// iosStream wins when present, falls back to webStream, then androidStream.
    var effectiveHeaders: [String: String] {
        var out: [String: String] = androidStream?.effectiveHeaders ?? [:]
        if let ua = iosStream?.userAgent ?? webStream?.userAgent, !ua.isEmpty {
            out["User-Agent"] = ua
        }
        if let ref = iosStream?.referrer ?? webStream?.referrer, !ref.isEmpty {
            out["Referer"] = ref
        }
        if let origin = iosStream?.origin ?? webStream?.origin, !origin.isEmpty {
            out["Origin"] = origin
        }
        if let cookies = iosStream?.cookies ?? webStream?.cookies, !cookies.isEmpty {
            out["Cookie"] = cookies
        }
        // Free-form headers map
        if let map = iosStream?.headers {
            for (k, v) in map { if !k.isEmpty { out[k] = v } }
        }
        // Custom headers list (key/value pairs)
        if let list = iosStream?.customHeaders {
            for h in list where !h.key.isEmpty { out[h.key] = h.value }
        }
        return out
    }

    /// Effective backup URL (used by AVPlayer on primary failure).
    var backupURL: URL? {
        if let s = iosStream?.backupUrl, !s.isEmpty, let u = URL(string: s) { return u }
        if let s = androidStream?.backupUrl, !s.isEmpty, let u = URL(string: s) { return u }
        return nil
    }

    /// Subtitles URL.
    var subtitleURL: URL? {
        if let s = iosStream?.subtitleUrl, !s.isEmpty, let u = URL(string: s) { return u }
        if let s = androidStream?.subtitleUrl, !s.isEmpty, let u = URL(string: s) { return u }
        return nil
    }

    /// Combined ClearKey "kid:key" if available from any source.
    var clearKeyCombined: String? {
        if let v = iosStream?.drmClearKey, !v.isEmpty { return v }
        if let v = webStream?.drm?.clearKeyCombined, !v.isEmpty { return v }
        if let v = androidStream?.drmClearKeyCombined, !v.isEmpty { return v }
        if let id = iosStream?.drmKeyId ?? webStream?.drm?.clearKeyId ?? androidStream?.drmKeyId,
           let key = iosStream?.drmKey ?? webStream?.drm?.clearKeyKey ?? androidStream?.drmKey,
           !id.isEmpty, !key.isEmpty {
            return "\(id):\(key)"
        }
        return nil
    }
}

struct SideMenu: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let sortOrder: Int?
    let pinCode: String?
}

struct SubChannel: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let imageUrl: String?
    let sortOrder: Int?
    let hidden: Bool?
    let preferredPlayer: String?
    let webStream: StreamConfig?
    let androidStream: AndroidStreamConfig?
    let iosStream: IosStreamConfig?
    let androidActionType: String?
    let iosActionType: String?
    let sideMenuId: String
    let pinCode: String?
    let offlineCacheEnabled: Bool?
    let cacheVersion: Int?
    let forcedAspectRatio: String?
    let lockAspectRatio: Bool?
    var hiddenIos: Bool? = nil

    var isVisibleOnIOS: Bool { !(hidden ?? false) && !(hiddenIos ?? false) }

    func asChannel() -> Channel {
        Channel(
            id: id,
            name: name,
            imageUrl: imageUrl,
            sortOrder: sortOrder,
            actionType: "direct_play",
            hidden: hidden,
            sideMenuId: sideMenuId,
            externalUrl: nil,
            preferredPlayer: preferredPlayer,
            iosActionType: iosActionType,
            webStream: webStream,
            androidStream: androidStream,
            iosStream: iosStream,
            androidActionType: androidActionType,
            categoryId: nil,
            pinCode: pinCode,
            offlineCacheEnabled: offlineCacheEnabled,
            cacheVersion: cacheVersion,
            forcedAspectRatio: forcedAspectRatio,
            lockAspectRatio: lockAspectRatio,
            hiddenIos: hiddenIos
        )
    }
}

struct StreamConfig: Codable, Hashable {
    let url: String?
    let userAgent: String?
    let referrer: String?
    let cookies: String?
    let origin: String?
    let drm: DRMConfig?
}

/// iOS-specific stream configuration. Mirrors AndroidStreamConfig so the
/// dashboard can target each platform separately. Falls back to webStream
/// when not provided.
struct IosStreamConfig: Codable, Hashable {
    let url: String?
    let userAgent: String?
    let referrer: String?
    let origin: String?
    let cookies: String?
    let backupUrl: String?
    let subtitleUrl: String?
    let headers: [String: String]?
    let customHeaders: [CustomHeaderEntry]?
    let drmScheme: String?
    let drmKeyId: String?
    let drmKey: String?
    let drmClearKey: String?
    let drmLicenseUrl: String?
}

struct CustomHeaderEntry: Codable, Hashable {
    let key: String
    let value: String
}

struct AndroidServerEntry: Codable, Hashable {
    let name: String?
    let url: String?
}

struct AndroidFallbackServerEntry: Codable, Hashable {
    let id: String?
    let name: String?
    let url: String?
    let userAgent: String?
    let referer: String?
    let origin: String?
    let cookie: String?
    let customHeaders: [CustomHeaderEntry]?

    var headers: [String: String] {
        var out: [String: String] = [:]
        if let v = userAgent, !v.isEmpty { out["User-Agent"] = v }
        if let v = referer, !v.isEmpty { out["Referer"] = v }
        if let v = origin, !v.isEmpty { out["Origin"] = v }
        if let v = cookie, !v.isEmpty { out["Cookie"] = v }
        for h in customHeaders ?? [] where !h.key.isEmpty { out[h.key] = h.value }
        return out
    }
}

struct AndroidAudioSourceEntry: Codable, Hashable {
    let name: String?
    let url: String?
}

struct LogoOverlayConfig: Codable, Hashable {
    let url: String?
    let position: String?
    let offsetX: Double?
    let offsetY: Double?
    let width: Double?
    let height: Double?
    let opacity: Double?
}

/// Android stream config as written by the dashboard. Every field is decoded
/// leniently so one unexpected value never drops the whole channel list.
struct AndroidStreamConfig: Codable, Hashable {
    let url: String?
    let webViewOrientation: String?
    let headers: [String: String]?
    let customHeaders: [CustomHeaderEntry]?
    let drmLicenseUrl: String?
    let drmScheme: String?
    let drmKeyId: String?
    let drmKey: String?
    let drmClearKeyCombined: String?
    let drmClearKeyMode: String?
    let backupUrl: String?
    let subtitleUrl: String?
    let servers: [AndroidServerEntry]?
    let fallbackServers: [AndroidFallbackServerEntry]?
    let audioSources: [AndroidAudioSourceEntry]?
    let logoOverlay: LogoOverlayConfig?

    private enum CodingKeys: String, CodingKey {
        case url, webViewOrientation, headers, customHeaders, drmLicenseUrl, drmScheme, drmKeyId, drmKey
        case drmClearKeyCombined, drmClearKeyMode, backupUrl, subtitleUrl, servers, fallbackServers, audioSources, logoOverlay
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        url = try? c.decodeIfPresent(String.self, forKey: .url)
        webViewOrientation = try? c.decodeIfPresent(String.self, forKey: .webViewOrientation)
        headers = try? c.decodeIfPresent([String: String].self, forKey: .headers)
        customHeaders = try? c.decodeIfPresent([CustomHeaderEntry].self, forKey: .customHeaders)
        drmLicenseUrl = try? c.decodeIfPresent(String.self, forKey: .drmLicenseUrl)
        drmScheme = try? c.decodeIfPresent(String.self, forKey: .drmScheme)
        drmKeyId = try? c.decodeIfPresent(String.self, forKey: .drmKeyId)
        drmKey = try? c.decodeIfPresent(String.self, forKey: .drmKey)
        drmClearKeyCombined = try? c.decodeIfPresent(String.self, forKey: .drmClearKeyCombined)
        drmClearKeyMode = try? c.decodeIfPresent(String.self, forKey: .drmClearKeyMode)
        backupUrl = try? c.decodeIfPresent(String.self, forKey: .backupUrl)
        subtitleUrl = try? c.decodeIfPresent(String.self, forKey: .subtitleUrl)
        servers = try? c.decodeIfPresent([AndroidServerEntry].self, forKey: .servers)
        fallbackServers = try? c.decodeIfPresent([AndroidFallbackServerEntry].self, forKey: .fallbackServers)
        audioSources = try? c.decodeIfPresent([AndroidAudioSourceEntry].self, forKey: .audioSources)
        logoOverlay = try? c.decodeIfPresent(LogoOverlayConfig.self, forKey: .logoOverlay)
    }

    /// Headers the dashboard stores for Android (userAgent/referer/origin/cookie + custom list).
    var effectiveHeaders: [String: String] {
        var out: [String: String] = [:]
        if let h = headers {
            let pairs: [(String, String)] = [("userAgent", "User-Agent"), ("referer", "Referer"), ("referrer", "Referer"), ("origin", "Origin"), ("cookie", "Cookie"), ("cookies", "Cookie")]
            for (key, header) in pairs { if let v = h[key], !v.isEmpty { out[header] = v } }
        }
        for item in customHeaders ?? [] where !item.key.isEmpty { out[item.key] = item.value }
        return out
    }
}

struct DRMConfig: Codable, Hashable {
    let clearKeyId: String?
    let clearKeyKey: String?
    let clearKeyCombined: String?
    let clearKeyUrl: String?
    let clearKeyMode: String?
}

struct AppSettings {
    var showSettingsSection: Bool = true
}

struct GateConfig {
    var enabled: Bool = false
    var title: String = "APiX TV"
    var subtitle: String = ""
    var telegramURL: String = "https://t.me/apix_tv"
    /// SHA-256 (hex) of the lower-cased master code. The code itself is never sent to the apps.
    var bypassHash: String = ""
}

/// Admin panel "تحديث iOS" (system_settings.iosAppUpdate).
struct IosUpdateConfig: Equatable {
    var isActive: Bool
    var forceUpdate: Bool
    var versionName: String
    /// Builds (CFBundleVersion) below this are forced to update; 0 = compare versionName only.
    var requiredBuild: Int
    var message: String
    var downloadUrl: String

    static var installedVersion: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0" }
    static var installedBuild: Int { Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0") ?? 0 }

    /// True when the installed app is older than the version the panel published.
    var isNewerThanInstalled: Bool {
        if requiredBuild > 0 && Self.installedBuild < requiredBuild { return true }
        guard !versionName.isEmpty else { return false }
        return versionName.compare(Self.installedVersion, options: .numeric) == .orderedDescending
    }

    var mustForce: Bool { forceUpdate && isNewerThanInstalled }
}

struct BanVerdict: Codable {
    let status: String
    let ban_until: String?
    let ban_reason: String?
    let telegram_url: String?
    let message: String?
}

struct CategorySection: Identifiable, Hashable {
    let id: String
    let name: String
    let sortOrder: Int
    let channels: [Channel]
}
