import Foundation
import AVFoundation

// iOS port of Android `downloads/OfflineDownloadStore + OfflineDownloadEngine + OfflineDownloadService`:
// downloads are saved inside the app, keep running in the background and play without internet.
// HLS streams use AVAssetDownloadURLSession (the chosen variant via its bitrate); direct files
// (mp4/mkv/webm) use a background URLSession. Up to 3 subtitles are saved next to the video.

enum OfflineDownloadStatus: String, Codable {
    case queued, downloading, completed, failed
}

struct OfflineSubtitleIOS: Codable, Hashable {
    var name: String
    var language: String
    var url: String
    var headers: [String: String]
    var mimeType: String
    /// File name inside the download folder once saved.
    var localFile: String?
}

struct OfflineDownloadIOS: Codable, Identifiable, Hashable {
    var id: String
    var item: MediaItem
    var season: Int?
    var episode: Int?
    var episodeTitle: String
    var qualityLabel: String
    var qualityHeight: Int
    var sourceURL: String
    var bitrate: Double
    /// "hls" or "file".
    var sourceType: String
    var headers: [String: String]
    var subtitles: [OfflineSubtitleIOS]
    var status: OfflineDownloadStatus
    var progress: Double
    var downloadedBytes: Int64
    var totalBytes: Int64
    /// file: name inside the download folder. hls: the .movpkg path relative to the home folder.
    var localPath: String?
    var error: String?
    var createdAt: Date
    /// Remaining fallback sources (optional so downloads saved by older builds still decode).
    var alternates: [OfflineDownloadAlternateIOS]? = nil

    var isMovie: Bool { season == nil && episode == nil }
    var isSeriesEpisode: Bool { !isMovie }
    var progressKey: String {
        MediaProgressStoreIOS.progressKey(itemID: item.id, season: season, episode: episode)
    }
}

/// Another server/quality tried automatically when the chosen source refuses the download.
struct OfflineDownloadAlternateIOS: Codable, Hashable {
    var url: String
    var type: String
    var bitrate: Double
    var headers: [String: String]
    var label: String
    var height: Int
}

/// One downloadable quality offered on the download screen (Android `DownloadOption`).
struct OfflineDownloadOption: Identifiable, Hashable {
    let height: Int
    let fps: Double?
    let bitrate: Double
    let url: String
    let type: String
    let headers: [String: String]
    let server: String
    var id: String { "\(height)|\(url)|\(Int(bitrate))" }
    var label: String {
        switch height {
        case 2000...: return "4K"
        case 1400...: return "1440p"
        case 1000...: return "1080p"
        case 700...: return "720p"
        case 1...: return "\(height)p"
        default: return "أصلية"
        }
    }
}

struct OfflineHLSVariant {
    let height: Int
    let fps: Double
    let bandwidth: Double
}

enum OfflineDownloadProbe {
    /// Reads an HLS master playlist: nil when it can't be read or is DRM protected, [] for a
    /// single media playlist, otherwise one entry per video variant.
    static func probeHLS(_ urlString: String, headers: [String: String]) async -> [OfflineHLSVariant]? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 15)
        headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
        guard let fetched = try? await URLSession.shared.data(for: request) else { return nil }
        let (data, response) = fetched
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode,
              let text = String(data: data, encoding: .utf8), text.contains("#EXTM3U") else { return nil }
        if text.contains("METHOD=SAMPLE-AES") || text.contains("com.apple.streamingkeydelivery") { return nil }
        guard text.contains("#EXT-X-STREAM-INF") else { return [] }
        var out: [OfflineHLSVariant] = []
        for line in text.components(separatedBy: .newlines) where line.hasPrefix("#EXT-X-STREAM-INF") {
            func attr(_ name: String) -> String? {
                guard let range = line.range(of: name + "=") else { return nil }
                let rest = line[range.upperBound...]
                return rest.split(separator: ",", maxSplits: 1).first.map { String($0).replacingOccurrences(of: "\"", with: "") }
            }
            let bandwidth = Double(attr("BANDWIDTH") ?? "") ?? 0
            let height = (attr("RESOLUTION")?.split(separator: "x").last).flatMap { Int($0) } ?? 0
            let fps = Double(attr("FRAME-RATE") ?? "") ?? 0
            // Same height twice (different audio groups): keep the richer variant.
            if let index = out.firstIndex(where: { $0.height == height && height > 0 }) {
                if bandwidth > out[index].bandwidth { out[index] = OfflineHLSVariant(height: height, fps: fps, bandwidth: bandwidth) }
            } else {
                out.append(OfflineHLSVariant(height: height, fps: fps, bandwidth: bandwidth))
            }
        }
        return out
    }

    /// "hls", "file" or nil (not downloadable: DASH, DRM, web pages…).
    static func kind(of urlString: String, headers: [String: String]) async -> String? {
        let lower = urlString.lowercased()
        if lower.contains(".mpd") { return nil }
        if lower.contains(".m3u8") { return "hls" }
        if [".mp4", ".mkv", ".webm", ".mov", ".m4v"].contains(where: { lower.contains($0) }) { return "file" }
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 12)
        headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
        request.setValue("bytes=0-1023", forHTTPHeaderField: "Range")
        guard let fetched = try? await URLSession.shared.data(for: request) else { return nil }
        let (data, response) = fetched
        let type = (response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Type")?.lowercased() ?? ""
        if String(data: data.prefix(16), encoding: .utf8)?.contains("#EXTM3U") == true || type.contains("mpegurl") { return "hls" }
        if type.hasPrefix("video/") { return "file" }
        return nil
    }
}

@MainActor
final class OfflineDownloadManager: NSObject, ObservableObject {
    static let shared = OfflineDownloadManager()

    @Published private(set) var downloads: [OfflineDownloadIOS] = []

    nonisolated static let root: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSTemporaryDirectory())
        let dir = base.appendingPathComponent("APiXDownloads", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        var mutable = dir; try? mutable.setResourceValues(values)
        return dir
    }()
    private static var indexURL: URL { root.appendingPathComponent("downloads.json") }

    private var fileSession: URLSession!
    #if !os(tvOS)
    private var assetSession: AVAssetDownloadURLSession!
    #endif
    private var lastSave = Date.distantPast

    private override init() {
        super.init()
        if let data = try? Data(contentsOf: Self.indexURL),
           let saved = try? JSONDecoder().decode([OfflineDownloadIOS].self, from: data) {
            downloads = saved
        }
        let fileConfig = URLSessionConfiguration.background(withIdentifier: "com.apix.app.ios.downloads.file")
        fileConfig.sessionSendsLaunchEvents = true
        fileConfig.isDiscretionary = false
        fileSession = URLSession(configuration: fileConfig, delegate: self, delegateQueue: nil)
        #if !os(tvOS)
        let assetConfig = URLSessionConfiguration.background(withIdentifier: "com.apix.app.ios.downloads.hls")
        assetConfig.sessionSendsLaunchEvents = true
        assetSession = AVAssetDownloadURLSession(configuration: assetConfig, assetDownloadDelegate: self, delegateQueue: nil)
        #endif
        reattach()
    }

    static func idFor(_ itemID: String, season: Int?, episode: Int?) -> String {
        "\(itemID)_s\(season ?? 0)_e\(episode ?? 0)"
    }

    func entry(_ id: String) -> OfflineDownloadIOS? { downloads.first { $0.id == id } }

    /// Downloads that were running when the app was closed: still alive in the background
    /// sessions are kept, the rest are marked failed so they can be retried.
    private func reattach() {
        Task {
            var alive = Set<String>()
            for task in await fileSession.allTasks { if let id = task.taskDescription { alive.insert(id) } }
            #if !os(tvOS)
            for task in await assetSession.allTasks { if let id = task.taskDescription { alive.insert(id) } }
            #endif
            for d in downloads where (d.status == .downloading || d.status == .queued) && !alive.contains(d.id) {
                update(d.id) { $0.status = .failed; $0.error = "توقف التحميل، اضغط إعادة المحاولة" }
            }
        }
    }

    // MARK: Start / cancel / retry / remove

    func start(_ entry: OfflineDownloadIOS) {
        if let old = self.entry(entry.id) { removeFiles(old) }
        downloads.removeAll { $0.id == entry.id }
        var fresh = entry
        fresh.status = .downloading
        fresh.progress = 0
        fresh.error = nil
        downloads.insert(fresh, at: 0)
        save(force: true)
        launch(fresh)
    }

    private func launch(_ entry: OfflineDownloadIOS) {
        guard let url = URL(string: entry.sourceURL) else {
            update(entry.id) { $0.status = .failed; $0.error = "رابط التحميل غير صالح" }
            return
        }
        if entry.sourceType == "hls" {
            #if os(tvOS)
            update(entry.id) { $0.status = .failed; $0.error = "التحميل غير متاح على Apple TV" }
            #else
            var options: [String: Any] = [:]
            if !entry.headers.isEmpty { options["AVURLAssetHTTPHeaderFieldsKey"] = entry.headers }
            let asset = AVURLAsset(url: url, options: options.isEmpty ? nil : options)
            var taskOptions: [String: Any] = [:]
            if entry.bitrate > 0 { taskOptions[AVAssetDownloadTaskMinimumRequiredMediaBitrateKey] = NSNumber(value: entry.bitrate) }
            guard let task = assetSession.makeAssetDownloadTask(asset: asset, assetTitle: entry.item.title,
                                                                assetArtworkData: nil, options: taskOptions) else {
                update(entry.id) { $0.status = .failed; $0.error = "تعذر بدء التحميل" }
                return
            }
            task.taskDescription = entry.id
            task.resume()
            #endif
        } else {
            var request = URLRequest(url: url)
            entry.headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
            // The background session's default agent ("APiXTV CFNetwork") is refused by many CDNs
            // that accept the player; send a regular Safari agent when the source gave none.
            if !entry.headers.keys.contains(where: { $0.caseInsensitiveCompare("User-Agent") == .orderedSame }) {
                request.setValue(Self.safariAgent, forHTTPHeaderField: "User-Agent")
            }
            let task = fileSession.downloadTask(with: request)
            task.taskDescription = entry.id
            task.resume()
        }
        Task { await self.saveSubtitles(entry.id) }
    }

    nonisolated static let safariAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"

    /// Moves a failed download to its next fallback source. Returns false when none is left.
    private func tryNextSource(_ id: String) -> Bool {
        guard var entry = self.entry(id), var rest = entry.alternates, !rest.isEmpty else { return false }
        let next = rest.removeFirst()
        // Drop the half-written video of the failed source; saved subtitles stay.
        if entry.sourceType == "hls", let path = entry.localPath {
            try? FileManager.default.removeItem(at: URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent(path))
        } else if let path = entry.localPath {
            try? FileManager.default.removeItem(at: Self.folder(for: id).appendingPathComponent(path))
        }
        entry.sourceURL = next.url
        entry.sourceType = next.type
        entry.bitrate = next.bitrate
        entry.headers = next.headers
        if !next.label.isEmpty { entry.qualityLabel = next.label }
        entry.qualityHeight = next.height
        entry.alternates = rest
        entry.localPath = nil
        entry.status = .downloading
        entry.progress = 0
        entry.downloadedBytes = 0
        entry.totalBytes = 0
        entry.error = nil
        update(id) { $0 = entry }
        save(force: true)
        launch(entry)
        return true
    }

    func retry(_ id: String) {
        guard var entry = self.entry(id) else { return }
        entry.status = .downloading
        entry.progress = 0
        entry.error = nil
        update(id) { $0 = entry }
        launch(entry)
    }

    func cancel(_ id: String) {
        Task {
            for task in await fileSession.allTasks where task.taskDescription == id { task.cancel() }
            #if !os(tvOS)
            for task in await assetSession.allTasks where task.taskDescription == id { task.cancel() }
            #endif
            self.remove(id)
        }
    }

    func remove(_ id: String) {
        if let entry = self.entry(id) { removeFiles(entry) }
        downloads.removeAll { $0.id == id }
        save(force: true)
    }

    /// Subtitles found after the download started (Android `syncSubtitles`).
    func setSubtitles(_ id: String, _ subtitles: [OfflineSubtitleIOS]) {
        guard let entry = self.entry(id), entry.subtitles.map(\.url) != subtitles.map(\.url) else { return }
        update(id) { current in
            current.subtitles = subtitles.map { sub in
                var s = sub
                s.localFile = current.subtitles.first(where: { $0.url == sub.url })?.localFile
                return s
            }
        }
        Task { await self.saveSubtitles(id) }
    }

    // MARK: Files

    nonisolated static func folder(for id: String) -> URL {
        let safe = id.replacingOccurrences(of: "[^A-Za-z0-9_\\-]", with: "_", options: .regularExpression)
        let dir = root.appendingPathComponent(safe, isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// Where the finished video plays from.
    func localVideoURL(_ entry: OfflineDownloadIOS) -> URL? {
        guard let path = entry.localPath else { return nil }
        let url = entry.sourceType == "hls"
            ? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent(path)
            : Self.folder(for: entry.id).appendingPathComponent(path)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    func localSubtitleTracks(_ entry: OfflineDownloadIOS) -> [PlayerSubtitleTrack] {
        entry.subtitles.compactMap { sub in
            guard let file = sub.localFile else { return nil }
            let url = Self.folder(for: entry.id).appendingPathComponent(file)
            guard FileManager.default.fileExists(atPath: url.path) else { return nil }
            return PlayerSubtitleTrack(name: sub.name, url: url.absoluteString, languageCode: sub.language, mimeType: sub.mimeType)
        }
    }

    private func saveSubtitles(_ id: String) async {
        guard let entry = self.entry(id) else { return }
        let folder = Self.folder(for: id)
        for (index, sub) in entry.subtitles.enumerated() where sub.localFile == nil {
            guard let url = URL(string: sub.url) else { continue }
            var request = URLRequest(url: url, timeoutInterval: 25)
            sub.headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
            guard let fetched = try? await URLSession.shared.data(for: request) else { continue }
            let (data, response) = fetched
            guard (response as? HTTPURLResponse).map({ 200..<300 ~= $0.statusCode }) ?? true,
                  !data.isEmpty else { continue }
            let ext = sub.mimeType.contains("vtt") || url.pathExtension.lowercased() == "vtt" ? "vtt" : "srt"
            let name = "sub_\(index)_\(sub.language).\(ext)"
            do {
                try data.write(to: folder.appendingPathComponent(name), options: .atomic)
                update(id) { current in
                    if let i = current.subtitles.firstIndex(where: { $0.url == sub.url }) { current.subtitles[i].localFile = name }
                }
            } catch { continue }
        }
        save(force: true)
    }

    private func removeFiles(_ entry: OfflineDownloadIOS) {
        try? FileManager.default.removeItem(at: Self.folder(for: entry.id))
        if entry.sourceType == "hls", let path = entry.localPath {
            try? FileManager.default.removeItem(at: URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent(path))
        }
    }

    /// Short, readable reason shown on the card so a failure can be reported precisely.
    static func describe(_ error: Error) -> String {
        let ns = error as NSError
        switch ns.code {
        case NSURLErrorNotConnectedToInternet, NSURLErrorNetworkConnectionLost: return "انقطع الإنترنت"
        case NSURLErrorTimedOut: return "انتهت مهلة الاتصال بالمصدر"
        case NSURLErrorCannotFindHost, NSURLErrorCannotConnectToHost: return "تعذر الوصول إلى المصدر"
        case NSURLErrorBadServerResponse: return "رد غير صالح من المصدر"
        default: break
        }
        if ns.domain == "APiX.Download" { return ns.localizedDescription }
        return "\(ns.localizedDescription) (\(ns.domain) \(ns.code))"
    }

    static func formatBytes(_ bytes: Int64) -> String {
        guard bytes > 0 else { return "—" }
        return ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
    }

    // MARK: State

    fileprivate func update(_ id: String, _ change: (inout OfflineDownloadIOS) -> Void) {
        guard let index = downloads.firstIndex(where: { $0.id == id }) else { return }
        var copy = downloads[index]
        change(&copy)
        downloads[index] = copy
        save()
    }

    private func save(force: Bool = false) {
        // Progress ticks often: write at most once a second unless something important changed.
        guard force || Date().timeIntervalSince(lastSave) > 1 else { return }
        lastSave = Date()
        if let data = try? JSONEncoder().encode(downloads) { try? data.write(to: Self.indexURL, options: .atomic) }
    }

    fileprivate func finish(_ id: String, error: Error?) {
        guard let entry = self.entry(id) else { return }
        if let error {
            if (error as NSError).code == NSURLErrorCancelled { return }
            if tryNextSource(id) { return }
            update(id) { $0.status = .failed; $0.error = Self.describe(error) }
        } else if entry.localPath != nil {
            update(id) { $0.status = .completed; $0.progress = 1 }
        } else {
            if tryNextSource(id) { return }
            update(id) { $0.status = .failed; $0.error = "لم يكتمل حفظ الملف" }
        }
        save(force: true)
    }
}

// MARK: - Session delegates

extension OfflineDownloadManager: URLSessionDownloadDelegate {
    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                                didWriteData bytesWritten: Int64, totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        guard let id = downloadTask.taskDescription else { return }
        Task { @MainActor in
            self.update(id) {
                $0.downloadedBytes = totalBytesWritten
                $0.totalBytes = max(0, totalBytesExpectedToWrite)
                if totalBytesExpectedToWrite > 0 { $0.progress = Double(totalBytesWritten) / Double(totalBytesExpectedToWrite) }
            }
        }
    }

    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        guard let id = downloadTask.taskDescription else { return }
        if let http = downloadTask.response as? HTTPURLResponse, !(200..<300 ~= http.statusCode) { return }
        // The temporary file is deleted when this method returns: move it now.
        let ext = downloadTask.originalRequest?.url?.pathExtension.lowercased()
        let name = "video." + (["mp4", "mkv", "webm", "mov", "m4v"].contains(ext ?? "") ? ext! : "mp4")
        let target = OfflineDownloadManager.folder(for: id).appendingPathComponent(name)
        try? FileManager.default.removeItem(at: target)
        guard (try? FileManager.default.moveItem(at: location, to: target)) != nil else { return }
        let size = (try? FileManager.default.attributesOfItem(atPath: target.path)[.size] as? NSNumber)?.int64Value ?? 0
        Task { @MainActor in
            self.update(id) { $0.localPath = name; $0.downloadedBytes = size; $0.totalBytes = max($0.totalBytes, size) }
        }
    }

    nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let id = task.taskDescription else { return }
        var failure = error
        if failure == nil, let http = task.response as? HTTPURLResponse, !(200..<300 ~= http.statusCode) {
            failure = NSError(domain: "APiX.Download", code: http.statusCode,
                              userInfo: [NSLocalizedDescriptionKey: "رفض المصدر التحميل (\(http.statusCode))"])
        }
        Task { @MainActor in self.finish(id, error: failure) }
    }
}

#if !os(tvOS)
extension OfflineDownloadManager: AVAssetDownloadDelegate {
    nonisolated func urlSession(_ session: URLSession, assetDownloadTask: AVAssetDownloadTask, didFinishDownloadingTo location: URL) {
        guard let id = assetDownloadTask.taskDescription else { return }
        // Saved relative to the home folder: the app container path changes between installs.
        let home = NSHomeDirectory()
        let relative = location.path.hasPrefix(home) ? String(location.path.dropFirst(home.count + 1)) : location.relativePath
        Task { @MainActor in self.update(id) { $0.localPath = relative } }
    }

    nonisolated func urlSession(_ session: URLSession, assetDownloadTask: AVAssetDownloadTask, didLoad timeRange: CMTimeRange,
                                totalTimeRangesLoaded loadedTimeRanges: [NSValue], timeRangeExpectedToLoad: CMTimeRange) {
        guard let id = assetDownloadTask.taskDescription else { return }
        let expected = timeRangeExpectedToLoad.duration.seconds
        guard expected.isFinite, expected > 0 else { return }
        let loaded = loadedTimeRanges.map { $0.timeRangeValue.duration.seconds }.filter(\.isFinite).reduce(0, +)
        let bytes = assetDownloadTask.countOfBytesReceived
        Task { @MainActor in
            self.update(id) { $0.progress = min(1, loaded / expected); $0.downloadedBytes = bytes }
        }
    }
}
#endif
