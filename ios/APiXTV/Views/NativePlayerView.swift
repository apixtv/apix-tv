import SwiftUI
import AVKit
import CoreFoundation
import Combine
import UIKit

// iOS port of android/.../ui/screens/PlayerScreen.kt: same control layout, dialogs,
// server / fallback chain, quality + audio tracks, external audio sources with speed,
// subtitles (languages, embedded tracks, customisation, delay), resize, channels drawer,
// logo overlay and Picture-in-Picture.

// MARK: - Models used by resolvers and the player

struct PlayerServer: Identifiable, Equatable {
    let id = UUID()
    let name: String
    let url: String
    let headers: [String: String]
    let clearKey: String?
    let qualities: [PlayerQuality]
    let subtitles: [PlayerSubtitleTrack]
    let audioSources: [PlayerAudioSource]
    let healthScore: Int

    init(name: String, url: String, headers: [String: String] = [:], clearKey: String? = nil, qualities: [PlayerQuality] = [], subtitles: [PlayerSubtitleTrack] = [], audioSources: [PlayerAudioSource] = [], healthScore: Int = 0) {
        self.name = name
        self.url = url
        self.headers = headers
        self.clearKey = clearKey
        self.qualities = qualities
        self.subtitles = subtitles
        self.audioSources = audioSources
        self.healthScore = healthScore
    }
}

struct PlayerQuality: Identifiable, Equatable {
    let id = UUID()
    let label: String
    let bitrate: Double
    let fps: Int?
    let requiredMbps: Double
    var width: Int = 0
    var height: Int = 0
    /// Direct stream for this quality when a provider returns one URL per quality
    /// (Vidy, CinemaOS…). nil for HLS variants chosen through bitrate caps.
    var url: String? = nil

    var detailText: String {
        var p = [label]
        if let fps { p.append("\(fps)fps") }
        if bitrate > 0 { p.append(String(format: "%.1f Mbps", bitrate / 1_000_000.0)) }
        return p.joined(separator: " • ")
    }
}

struct PlayerAudioSource: Identifiable, Equatable {
    let id = UUID()
    let name: String
    let url: String
    let languageCode: String?
}

struct PlayerSubtitleTrack: Identifiable, Equatable {
    let id = UUID()
    let name: String
    let url: String
    let languageCode: String
    let headers: [String: String]
    let mimeType: String

    init(name: String, url: String, languageCode: String, headers: [String: String] = [:],
         mimeType: String = "application/x-subrip") {
        self.name = name
        self.url = url
        self.languageCode = languageCode
        self.headers = headers
        self.mimeType = mimeType
    }

    var isAllowed: Bool { ["ar", "en"].contains(languageCode.lowercased()) }
}

struct PlayerFallbackServer: Identifiable, Equatable {
    let id = UUID()
    let name: String
    let url: String
    let headers: [String: String]
}

/// One embedded (in-stream) audio or subtitle rendition reported by AVFoundation.
struct PlayerMediaOption: Identifiable {
    let id = UUID()
    let name: String
    let languageCode: String
    let option: AVMediaSelectionOption
}

private struct SubtitleCue {
    let start: Double
    let end: Double
    let text: String
}

enum PlayerIconType { case play, pause, forward, rewind, back, resize, settings, server, pip }

/// Same three modes Android cycles with its resize button.
enum PlayerDisplayMode: Int, CaseIterable, Equatable {
    case fit, stretch, zoom
    var title: String {
        switch self {
        case .fit: return "ملاءمة"
        case .stretch: return "تمديد"
        case .zoom: return "تكبير"
        }
    }
    var gravity: AVLayerVideoGravity {
        switch self {
        case .fit: return .resizeAspect
        case .stretch: return .resize
        case .zoom: return .resizeAspectFill
        }
    }
    mutating func cycle() {
        let all = Self.allCases
        let index = all.firstIndex(of: self) ?? 0
        self = all[(index + 1) % all.count]
    }
}

/// Same model and defaults as Android `SubtitleAppearance`.
struct SubtitleAppearanceIOS: Codable, Equatable {
    var color: UInt32 = 0xFFFFFFFF
    var background: Bool = false
    var opacity: Int = 60
    var size: Int = 100
    var position: Int = 12

    static let white: UInt32 = 0xFFFFFFFF
    static let yellow: UInt32 = 0xFFFFFF00
    static let green: UInt32 = 0xFF00FF00
    static let cyan: UInt32 = 0xFF00FFFF
    private static let key = "apix_subtitle_appearance"

    static func load() -> SubtitleAppearanceIOS {
        guard let data = UserDefaults.standard.data(forKey: key),
              let value = try? JSONDecoder().decode(SubtitleAppearanceIOS.self, from: data) else { return SubtitleAppearanceIOS() }
        return value
    }
    func save() {
        if let data = try? JSONEncoder().encode(self) { UserDefaults.standard.set(data, forKey: Self.key) }
    }
    var swiftUIColor: Color {
        Color(red: Double((color >> 16) & 0xFF) / 255, green: Double((color >> 8) & 0xFF) / 255, blue: Double(color & 0xFF) / 255)
    }
}

// MARK: - Progressive playback feed

@MainActor
final class MediaPlaybackFeed: ObservableObject {
    @Published var servers: [PlayerServer] = []
    @Published var subtitles: [PlayerSubtitleTrack] = []

    func reset() {
        servers = []
        subtitles = []
    }
}

// MARK: - Coordinator

private let kAutoQuality = PlayerQuality(label: "تلقائي", bitrate: 0, fps: nil, requiredMbps: 0)

@MainActor
final class NativePlayerCoordinator: NSObject, ObservableObject, AVPictureInPictureControllerDelegate {
    let player = AVPlayer()
    private var audioPlayer: AVPlayer?

    @Published var isPlaying = false
    @Published var isBuffering = true
    @Published var currentTime: Double = 0
    @Published var duration: Double = 0
    @Published var bufferedTime: Double = 0
    @Published var errorMessage: String?
    @Published var errorDetail: String?
    @Published var isRecovering = false
    @Published var title = ""

    @Published var servers: [PlayerServer] = []
    @Published var currentServerIndex = 0
    @Published var fallbackServers: [PlayerFallbackServer] = []
    @Published var currentFallbackIndex = -1

    @Published var qualities: [PlayerQuality] = [kAutoQuality]
    @Published var currentQualityIndex = 0
    @Published var embeddedAudio: [PlayerMediaOption] = []
    @Published var currentEmbeddedAudioIndex = 0

    @Published var subtitleTracks: [PlayerSubtitleTrack] = []
    @Published var embeddedSubtitles: [PlayerMediaOption] = []
    /// "ext:<index>", "emb:<index>" or nil when subtitles are off.
    @Published var activeSubtitleKey: String?
    private var failedSubtitleURLs = Set<String>()
    @Published var activeSubtitleText = ""
    @Published var subtitleDelay: Double = 0
    @Published var appearance = SubtitleAppearanceIOS.load()

    @Published var audioSources: [PlayerAudioSource] = []
    @Published var currentAudioIndex = -1
    @Published var audioSpeed: Float = 1.0

    @Published var displayMode: PlayerDisplayMode = .fit
    @Published var logo: LogoOverlayConfig?
    @Published var isPiPActive = false


    private var timeObserver: Any?
    private var cancellables = Set<AnyCancellable>()
    private var subtitleCues: [SubtitleCue] = []
    private var subtitleLoadTask: Task<Void, Never>?
    private var subtitleSelectionID = UUID()
    private var qualityTask: Task<Void, Never>?
    private var tracksTask: Task<Void, Never>?
    private var recoveryTask: Task<Void, Never>?
    private var attemptedURLs = Set<String>()
    private var currentURL = ""
    private var currentHeaders: [String: String] = [:]
    /// Per-quality URLs of the current server (Android: qualities live under the server).
    private var serverQualityVariants: [PlayerQuality] = []
    private var audibleGroup: AVMediaSelectionGroup?
    private var legibleGroup: AVMediaSelectionGroup?
    private var pipController: AVPictureInPictureController?
    private weak var playerLayer: AVPlayerLayer?

    override init() {
        super.init()
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch { print(error.localizedDescription) }
        player.automaticallyWaitsToMinimizeStalling = true
    }

    // MARK: Setup

    func setup(channel: Channel) {
        let primary = channel.playbackURL ?? ""
        let backup = channel.backupURL?.absoluteString ?? ""
        let head = channel.effectiveHeaders
        let clear = channel.clearKeyCombined
        let android = channel.androidStream

        var list: [PlayerServer] = []
        if !primary.isEmpty {
            list.append(PlayerServer(name: "السيرفر الأساسي", url: primary, headers: head, clearKey: clear, healthScore: 100))
        }
        for (i, entry) in (android?.servers ?? []).enumerated() {
            guard let url = entry.url, !url.isEmpty, url != primary else { continue }
            let name = (entry.name ?? "").isEmpty ? "سيرفر \(i + 2)" : entry.name!
            list.append(PlayerServer(name: name, url: url, headers: head, clearKey: clear, healthScore: 80))
        }
        if !backup.isEmpty, !list.contains(where: { $0.url == backup }) {
            list.append(PlayerServer(name: "السيرفر الاحتياطي", url: backup, headers: head, clearKey: clear, healthScore: 60))
        }
        let subtitleTracks = channel.subtitleURL.map {
            [PlayerSubtitleTrack(name: "ترجمة", url: $0.absoluteString, languageCode: "ar",
                                 headers: head, mimeType: $0.pathExtension.lowercased() == "vtt" ? "text/vtt" : "application/x-subrip")]
        } ?? []
        let audio: [PlayerAudioSource] = (android?.audioSources ?? []).compactMap { entry in
            guard let url = entry.url, !url.isEmpty else { return nil }
            return PlayerAudioSource(name: entry.name ?? "Audio", url: url, languageCode: nil)
        }
        fallbackServers = (android?.fallbackServers ?? []).compactMap { entry in
            guard let url = entry.url, !url.isEmpty else { return nil }
            var headers = head
            for (k, v) in entry.headers { headers[k] = v }
            return PlayerFallbackServer(name: entry.name ?? "سيرفر احتياطي", url: url, headers: headers)
        }
        logo = (android?.logoOverlay?.url ?? "").isEmpty ? nil : android?.logoOverlay
        setup(title: channel.name, url: primary, headers: head, clearKey: clear, backupUrl: backup.isEmpty ? nil : backup, servers: list, subtitles: subtitleTracks, audioSources: audio, keepFallbacks: true)
    }

    func setup(title: String, url: String, headers: [String: String] = [:], clearKey: String? = nil, backupUrl: String? = nil, servers: [PlayerServer] = [], qualities: [PlayerQuality] = [], subtitles: [PlayerSubtitleTrack] = [], audioSources: [PlayerAudioSource] = [], keepFallbacks: Bool = false) {
        self.title = title
        if !keepFallbacks { fallbackServers = []; logo = nil }
        errorMessage = nil
        errorDetail = nil
        isRecovering = false
        isBuffering = true
        currentTime = 0
        duration = 0
        attemptedURLs = []
        currentFallbackIndex = -1

        var finalServers = servers.filter { !$0.url.isEmpty }
        finalServers.sort { $0.healthScore == $1.healthScore ? false : $0.healthScore > $1.healthScore }
        finalServers = Self.groupQualityServers(finalServers)
        if finalServers.isEmpty, !url.isEmpty {
            finalServers = [PlayerServer(name: "السيرفر الأساسي", url: url, headers: headers, clearKey: clearKey, qualities: qualities, subtitles: subtitles, audioSources: audioSources, healthScore: 100)]
            if let backupUrl, !backupUrl.isEmpty {
                finalServers.append(PlayerServer(name: "السيرفر الاحتياطي", url: backupUrl, headers: headers, clearKey: clearKey, qualities: qualities, subtitles: subtitles, audioSources: audioSources, healthScore: 60))
            }
        }
        self.servers = finalServers
        self.currentServerIndex = 0
        self.subtitleTracks = subtitles.filter(\.isAllowed)
        self.audioSources = audioSources
        if !finalServers.isEmpty { loadServer(index: 0) } else { errorMessage = "لا يوجد رابط صالح للتشغيل"; isBuffering = false }
    }

    /// "Vidy · 1080p", "Vidy · 720p"… become one server "Vidy" whose qualities carry the
    /// URLs, so the servers list shows server names only and the quality tab shows qualities.
    nonisolated static func groupQualityServers(_ input: [PlayerServer]) -> [PlayerServer] {
        func split(_ name: String) -> (String, String)? {
            guard let r = name.range(of: " · ", options: .backwards) else { return nil }
            let base = String(name[..<r.lowerBound]).trimmingCharacters(in: .whitespaces)
            let q = String(name[r.upperBound...]).trimmingCharacters(in: .whitespaces)
            // "Auto" is not a quality: CinemaOS & co. name every separate upstream stream
            // "· Auto", so grouping them stacked unrelated streams into one server's quality
            // list (Auto, Auto, Auto…) and broke playback. Those stay separate servers.
            let isQuality = q.range(of: "^(\\d{3,4}p|[248]K|hd|fhd|uhd|sd)$", options: [.regularExpression, .caseInsensitive]) != nil
            return base.isEmpty || !isQuality ? nil : (base, q)
        }
        func height(_ label: String) -> Int {
            let l = label.lowercased()
            if l.contains("4k") || l.contains("uhd") { return 2160 }
            if l.contains("2k") { return 1440 }
            if l == "fhd" { return 1080 }
            if l == "hd" { return 720 }
            if l == "sd" { return 480 }
            return Int(l.filter(\.isNumber)) ?? 0
        }
        var order: [String] = []
        var groups: [String: [(PlayerServer, String)]] = [:]
        var output: [Any] = []
        for server in input {
            guard let (base, q) = split(server.name) else { output.append(server); continue }
            // One entry per quality label: a second "720p" from the same engine is a different
            // stream, not a variant of the first, so it becomes its own server.
            if groups[base]?.contains(where: { $0.1.caseInsensitiveCompare(q) == .orderedSame }) == true {
                output.append(server); continue
            }
            if groups[base] == nil { order.append(base); output.append(base) }
            groups[base, default: []].append((server, q))
        }
        return output.compactMap { entry -> PlayerServer? in
            if let server = entry as? PlayerServer { return server }
            guard let base = entry as? String, let members = groups[base] else { return nil }
            let sorted = members.sorted { height($0.1) > height($1.1) }
            guard let best = sorted.first?.0 else { return nil }
            var seenSubs = Set<String>()
            let subs = members.flatMap { $0.0.subtitles }.filter { seenSubs.insert($0.url).inserted }
            let qualities = sorted.map { m in
                PlayerQuality(label: m.1, bitrate: 0, fps: nil, requiredMbps: 0, width: 0, height: height(m.1), url: m.0.url)
            }
            return PlayerServer(name: base, url: best.url, headers: best.headers, clearKey: best.clearKey,
                                qualities: qualities, subtitles: subs,
                                audioSources: best.audioSources,
                                healthScore: members.map { $0.0.healthScore }.max() ?? best.healthScore)
        }
    }

    private func applyServerMetadata(_ s: PlayerServer) {
        // Merge (never replace) so tracks gathered from other engines stay selectable and the
        // active "ext:N" index keeps pointing at the same file after a server switch.
        mergeSubtitles(s.subtitles, autoSelect: false)
        if !s.audioSources.isEmpty { audioSources = s.audioSources }
    }

    /// Servers that finished resolving after playback started (Android-style progressive list).
    /// They join the servers list and the automatic fallback chain; if playback had already
    /// failed on every earlier server, the first new one starts right away.
    func appendServers(_ incoming: [PlayerServer]) {
        guard !servers.isEmpty else { return }
        let known = Set(servers.map(\.url))
        let fresh = incoming.filter { !$0.url.isEmpty && !known.contains($0.url) }
        guard !fresh.isEmpty else { return }
        servers.append(contentsOf: fresh)
        if errorMessage != nil, let index = servers.firstIndex(where: { $0.url == fresh[0].url }) {
            errorMessage = nil
            loadServer(index: index, automatic: true)
        }
    }

    /// Adds subtitle tracks found later. When nothing usable is showing yet (or only a
    /// non-Arabic track), the first new Arabic track is selected automatically.
    func mergeSubtitles(_ incoming: [PlayerSubtitleTrack], autoSelect: Bool = true) {
        var seen = Set(subtitleTracks.map(\.url))
        let fresh = incoming.filter { $0.isAllowed && !$0.url.isEmpty && seen.insert($0.url).inserted }
        guard !fresh.isEmpty else { return }
        let start = subtitleTracks.count
        subtitleTracks.append(contentsOf: fresh)
        guard autoSelect, !servers.isEmpty else { return }
        let activeIsArabic: Bool = {
            guard let key = activeSubtitleKey, key.hasPrefix("ext:"), let i = Int(key.dropFirst(4)),
                  subtitleTracks.indices.contains(i) else { return false }
            return subtitleTracks[i].languageCode.lowercased() == "ar" && !subtitleCues.isEmpty
        }()
        if activeSubtitleKey?.hasPrefix("emb:") == true || activeIsArabic { return }
        if let arabic = subtitleTracks.indices.first(where: { $0 >= start && subtitleTracks[$0].languageCode.lowercased() == "ar" }) {
            setExternalSubtitle(index: arabic, automatic: true)
        } else if activeSubtitleKey == nil {
            setExternalSubtitle(index: preferredSubtitleIndex(), automatic: true)
        }
    }

    func loadServer(index: Int, automatic: Bool = false) {
        guard servers.indices.contains(index) else { return }
        if !automatic { cancelRecovery(); attemptedURLs = [] }
        currentServerIndex = index
        currentFallbackIndex = -1
        let s = servers[index]
        applyServerMetadata(s)
        let variants = s.qualities.filter { $0.url != nil }
        serverQualityVariants = variants.count > 1 ? variants : []
        let resume = duration > 0 ? currentTime : 0
        load(url: s.url, headers: s.headers, startAt: resume)
        if activeSubtitleKey == nil, !subtitleTracks.isEmpty { setExternalSubtitle(index: preferredSubtitleIndex(), automatic: true) }
    }

    func playFallback(index: Int, automatic: Bool = false) {
        guard fallbackServers.indices.contains(index) else { return }
        if !automatic { cancelRecovery(); attemptedURLs = [] }
        currentFallbackIndex = index
        serverQualityVariants = []
        let f = fallbackServers[index]
        let resume = duration > 0 ? currentTime : 0
        load(url: f.url, headers: f.headers, startAt: resume)
    }

    private func preferredSubtitleIndex() -> Int {
        subtitleTracks.indices.first(where: {
            subtitleTracks[$0].languageCode.lowercased() == "ar" && !failedSubtitleURLs.contains(subtitleTracks[$0].url)
        }) ?? subtitleTracks.indices.first(where: { !failedSubtitleURLs.contains(subtitleTracks[$0].url) }) ?? 0
    }

    // MARK: Loading

    func load(url: String, headers: [String: String], startAt: Double = 0) {
        cleanupPlaybackOnly()
        errorMessage = nil
        isBuffering = true
        currentTime = 0
        duration = 0
        bufferedTime = 0
        qualities = serverQualityVariants.isEmpty ? [kAutoQuality] : [kAutoQuality] + serverQualityVariants
        currentQualityIndex = 0
        embeddedAudio = []
        embeddedSubtitles = []
        audibleGroup = nil
        legibleGroup = nil
        if activeSubtitleKey?.hasPrefix("emb:") == true { activeSubtitleKey = nil }
        guard let validUrl = URL(string: url) else { handleFailure("رابط البث غير صالح"); return }
        currentURL = url
        currentHeaders = headers
        attemptedURLs.insert(url)
        var options: [String: Any] = [:]
        if !headers.isEmpty { options["AVURLAssetHTTPHeaderFieldsKey"] = headers }
        let asset = AVURLAsset(url: validUrl, options: options.isEmpty ? nil : options)
        let item = AVPlayerItem(asset: asset)
        item.preferredForwardBufferDuration = 12
        player.replaceCurrentItem(with: item)
        setupObservers(for: item)
        if startAt > 1 { player.seek(to: CMTime(seconds: startAt, preferredTimescale: 600)) }
        player.play()
        loadQualities(url: url, headers: headers)
        if currentAudioIndex >= 0 { setAudio(index: currentAudioIndex) }
    }

    private func setupObservers(for item: AVPlayerItem) {
        item.publisher(for: \.status).receive(on: RunLoop.main).sink { [weak self] status in
            guard let self else { return }
            switch status {
            case .readyToPlay:
                self.isBuffering = false
                self.loadEmbeddedTracks(for: item)
            case .failed:
                self.handleFailure(item.error?.localizedDescription ?? "خطأ تقني في التشغيل")
            default: break
            }
        }.store(in: &cancellables)

        item.publisher(for: \.duration).receive(on: RunLoop.main).sink { [weak self] d in
            let s = d.seconds
            self?.duration = (s.isNaN || s.isInfinite) ? 0 : s
        }.store(in: &cancellables)

        item.publisher(for: \.loadedTimeRanges).receive(on: RunLoop.main).sink { [weak self] ranges in
            guard let self, let r = ranges.first?.timeRangeValue else { return }
            let end = CMTimeGetSeconds(CMTimeRangeGetEnd(r))
            self.bufferedTime = end.isFinite ? end : 0
        }.store(in: &cancellables)

        player.publisher(for: \.timeControlStatus).receive(on: RunLoop.main).sink { [weak self] status in
            guard let self else { return }
            self.isPlaying = (status == .playing)
            self.isBuffering = (status == .waitingToPlayAtSpecifiedRate)
            if status == .playing {
                // Playback recovered: clear the chain so a later failure starts fresh.
                self.isRecovering = false
                self.errorDetail = nil
                self.attemptedURLs = [self.currentURL]
                self.audioPlayer?.rate = self.audioSpeed
            } else if status == .paused {
                self.audioPlayer?.pause()
            }
        }.store(in: &cancellables)

        NotificationCenter.default.publisher(for: .AVPlayerItemPlaybackStalled, object: item).receive(on: RunLoop.main).sink { [weak self] _ in
            self?.isBuffering = true
        }.store(in: &cancellables)

        NotificationCenter.default.publisher(for: .AVPlayerItemFailedToPlayToEndTime, object: item).receive(on: RunLoop.main).sink { [weak self] note in
            let err = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            self?.handleFailure(err?.localizedDescription ?? "توقف البث بشكل غير متوقع")
        }.store(in: &cancellables)

        timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.25, preferredTimescale: 600), queue: .main) { [weak self] time in
            Task { @MainActor in
                guard let self else { return }
                self.currentTime = time.seconds
                self.updateSubtitle(at: time.seconds)
                self.syncExternalAudio()
            }
        }
    }

    // MARK: Fallback chain (Android: wait 2.5s, walk fallback servers, then backup/original)

    private func handleFailure(_ message: String) {
        errorDetail = message
        isBuffering = false
        recoveryTask?.cancel()
        isRecovering = true
        recoveryTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            guard !Task.isCancelled else { return }
            self?.advanceRecovery()
        }
    }

    private func advanceRecovery() {
        if let next = fallbackServers.indices.first(where: { $0 > currentFallbackIndex && !attemptedURLs.contains(fallbackServers[$0].url) }) {
            playFallback(index: next, automatic: true)
            return
        }
        if let next = servers.indices.first(where: { !attemptedURLs.contains(servers[$0].url) }) {
            loadServer(index: next, automatic: true)
            return
        }
        isRecovering = false
        errorMessage = errorDetail ?? "تعذر تشغيل البث"
    }

    private func cancelRecovery() {
        recoveryTask?.cancel()
        recoveryTask = nil
        isRecovering = false
    }

    func retry() {
        attemptedURLs = []
        errorMessage = nil
        errorDetail = nil
        if currentFallbackIndex >= 0 { playFallback(index: currentFallbackIndex) } else { loadServer(index: currentServerIndex) }
    }

    func showError(_ message: String) {
        errorMessage = message
        isBuffering = false
    }

    // MARK: Quality (real HLS master variants)

    private func loadQualities(url: String, headers: [String: String]) {
        qualityTask?.cancel()
        guard serverQualityVariants.isEmpty else { return }
        let lower = url.lowercased()
        guard lower.contains(".m3u8") || lower.contains(".txt") || lower.contains("m3u") || lower.contains("playlist") else { return }
        qualityTask = Task { [weak self] in
            guard let u = URL(string: url) else { return }
            var request = URLRequest(url: u, timeoutInterval: 12)
            for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
            guard let result = try? await URLSession.shared.data(for: request),
                  let text = String(data: result.0, encoding: .utf8), text.contains("#EXT-X-STREAM-INF") else { return }
            let variants = Self.parseMaster(text)
            guard !Task.isCancelled, let self, self.currentURL == url, !variants.isEmpty else { return }
            self.qualities = [kAutoQuality] + variants
            self.currentQualityIndex = 0
        }
    }

    nonisolated static func parseMaster(_ text: String) -> [PlayerQuality] {
        var byHeight: [Int: PlayerQuality] = [:]
        for line in text.components(separatedBy: .newlines) where line.hasPrefix("#EXT-X-STREAM-INF:") {
            let attrs = String(line.dropFirst("#EXT-X-STREAM-INF:".count))
            func attr(_ name: String) -> String? {
                guard let range = attrs.range(of: "(^|,)\(name)=([^,]+)", options: .regularExpression) else { return nil }
                let match = String(attrs[range])
                return match.components(separatedBy: "=").dropFirst().joined(separator: "=").trimmingCharacters(in: CharacterSet(charactersIn: "\","))
            }
            let bandwidth = Double(attr("AVERAGE-BANDWIDTH") ?? attr("BANDWIDTH") ?? "") ?? 0
            let resolution = attr("RESOLUTION")?.lowercased().split(separator: "x").compactMap { Int($0) } ?? []
            let width = resolution.count == 2 ? resolution[0] : 0
            let height = resolution.count == 2 ? resolution[1] : 0
            let fps = Double(attr("FRAME-RATE") ?? "").map { Int($0.rounded()) }
            guard height > 0 || bandwidth > 0 else { continue }
            let key = height > 0 ? height : Int(bandwidth)
            let label = height > 0 ? "\(height)p" : String(format: "%.1f Mbps", bandwidth / 1_000_000)
            let q = PlayerQuality(label: label, bitrate: bandwidth, fps: fps, requiredMbps: bandwidth / 1_000_000, width: width, height: height)
            if let existing = byHeight[key], existing.bitrate >= bandwidth { continue }
            byHeight[key] = q
        }
        return byHeight.values.sorted { $0.height == $1.height ? $0.bitrate > $1.bitrate : $0.height > $1.height }
    }

    func setQuality(index: Int) {
        guard qualities.indices.contains(index) else { return }
        if !serverQualityVariants.isEmpty, currentFallbackIndex < 0, servers.indices.contains(currentServerIndex) {
            // Provider gave one URL per quality: switch stream and keep the position.
            let server = servers[currentServerIndex]
            let target = qualities[index].url ?? server.url
            guard target != currentURL else { currentQualityIndex = index; return }
            let resume = duration > 0 ? currentTime : 0
            load(url: target, headers: server.headers, startAt: resume)
            currentQualityIndex = index
            return
        }
        guard let item = player.currentItem else { return }
        currentQualityIndex = index
        let q = qualities[index]
        if q.bitrate <= 0 && q.height <= 0 {
            item.preferredPeakBitRate = 0
            item.preferredMaximumResolution = .zero
        } else {
            item.preferredPeakBitRate = q.bitrate * 1.15
            item.preferredMaximumResolution = q.height > 0 ? CGSize(width: max(q.width, q.height * 16 / 9), height: q.height) : .zero
        }
    }

    // MARK: Embedded audio / subtitle tracks

    private func loadEmbeddedTracks(for item: AVPlayerItem) {
        tracksTask?.cancel()
        let asset = item.asset
        tracksTask = Task { [weak self] in
            let audible = try? await asset.loadMediaSelectionGroup(for: .audible)
            let legible = try? await asset.loadMediaSelectionGroup(for: .legible)
            guard !Task.isCancelled, let self, self.player.currentItem === item else { return }
            self.audibleGroup = audible
            self.legibleGroup = legible
            self.embeddedAudio = (audible?.options ?? []).map {
                PlayerMediaOption(name: $0.displayName, languageCode: $0.extendedLanguageTag ?? $0.locale?.identifier ?? "", option: $0)
            }
            if let audible, let selected = item.currentMediaSelection.selectedMediaOption(in: audible),
               let idx = audible.options.firstIndex(of: selected) {
                self.currentEmbeddedAudioIndex = idx
            } else {
                self.currentEmbeddedAudioIndex = 0
            }
            self.embeddedSubtitles = (legible?.options ?? []).filter { !$0.hasMediaCharacteristic(.containsOnlyForcedSubtitles) }.map {
                PlayerMediaOption(name: $0.displayName, languageCode: $0.extendedLanguageTag ?? $0.locale?.identifier ?? "", option: $0)
            }
            // External subtitles are drawn by us; keep the native renderer off unless chosen.
            if let legible, self.activeSubtitleKey?.hasPrefix("emb:") != true, legible.allowsEmptySelection {
                item.select(nil, in: legible)
            }
        }
    }

    func setEmbeddedAudio(index: Int) {
        guard let group = audibleGroup, embeddedAudio.indices.contains(index) else { return }
        player.currentItem?.select(embeddedAudio[index].option, in: group)
        currentEmbeddedAudioIndex = index
    }

    // MARK: Subtitles

    func turnOffSubtitles() {
        resetExternalSubtitle()
        if let group = legibleGroup, group.allowsEmptySelection { player.currentItem?.select(nil, in: group) }
        activeSubtitleKey = nil
    }

    func setEmbeddedSubtitle(index: Int) {
        guard let group = legibleGroup, embeddedSubtitles.indices.contains(index) else { return }
        resetExternalSubtitle()
        player.currentItem?.select(embeddedSubtitles[index].option, in: group)
        activeSubtitleKey = "emb:\(index)"
    }

    /// A subtitle the user added (direct link or imported file): listed and shown at once.
    func addExternalSubtitle(_ track: PlayerSubtitleTrack) {
        if let existing = subtitleTracks.firstIndex(where: { $0.url == track.url }) {
            setExternalSubtitle(index: existing); return
        }
        subtitleTracks.append(track)
        setExternalSubtitle(index: subtitleTracks.count - 1)
    }

    func setExternalSubtitle(index: Int, automatic: Bool = false) {
        resetExternalSubtitle()
        guard subtitleTracks.indices.contains(index) else { activeSubtitleKey = nil; return }
        if let group = legibleGroup, group.allowsEmptySelection { player.currentItem?.select(nil, in: group) }
        activeSubtitleKey = "ext:\(index)"
        let selectionID = subtitleSelectionID
        let track = subtitleTracks[index]
        subtitleLoadTask = Task { [weak self] in
            await self?.loadSubtitle(track, index: index, automatic: automatic, selectionID: selectionID)
        }
    }

    /// Kept for callers that used the old API (-1 turns subtitles off).
    func setSubtitle(index: Int) {
        if index < 0 { turnOffSubtitles() } else { setExternalSubtitle(index: index) }
    }

    private func resetExternalSubtitle() {
        subtitleLoadTask?.cancel()
        subtitleLoadTask = nil
        subtitleSelectionID = UUID()
        subtitleCues = []
        activeSubtitleText = ""
    }

    func setSubtitleDelay(_ value: Double) {
        subtitleDelay = min(10, max(-10, value))
        updateSubtitle(at: currentTime)
    }

    func setAppearance(_ value: SubtitleAppearanceIOS) {
        appearance = value
        value.save()
    }

    private func loadSubtitle(_ track: PlayerSubtitleTrack, index: Int, automatic: Bool, selectionID: UUID) async {
        guard let url = URL(string: track.url) else { return }
        var cues: [SubtitleCue] = []
        do {
            var source = try await Self.fetchSubtitleText(url: url, headers: track.headers)
            if source.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("#EXTM3U") {
                // HLS subtitle playlist: follow it to the real WebVTT segments.
                source = try await Self.expandSubtitlePlaylist(source, url: url, headers: track.headers, language: track.languageCode)
            }
            cues = Self.parseSubtitleCues(source)
        } catch {
            print("APiX subtitle load failed: \(error.localizedDescription)")
        }
        guard !Task.isCancelled, selectionID == subtitleSelectionID else { return }
        subtitleCues = cues
        updateSubtitle(at: currentTime)
        guard cues.isEmpty else { return }
        // The file was empty, unreadable or not a subtitle at all: never leave an "Arabic 1"
        // selected that shows nothing; move on to the next track of the same language.
        failedSubtitleURLs.insert(track.url)
        activeSubtitleText = ""
        let language = track.languageCode.lowercased()
        let next = subtitleTracks.indices.first(where: {
            $0 != index && subtitleTracks[$0].languageCode.lowercased() == language && !failedSubtitleURLs.contains(subtitleTracks[$0].url)
        })
        if let next, automatic || language == "ar" {
            setExternalSubtitle(index: next, automatic: true)
        }
    }

    nonisolated private static func fetchSubtitleText(url: URL, headers: [String: String]) async throws -> String {
        let data: Data
        if url.isFileURL {
            data = try Data(contentsOf: url)
        } else {
            var request = URLRequest(url: url, timeoutInterval: 20)
            for (key, value) in headers { request.setValue(value, forHTTPHeaderField: key) }
            request.setValue("*/*", forHTTPHeaderField: "Accept")
            let (body, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode else {
                throw URLError(.badServerResponse)
            }
            data = body
        }
        return decodeSubtitleData(gunzipIfNeeded(data))
    }

    /// Arabic subtitles are very often Windows-1256, not UTF-8. UTF-16 is tried only with a
    /// byte-order mark: decoding any even-length file as UTF-16 "succeeds" with garbage, which
    /// is what made the first Arabic track show nothing.
    nonisolated private static func decodeSubtitleData(_ data: Data) -> String {
        let bytes = [UInt8](data.prefix(2))
        if bytes.count == 2, (bytes[0] == 0xFF && bytes[1] == 0xFE) || (bytes[0] == 0xFE && bytes[1] == 0xFF),
           let text = String(data: data, encoding: .utf16) {
            return text
        }
        if let text = String(data: data, encoding: .utf8) { return text }
        let windows1256 = CFStringConvertEncodingToNSStringEncoding(
            CFStringConvertIANACharSetNameToEncoding("windows-1256" as CFString)
        )
        if let text = String(data: data, encoding: String.Encoding(rawValue: windows1256)) { return text }
        return String(data: data, encoding: .isoLatin1) ?? ""
    }

    /// Some providers serve `.srt.gz` without Content-Encoding.
    nonisolated private static func gunzipIfNeeded(_ data: Data) -> Data {
        let b = [UInt8](data.prefix(10))
        guard b.count == 10, b[0] == 0x1F, b[1] == 0x8B, b[2] == 8 else { return data }
        let flags = b[3]
        var offset = 10
        let all = [UInt8](data)
        if flags & 0x04 != 0, all.count > offset + 2 { offset += 2 + Int(all[offset]) + Int(all[offset + 1]) << 8 }
        if flags & 0x08 != 0 { while offset < all.count && all[offset] != 0 { offset += 1 }; offset += 1 }
        if flags & 0x10 != 0 { while offset < all.count && all[offset] != 0 { offset += 1 }; offset += 1 }
        if flags & 0x02 != 0 { offset += 2 }
        guard offset < all.count - 8 else { return data }
        let deflated = Data(all[offset..<(all.count - 8)]) as NSData
        return (try? deflated.decompressed(using: .zlib) as Data) ?? data
    }

    nonisolated private static func expandSubtitlePlaylist(_ text: String, url: URL, headers: [String: String], language: String) async throws -> String {
        var playlist = text
        var base = url
        if playlist.contains("#EXT-X-MEDIA") {
            // Master playlist: pick the SUBTITLES rendition of the wanted language.
            let lines = playlist.components(separatedBy: .newlines).filter { $0.hasPrefix("#EXT-X-MEDIA") && $0.contains("TYPE=SUBTITLES") }
            func uri(_ line: String) -> String? {
                guard let r = line.range(of: "URI=\"[^\"]+\"", options: .regularExpression) else { return nil }
                return String(line[r].dropFirst(5).dropLast())
            }
            let wanted = lines.first(where: { $0.range(of: "LANGUAGE=\"\(language)", options: [.caseInsensitive, .regularExpression]) != nil }) ?? lines.first
            guard let line = wanted, let raw = uri(line), let child = URL(string: raw, relativeTo: base)?.absoluteURL else { return "" }
            playlist = try await fetchSubtitleText(url: child, headers: headers)
            base = child
        }
        let segments = playlist.components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty && !$0.hasPrefix("#") }
            .compactMap { URL(string: $0, relativeTo: base)?.absoluteURL }
        guard !segments.isEmpty else { return "" }
        var parts = [String](repeating: "", count: min(segments.count, 400))
        try await withThrowingTaskGroup(of: (Int, String).self) { group in
            var nextIndex = 0
            func addNext() {
                guard nextIndex < parts.count else { return }
                let i = nextIndex
                let segment = segments[i]
                group.addTask { (i, (try? await Self.fetchSubtitleText(url: segment, headers: headers)) ?? "") }
                nextIndex += 1
            }
            for _ in 0..<6 { addNext() }
            while let (i, body) = try await group.next() {
                parts[i] = body
                addNext()
            }
        }
        return parts.joined(separator: "\n\n")
    }

    private func updateSubtitle(at time: Double) {
        guard time.isFinite, activeSubtitleKey?.hasPrefix("ext:") == true else { activeSubtitleText = ""; return }
        let t = time - subtitleDelay
        activeSubtitleText = subtitleCues.first(where: { t >= $0.start && t <= $0.end })?.text ?? ""
    }

    private static func parseSubtitleCues(_ source: String) -> [SubtitleCue] {
        let normalized = source
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .replacingOccurrences(of: "\u{feff}", with: "")
        if normalized.localizedCaseInsensitiveContains("[Events]") {
            return parseASSCues(normalized)
        }
        let blocks = normalized.components(separatedBy: "\n\n")
        var cues: [SubtitleCue] = []
        for block in blocks {
            let lines = block.split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
            guard let timeIndex = lines.firstIndex(where: { $0.contains("-->") }) else { continue }
            let timing = lines[timeIndex].components(separatedBy: "-->")
            guard timing.count == 2,
                  let start = parseSubtitleTime(timing[0]),
                  let end = parseSubtitleTime(timing[1]),
                  end > start else { continue }
            let text = lines.dropFirst(timeIndex + 1).joined(separator: "\n")
                .replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
                .replacingOccurrences(of: "&amp;", with: "&")
                .replacingOccurrences(of: "&lt;", with: "<")
                .replacingOccurrences(of: "&gt;", with: ">")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if !text.isEmpty { cues.append(SubtitleCue(start: start, end: end, text: text)) }
        }
        return cues.sorted { $0.start < $1.start }
    }

    private static func parseASSCues(_ source: String) -> [SubtitleCue] {
        let lines = source.components(separatedBy: "\n")
        var format = ["Layer", "Start", "End", "Style", "Name", "MarginL", "MarginR", "MarginV", "Effect", "Text"]
        var cues: [SubtitleCue] = []
        var inEvents = false
        for rawLine in lines {
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.hasPrefix("[") {
                inEvents = line.caseInsensitiveCompare("[Events]") == .orderedSame
                continue
            }
            guard inEvents else { continue }
            if line.lowercased().hasPrefix("format:") {
                format = line.dropFirst("format:".count).split(separator: ",").map {
                    $0.trimmingCharacters(in: .whitespacesAndNewlines)
                }
                continue
            }
            guard line.lowercased().hasPrefix("dialogue:") else { continue }
            let payload = String(line.dropFirst("dialogue:".count))
            let values = payload.split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            guard let startIndex = format.firstIndex(where: { $0.caseInsensitiveCompare("Start") == .orderedSame }),
                  let endIndex = format.firstIndex(where: { $0.caseInsensitiveCompare("End") == .orderedSame }),
                  let textIndex = format.firstIndex(where: { $0.caseInsensitiveCompare("Text") == .orderedSame }),
                  values.count > max(startIndex, max(endIndex, textIndex)),
                  let start = parseSubtitleTime(values[startIndex]),
                  let end = parseSubtitleTime(values[endIndex]),
                  end > start else { continue }
            var text = values.dropFirst(textIndex).joined(separator: ",")
            text = text.replacingOccurrences(of: "\\N", with: "\n")
                .replacingOccurrences(of: "\\n", with: "\n")
                .replacingOccurrences(of: "\\h", with: " ")
                .replacingOccurrences(of: "\\{[^}]*\\}", with: "", options: .regularExpression)
                .replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if !text.isEmpty { cues.append(SubtitleCue(start: start, end: end, text: text)) }
        }
        return cues.sorted { $0.start < $1.start }
    }

    private static func parseSubtitleTime(_ raw: String) -> Double? {
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: CharacterSet(charactersIn: " \t")).first ?? raw
        let parts = value.replacingOccurrences(of: ",", with: ".").split(separator: ":")
        guard parts.count == 2 || parts.count == 3 else { return nil }
        let hours = parts.count == 3 ? (Double(String(parts[0])) ?? 0) : 0
        let minutes = Double(String(parts[parts.count - 2])) ?? 0
        let seconds = Double(String(parts.last ?? "0")) ?? 0
        return hours * 3600 + minutes * 60 + seconds
    }

    // MARK: External audio sources (Android merges them; here a synced second player)

    func setAudio(index: Int) {
        audioPlayer?.pause()
        audioPlayer = nil
        guard audioSources.indices.contains(index), let url = URL(string: audioSources[index].url) else {
            currentAudioIndex = -1
            player.isMuted = false
            return
        }
        currentAudioIndex = index
        var options: [String: Any] = [:]
        if !currentHeaders.isEmpty { options["AVURLAssetHTTPHeaderFieldsKey"] = currentHeaders }
        let item = AVPlayerItem(asset: AVURLAsset(url: url, options: options.isEmpty ? nil : options))
        let ap = AVPlayer(playerItem: item)
        ap.automaticallyWaitsToMinimizeStalling = true
        audioPlayer = ap
        player.isMuted = true
        if duration > 0 { ap.seek(to: player.currentTime()) }
        if isPlaying { ap.playImmediately(atRate: audioSpeed) }
    }

    func useOriginalAudio() { setAudio(index: -1) }

    func setAudioSpeed(_ value: Float) {
        audioSpeed = min(3.0, max(0.25, (value / 0.05).rounded() * 0.05))
        if let ap = audioPlayer, isPlaying { ap.rate = audioSpeed }
    }

    private func syncExternalAudio() {
        guard let ap = audioPlayer, duration > 0, isPlaying else { return }
        let drift = abs(ap.currentTime().seconds - player.currentTime().seconds)
        if audioSpeed == 1.0, drift.isFinite, drift > 0.35 {
            ap.seek(to: player.currentTime(), toleranceBefore: .zero, toleranceAfter: .zero)
        }
    }

    // MARK: Transport

    func cycleDisplayMode() { displayMode.cycle() }
    func togglePlay() { player.timeControlStatus == .playing ? player.pause() : player.play() }
    func seek(by seconds: Double) {
        guard duration > 0 else { return }
        let target = max(0, min(currentTime + seconds, duration))
        seekTo(seconds: target)
    }
    func seekTo(fraction: Double) { guard duration > 0 else { return }; seekTo(seconds: duration * fraction) }
    private func seekTo(seconds target: Double) {
        let time = CMTime(seconds: target, preferredTimescale: 600)
        player.seek(to: time) { [weak self] _ in Task { @MainActor in self?.currentTime = target } }
        audioPlayer?.seek(to: time)
    }

    // MARK: Picture in Picture

    func attach(layer: AVPlayerLayer) {
        guard playerLayer !== layer else { return }
        playerLayer = layer
        guard AVPictureInPictureController.isPictureInPictureSupported() else { return }
        let controller = AVPictureInPictureController(playerLayer: layer)
        controller?.delegate = self
        #if !os(tvOS)
        controller?.canStartPictureInPictureAutomaticallyFromInline = true
        #endif
        pipController = controller
    }

    func togglePiP() {
        guard let pip = pipController else { return }
        if pip.isPictureInPictureActive { pip.stopPictureInPicture() } else { pip.startPictureInPicture() }
    }

    var isPiPSupported: Bool { AVPictureInPictureController.isPictureInPictureSupported() }

    nonisolated func pictureInPictureControllerDidStartPictureInPicture(_ controller: AVPictureInPictureController) {
        Task { @MainActor in self.isPiPActive = true }
    }
    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
        Task { @MainActor in self.isPiPActive = false }
    }

    // MARK: Cleanup

    func cleanupPlaybackOnly() {
        if let observer = timeObserver { player.removeTimeObserver(observer); timeObserver = nil }
        cancellables.removeAll()
        qualityTask?.cancel()
        tracksTask?.cancel()
        player.pause()
        audioPlayer?.pause()
        player.replaceCurrentItem(with: nil)
    }

    func cleanupAll() {
        subtitleLoadTask?.cancel()
        subtitleLoadTask = nil
        cancelRecovery()
        if pipController?.isPictureInPictureActive == true { pipController?.stopPictureInPicture() }
        audioPlayer = nil
        cleanupPlaybackOnly()
    }
}

final class PlayerUIView: UIView {
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    override class var layerClass: AnyClass { AVPlayerLayer.self }
}

struct PlayerVideoLayer: UIViewRepresentable {
    let player: AVPlayer
    let gravity: AVLayerVideoGravity
    var onLayer: (@MainActor (AVPlayerLayer) -> Void)? = nil
    func makeUIView(context: Context) -> PlayerUIView {
        let v = PlayerUIView()
        v.backgroundColor = .black
        v.playerLayer.player = player
        v.playerLayer.videoGravity = gravity
        onLayer?(v.playerLayer)
        return v
    }
    func updateUIView(_ uiView: PlayerUIView, context: Context) {
        uiView.playerLayer.player = player
        if uiView.playerLayer.videoGravity != gravity {
            CATransaction.begin()
            CATransaction.setAnimationDuration(0.2)
            uiView.playerLayer.videoGravity = gravity
            CATransaction.commit()
        }
    }
}

// MARK: - Player screen

struct NativePlayerView: View {
    let channel: Channel
    var preloadedServers: [PlayerServer] = []
    var preloadedSubtitles: [PlayerSubtitleTrack] = []
    /// Sibling channels of the same package, shown in the channels drawer like Android.
    var packageChannels: [Channel] = []
    /// Movies/series: servers and subtitles that keep arriving after playback started.
    var feed: MediaPlaybackFeed? = nil
    /// Movies/series: where the watched position is saved for the history card's progress bar.
    var progressKey: String? = nil

    @Environment(\.dismiss) private var dismiss
    @StateObject private var viewModel = NativePlayerCoordinator()
    @ObservedObject private var hdr = HdrSettingsIOS.shared
    @State private var activeChannel: Channel?
    @State private var showControls = true
    @State private var hideTimer: Timer?
    @State private var isResolving = false
    @State private var showTrackDialog = false
    @State private var showServerDialog = false
    @State private var showFallbackDialog = false
    @State private var showSubtitleDialog = false
    @State private var showAudioDialog = false
    @State private var showSpeedDialog = false
    @State private var showErrorDialog = false
    @State private var showChannelsDrawer = false

    private var current: Channel { activeChannel ?? channel }
    private var anyDialog: Bool {
        showTrackDialog || showServerDialog || showFallbackDialog || showSubtitleDialog || showAudioDialog || showSpeedDialog || showErrorDialog || showChannelsDrawer
    }
    private var switchableChannels: [Channel] {
        packageChannels.filter { ch in
            let url = ch.playbackURL ?? ch.externalUrl ?? ""
            return !ch.usesWebView || OkRuStreamResolverIOS.isLiveURL(url)
        }
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            PlayerVideoLayer(player: viewModel.player, gravity: viewModel.displayMode.gravity, onLayer: { viewModel.attach(layer: $0) })
                .ignoresSafeArea()
                .zIndex(0)

            Color.clear
                .contentShape(Rectangle())
                .ignoresSafeArea()
                .onTapGesture { toggleControls() }
                #if os(tvOS)
                // With the controls hidden this layer holds focus, so the remote can wake them.
                .focusable(!showControls)
                .onMoveCommand { _ in toggleControls() }
                #endif
                .zIndex(0.5)

            if hdr.active { HdrColorLayerIOS().zIndex(0.8) }

            subtitleLayer.zIndex(1)

            if let logo = viewModel.logo, let url = URL(string: logo.url ?? "") {
                logoLayer(logo, url: url).allowsHitTesting(false).zIndex(1.2)
            }

            if (viewModel.isBuffering || viewModel.isRecovering) && viewModel.errorMessage == nil && !isResolving {
                ProgressView().progressViewStyle(.circular).tint(PlayerPalette.mediumRed).scaleEffect(1.6).allowsHitTesting(false).zIndex(1.5)
            }
            if isResolving {
                Color.black.opacity(0.6).ignoresSafeArea().zIndex(1.6)
                ProgressView().tint(PlayerPalette.mediumRed).scaleEffect(1.6).zIndex(1.7)
            }
            if let error = viewModel.errorMessage {
                errorLayer(error).zIndex(2)
            }
            if showControls && viewModel.errorMessage == nil && !isResolving {
                controlsLayer.transition(.opacity.animation(.easeInOut(duration: 0.2))).zIndex(2.5)
            }
            dialogsLayer.zIndex(3)
        }
        .apixStatusBarHidden()
        .persistentSystemOverlays(.hidden)
        #if os(tvOS)
        // Siri Remote: Play/Pause toggles playback; any direction shows the controls.
        .onPlayPauseCommand { viewModel.togglePlay(); if !showControls { toggleControls() } else { resetTimer() } }
        #endif
        .onAppear { forceLandscape(); resetTimer() }
        .onDisappear {
            if let progressKey {
                MediaProgressStoreIOS.save(key: progressKey, position: viewModel.currentTime, duration: viewModel.duration)
            }
            forcePortrait(); viewModel.cleanupAll(); hideTimer?.invalidate()
        }
        .task { await resolveAndPlay(current) }
        .task { await hdr.refresh() }
        .onReceive(feed?.$servers.eraseToAnyPublisher() ?? Empty().eraseToAnyPublisher()) { viewModel.appendServers($0) }
        .onReceive(feed?.$subtitles.eraseToAnyPublisher() ?? Empty().eraseToAnyPublisher()) { viewModel.mergeSubtitles($0) }
        .onChange(of: anyDialog) { open in
            if open { hideTimer?.invalidate() } else { resetTimer() }
        }
    }

    // MARK: Layers

    private var subtitleLayer: some View {
        GeometryReader { geo in
            if !viewModel.activeSubtitleText.isEmpty && viewModel.errorMessage == nil {
                let a = viewModel.appearance
                let fontSize = geo.size.height * 0.0533 * CGFloat(min(200, max(50, a.size))) / 100
                let bottom = geo.size.height * CGFloat(min(45, max(0, a.position))) / 100
                VStack {
                    Spacer()
                    OutlinedSubtitleText(text: viewModel.activeSubtitleText, fontSize: fontSize, color: a.swiftUIColor)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(a.background ? Color.black.opacity(Double(min(100, max(0, a.opacity))) / 100) : Color.clear)
                        .clipShape(RoundedRectangle(cornerRadius: 4))
                        .padding(.horizontal, 48)
                        .padding(.bottom, bottom)
                }
                .frame(width: geo.size.width, height: geo.size.height)
            }
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    private func logoLayer(_ logo: LogoOverlayConfig, url: URL) -> some View {
        let alignment: Alignment
        switch logo.position ?? "top-right" {
        case "top-left": alignment = .topLeading
        case "bottom-left": alignment = .bottomLeading
        case "bottom-right": alignment = .bottomTrailing
        default: alignment = .topTrailing
        }
        let ox = CGFloat(logo.offsetX ?? 16)
        let oy = CGFloat(logo.offsetY ?? 16)
        return AsyncImage(url: url) { image in
            image.resizable().scaledToFit()
        } placeholder: { Color.clear }
        .frame(width: CGFloat(logo.width ?? 80), height: CGFloat(logo.height ?? 40))
        .opacity(logo.opacity ?? 1)
        .padding(EdgeInsets(top: oy, leading: ox, bottom: oy, trailing: ox))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: alignment)
    }

    private func errorLayer(_ error: String) -> some View {
        ZStack {
            Color.black.opacity(0.9).ignoresSafeArea()
            VStack(spacing: 16) {
                Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 56)).foregroundColor(PlayerPalette.red)
                Text(error).foregroundColor(.white).font(.system(size: 15, weight: .bold)).multilineTextAlignment(.center).padding(.horizontal, 32)
                HStack(spacing: 14) {
                    Button { viewModel.retry() } label: {
                        Text("إعادة المحاولة").font(.system(size: 14, weight: .bold)).foregroundColor(.black)
                            .padding(.horizontal, 22).padding(.vertical, 10).background(PlayerPalette.gold).clipShape(Capsule())
                    }
                    Button { viewModel.player.pause(); dismiss() } label: {
                        Text("رجوع").font(.system(size: 14, weight: .bold)).foregroundColor(.white)
                            .padding(.horizontal, 22).padding(.vertical, 10).background(Color.white.opacity(0.12)).clipShape(Capsule())
                    }
                }
            }
        }
    }

    private var controlsLayer: some View {
        ZStack {
            VStack(spacing: 0) {
                HStack {
                    PlayerIconButton(type: .back, size: 36) { viewModel.player.pause(); dismiss() }
                    Spacer()
                    Text(viewModel.title.isEmpty ? current.name : viewModel.title)
                        .font(.system(size: 16, weight: .bold)).foregroundColor(.white).lineLimit(1)
                        .frame(maxWidth: 300, alignment: .trailing)
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
                .background(LinearGradient(colors: [.black.opacity(0.7), .clear], startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .top))

                Spacer()

                VStack(spacing: 4) {
                    HStack(spacing: 8) {
                        Text(formatTime(viewModel.currentTime))
                            .font(.system(size: 14)).foregroundColor(.white).lineLimit(1)
                        CinematicProgressBar(position: viewModel.currentTime, buffered: viewModel.bufferedTime, duration: viewModel.duration) { fraction in
                            viewModel.seekTo(fraction: fraction)
                            resetTimer()
                        }
                        Text(formatTime(viewModel.duration))
                            .font(.system(size: 14)).foregroundColor(.white).lineLimit(1)
                    }
                    HStack {
                        HStack(spacing: 16) {
                            PlayerIconButton(type: .rewind, size: 38) { viewModel.seek(by: -10); resetTimer() }
                            PlayerIconButton(type: viewModel.isPlaying ? .pause : .play, size: 44) { viewModel.togglePlay(); resetTimer() }
                            PlayerIconButton(type: .forward, size: 38) { viewModel.seek(by: 10); resetTimer() }
                        }
                        Spacer()
                        HStack(spacing: 12) {
                            if viewModel.errorDetail != nil {
                                PlayerImageButton(systemName: "info.circle.fill", size: 28) { showErrorDialog = true }
                            }
                            if !viewModel.audioSources.isEmpty {
                                PlayerImageButton(systemName: "music.note", size: 32) { showAudioDialog = true }
                            }
                            if viewModel.servers.count > 1 {
                                // Android uses a network-tower icon for the servers button.
                                PlayerImageButton(systemName: "antenna.radiowaves.left.and.right", size: 32) { showServerDialog = true }
                            }
                            if !viewModel.fallbackServers.isEmpty {
                                PlayerImageButton(systemName: "arrow.triangle.branch", size: 30) { showFallbackDialog = true }
                            }
                            if switchableChannels.count > 1 {
                                PlayerImageButton(systemName: "tv", size: 32) { withAnimation(.easeOut(duration: 0.25)) { showChannelsDrawer = true } }
                            }
                            if !viewModel.subtitleTracks.isEmpty || !viewModel.embeddedSubtitles.isEmpty {
                                PlayerImageButton(systemName: "captions.bubble", size: 32) { showSubtitleDialog = true }
                            }
                            if hdr.buttonEnabled {
                                HdrToggleButtonIOS(on: hdr.userOn, size: 32) { hdr.toggle(); resetTimer() }
                            }
                            PlayerIconButton(type: .settings, size: 32) { showTrackDialog = true }
                            if current.lockAspectRatio != true {
                                PlayerIconButton(type: .resize, size: 32) { viewModel.cycleDisplayMode(); resetTimer() }
                            }
                            if viewModel.isPiPSupported {
                                PlayerIconButton(type: .pip, size: 32) { viewModel.togglePiP() }
                            }
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
                .background(LinearGradient(colors: [.clear, .black.opacity(0.8)], startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .bottom))
            }
        }
    }

    // MARK: Dialogs

    private var dialogsLayer: some View {
        ZStack {
            if showErrorDialog, let detail = viewModel.errorDetail {
                APiXDialog(title: "تفاصيل الخطأ التقني", isPresented: $showErrorDialog, closeTitle: "إلغاء / إغلاق") {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(detail).foregroundColor(.white.opacity(0.85)).font(.system(size: 13)).frame(maxWidth: .infinity, alignment: .leading)
                        if viewModel.isRecovering {
                            Text("جاري إعادة المحاولة تلقائياً في الخلفية...").foregroundColor(Color(red: 1, green: 0.835, blue: 0.31)).font(.system(size: 12, weight: .medium))
                        }
                    }.padding(12)
                }
            }
            if showTrackDialog {
                PlayerTabbedDialog(
                    tabs: ["الجودة", "الصوت"],
                    isPresented: $showTrackDialog,
                    rows: { tab in
                        if tab == 0 {
                            return viewModel.qualities.enumerated().map { i, q in
                                PlayerDialogRowModel(title: q.label, subtitle: q.bitrate > 0 ? q.detailText : nil, isSelected: i == viewModel.currentQualityIndex) { viewModel.setQuality(index: i) }
                            }
                        }
                        if viewModel.embeddedAudio.isEmpty {
                            return [PlayerDialogRowModel(title: "افتراضي", subtitle: nil, isSelected: true) {}]
                        }
                        return viewModel.embeddedAudio.enumerated().map { i, a in
                            PlayerDialogRowModel(title: a.name, subtitle: a.languageCode.isEmpty ? nil : a.languageCode.uppercased(), isSelected: i == viewModel.currentEmbeddedAudioIndex) { viewModel.setEmbeddedAudio(index: i) }
                        }
                    }
                )
            }
            if showServerDialog {
                APiXDialog(title: "اختر السيرفر", isPresented: $showServerDialog) {
                    ForEach(Array(viewModel.servers.enumerated()), id: \.offset) { index, s in
                        APiXDialogRow(title: s.name, isSelected: viewModel.currentFallbackIndex < 0 && index == viewModel.currentServerIndex, icon: "antenna.radiowaves.left.and.right") {
                            viewModel.loadServer(index: index)
                            showServerDialog = false
                        }
                    }
                }
            }
            if showFallbackDialog {
                APiXDialog(title: "السيرفرات الاحتياطية", isPresented: $showFallbackDialog) {
                    APiXDialogRow(title: "السيرفر الأساسي", isSelected: viewModel.currentFallbackIndex < 0, icon: "star.fill") {
                        viewModel.loadServer(index: viewModel.currentServerIndex)
                        showFallbackDialog = false
                    }
                    ForEach(Array(viewModel.fallbackServers.enumerated()), id: \.offset) { index, f in
                        APiXDialogRow(title: f.name, isSelected: index == viewModel.currentFallbackIndex, icon: "arrow.triangle.branch") {
                            viewModel.playFallback(index: index)
                            showFallbackDialog = false
                        }
                    }
                }
            }
            if showAudioDialog {
                PlayerAudioSourceDialog(
                    sources: viewModel.audioSources,
                    currentIndex: viewModel.currentAudioIndex,
                    isPresented: $showAudioDialog,
                    onSelect: { viewModel.setAudio(index: $0); showAudioDialog = false },
                    onOriginal: { viewModel.useOriginalAudio(); showAudioDialog = false },
                    onOpenSpeed: { showAudioDialog = false; showSpeedDialog = true }
                )
            }
            if showSpeedDialog {
                PlayerSpeedDialog(speed: viewModel.audioSpeed, isPresented: $showSpeedDialog) { viewModel.setAudioSpeed($0) }
            }
            if showSubtitleDialog {
                PlayerSubtitleDialog(
                    external: viewModel.subtitleTracks,
                    embedded: viewModel.embeddedSubtitles,
                    activeKey: viewModel.activeSubtitleKey,
                    appearance: viewModel.appearance,
                    delay: viewModel.subtitleDelay,
                    isPresented: $showSubtitleDialog,
                    onOff: { viewModel.turnOffSubtitles() },
                    onExternal: { viewModel.setExternalSubtitle(index: $0) },
                    onEmbedded: { viewModel.setEmbeddedSubtitle(index: $0) },
                    onAppearance: { viewModel.setAppearance($0) },
                    onDelay: { viewModel.setSubtitleDelay($0) },
                    onAddExternal: { viewModel.addExternalSubtitle($0) }
                )
            }
            if showChannelsDrawer {
                PlayerChannelsDrawer(channels: switchableChannels, currentID: current.id, isPresented: $showChannelsDrawer) { ch in
                    showChannelsDrawer = false
                    guard ch.id != current.id else { return }
                    activeChannel = ch
                    Task { await resolveAndPlay(ch) }
                }
            }
        }
    }

    // MARK: Resolution

    private func resolveAndPlay(_ channel: Channel) async {
        if !preloadedServers.isEmpty && channel.id == self.channel.id {
            // Keep arrival order (first engine to answer plays first); later ones are appended.
            let servers = feed.map { $0.servers.isEmpty ? preloadedServers : $0.servers } ?? preloadedServers
            let subtitles = feed.map { $0.subtitles.isEmpty ? preloadedSubtitles : $0.subtitles } ?? preloadedSubtitles
            viewModel.setup(
                title: channel.name,
                url: servers[0].url,
                headers: servers[0].headers,
                clearKey: servers[0].clearKey,
                servers: servers,
                subtitles: subtitles
            )
            return
        }

        let urlString = channel.playbackURL ?? channel.externalUrl ?? ""
        if OkRuStreamResolverIOS.isLiveURL(urlString) {
            isResolving = true
            if let resolved = await OkRuStreamResolverIOS.resolve(urlString) {
                let videoID = OkRuStreamResolverIOS.videoID(from: urlString) ?? ""
                viewModel.setup(
                    title: channel.name,
                    url: resolved,
                    headers: [
                        "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15",
                        "Referer": "https://ok.ru/video/\(videoID)",
                        "Origin": "https://ok.ru"
                    ]
                )
            } else {
                viewModel.showError("تعذر استخراج بث OK.ru. جرّب إعادة فتح القناة.")
            }
            isResolving = false
            return
        }

        if ApixStreamResolverIOS.isApixStream(urlString) {
            isResolving = true
            if let config = await ApixStreamResolverIOS.resolve(urlString) {
                viewModel.setup(
                    title: config.title ?? channel.name,
                    url: config.url,
                    headers: config.headers,
                    clearKey: config.clearKey,
                    backupUrl: config.backupUrl,
                    subtitles: config.subtitleUrl.map {
                        [PlayerSubtitleTrack(name: "ترجمة", url: $0, languageCode: "ar", headers: config.headers)]
                    } ?? []
                )
            } else {
                viewModel.setup(channel: channel)
            }
            isResolving = false
        } else {
            viewModel.setup(channel: channel)
        }
        if let forced = channel.forcedAspectRatio?.lowercased() {
            switch forced {
            case "fill", "stretch": viewModel.displayMode = .stretch
            case "zoom", "crop": viewModel.displayMode = .zoom
            default: viewModel.displayMode = .fit
            }
        }
    }

    // MARK: Helpers

    private func toggleControls() {
        withAnimation(.easeInOut(duration: 0.2)) { showControls.toggle() }
        if showControls { resetTimer() }
    }

    private func resetTimer() {
        hideTimer?.invalidate()
        guard !anyDialog else { return }
        hideTimer = Timer.scheduledTimer(withTimeInterval: 4, repeats: false) { _ in
            Task { @MainActor in withAnimation(.easeInOut(duration: 0.3)) { showControls = false } }
        }
    }

    private func formatTime(_ seconds: Double) -> String {
        guard seconds.isFinite && !seconds.isNaN && seconds >= 0 else { return "00:00" }
        let h = Int(seconds) / 3600
        let m = (Int(seconds) % 3600) / 60
        let s = Int(seconds) % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%02d:%02d", m, s)
    }

    private func forceLandscape() {
        #if !os(tvOS)
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscape))
        #endif
    }

    private func forcePortrait() {
        #if !os(tvOS)
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait))
        #endif
    }
}
