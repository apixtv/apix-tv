import Foundation
#if !os(tvOS)
import WebKit
#endif
import UIKit

struct WebSourceResolution {
    var servers: [PlayerServer] = []
    var subtitles: [PlayerSubtitleTrack] = []
}

#if os(tvOS)
/// tvOS has no WKWebView: the web-page extractors (VixSrc, CinemaOS, anime embeds) are not
/// available there. Every other playback engine is shared and works unchanged.
@MainActor
enum WebSourceResolverIOS {
    enum Source: Equatable {
        case vixSrc
        case cinemaOS
        case aniEmbed
        case animeEmbed
    }

    static func resolve(
        source: Source,
        item: MediaItem,
        season: Int?,
        episode: MediaEpisode?
    ) async -> WebSourceResolution {
        WebSourceResolution()
    }
}
#else
@MainActor
enum WebSourceResolverIOS {
    enum Source: Equatable {
        case vixSrc
        case cinemaOS
        case aniEmbed
        case animeEmbed
    }

    private static var active: [UUID: WebSourceCapture] = [:]

    static func resolve(
        source: Source,
        item: MediaItem,
        season: Int?,
        episode: MediaEpisode?
    ) async -> WebSourceResolution {
        guard let page = pageURL(source: source, item: item, season: season, episode: episode) else {
            return WebSourceResolution()
        }
        let id = UUID()
        let (minimum, quiet, maximum) = timings(source)
        if Task.isCancelled { return WebSourceResolution() }
        // Closing the player (or the "إلغاء" button) cancels the resolution: the hidden page is
        // torn down at once instead of running until its timeout.
        let captured: WebSourceResolution = await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                let capture = WebSourceCapture(
                    source: source,
                    pageURL: page,
                    minimumSeconds: minimum,
                    quietSeconds: quiet,
                    maximumSeconds: maximum
                ) { result in
                    active.removeValue(forKey: id)
                    continuation.resume(returning: result)
                }
                active[id] = capture
                capture.start()
            }
        } onCancel: {
            Task { @MainActor in active[id]?.cancel() }
        }
        if Task.isCancelled { return WebSourceResolution() }
        return await resolveSubtitlePlaylists(captured, source: source, pageURL: page)
    }

    private static func resolveSubtitlePlaylists(
        _ result: WebSourceResolution,
        source: Source,
        pageURL: URL
    ) async -> WebSourceResolution {
        var tracks: [PlayerSubtitleTrack] = []
        for track in result.subtitles {
            guard let url = URL(string: track.url),
                  url.pathExtension.lowercased() == "m3u8" else {
                tracks.append(track)
                continue
            }
            do {
                var request = URLRequest(url: url, timeoutInterval: 10)
                track.headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
                var origin = ""
                switch source {
                case .vixSrc: origin = "https://vixsrc.to"
                case .cinemaOS: origin = "https://cinemaos.tech"
                case .aniEmbed: origin = "https://aniembed.se"
                case .animeEmbed: origin = "https://animeembed.com"
                }
                request.setValue(pageURL.absoluteString, forHTTPHeaderField: "Referer")
                request.setValue(origin, forHTTPHeaderField: "Origin")
                let (data, response) = try await URLSession.shared.data(for: request)
                guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode,
                      let body = String(data: data, encoding: .utf8) else { continue }
                let lines = body.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                var candidates: [String] = []
                for line in lines where line.hasPrefix("#EXT-X-MEDIA:") && line.localizedCaseInsensitiveContains("TYPE=SUBTITLES") {
                    if let range = line.range(of: #"URI="([^"]+)""#, options: .regularExpression) {
                        let raw = String(line[range])
                            .replacingOccurrences(of: "URI=", with: "")
                            .trimmingCharacters(in: CharacterSet(charactersIn: "\""))
                        candidates.append(raw)
                    }
                }
                if candidates.isEmpty {
                    candidates = lines.filter { !$0.isEmpty && !$0.hasPrefix("#") && (URL(string: $0)?.pathExtension.lowercased() == "vtt" || URL(string: $0)?.pathExtension.lowercased() == "srt") }
                }
                for candidate in candidates {
                    guard let resolved = URL(string: candidate, relativeTo: url)?.absoluteURL,
                          ["https", "http"].contains(resolved.scheme?.lowercased() ?? "") else { continue }
                    tracks.append(PlayerSubtitleTrack(
                        name: track.name,
                        url: resolved.absoluteString,
                        languageCode: track.languageCode,
                        headers: track.headers,
                        mimeType: resolved.pathExtension.lowercased() == "vtt" ? "text/vtt" :
                            (["ass", "ssa"].contains(resolved.pathExtension.lowercased()) ? "text/x-ssa" : "application/x-subrip")
                    ))
                }
            } catch {
                // A subtitle playlist may be protected by the player session. Keep the original
                // master URL as a last-resort WebView track rather than failing video resolution.
                tracks.append(track)
            }
        }
        var seen = Set<String>()
        let uniqueTracks = tracks.filter { seen.insert("\($0.languageCode)|\($0.url)").inserted }
        return WebSourceResolution(servers: result.servers, subtitles: uniqueTracks)
    }

    private static func pageURL(
        source: Source,
        item: MediaItem,
        season: Int?,
        episode: MediaEpisode?
    ) -> URL? {
        switch source {
        case .vixSrc:
            guard item.tmdbId > 0 else { return nil }
            let isMovie = item.kind == .movie || item.isMovieFormat
            let path = isMovie ? "/movie/\(item.tmdbId)" : "/tv/\(item.tmdbId)/\(max(1, season ?? 1))/\(max(1, episode?.number ?? 1))"
            return URL(string: "https://vixsrc.to\(path)")
        case .cinemaOS:
            guard item.tmdbId > 0 else { return nil }
            let path = (season != nil && episode != nil)
                ? "/player/\(item.tmdbId)/\(max(1, season ?? 1))/\(max(1, episode?.number ?? 1))"
                : "/player/\(item.tmdbId)"
            return URL(string: "https://cinemaos.tech\(path)")
        case .aniEmbed:
            let id = episode?.aniListId ?? item.aniListId
            let ep = episode?.aniListEpisode ?? episode?.number ?? 0
            guard id > 0, ep > 0 else { return nil }
            return URL(string: "https://aniembed.se/e/\(id)/\(ep)?autoplay=1")
        case .animeEmbed:
            let id = episode?.aniListId ?? item.aniListId
            let ep = episode?.aniListEpisode ?? episode?.number ?? 0
            guard id > 0, ep > 0 else { return nil }
            return URL(string: "https://animeembed.com/embed/ani/\(id)/\(ep)?autoplay=1")
        }
    }

    private static func timings(_ source: Source) -> (TimeInterval, TimeInterval, TimeInterval) {
        switch source {
        case .vixSrc: return (5, 2.5, 18)
        case .cinemaOS: return (12, 5, 42)
        case .aniEmbed, .animeEmbed: return (7, 3, 24)
        }
    }
}

@MainActor
private final class WebSourceCapture: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
    private enum MediaKind: Equatable { case hls, dash }

    private let source: WebSourceResolverIOS.Source
    private let pageURL: URL
    private let minimumSeconds: TimeInterval
    private let quietSeconds: TimeInterval
    private let maximumSeconds: TimeInterval
    private var completion: ((WebSourceResolution) -> Void)?
    private var webView: WKWebView?
    private var startedAt = Date()
    private var lastActivity = Date()
    private var finished = false
    private var pollTimer: Timer?
    private var servers: [String: PlayerServer] = [:]
    private var subtitles: [String: PlayerSubtitleTrack] = [:]
    private var cookies = ""

    private var origin: String {
        switch source {
        case .vixSrc: return "https://vixsrc.to"
        case .cinemaOS: return "https://cinemaos.tech"
        case .aniEmbed: return "https://aniembed.se"
        case .animeEmbed: return "https://animeembed.com"
        }
    }

    private var userAgent: String {
        switch source {
        case .vixSrc:
            return "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15"
        case .cinemaOS:
            return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36"
        case .aniEmbed, .animeEmbed:
            return "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        }
    }

    init(
        source: WebSourceResolverIOS.Source,
        pageURL: URL,
        minimumSeconds: TimeInterval,
        quietSeconds: TimeInterval,
        maximumSeconds: TimeInterval,
        completion: @escaping (WebSourceResolution) -> Void
    ) {
        self.source = source
        self.pageURL = pageURL
        self.minimumSeconds = minimumSeconds
        self.quietSeconds = quietSeconds
        self.maximumSeconds = maximumSeconds
        self.completion = completion
    }

    func start() {
        let content = WKUserContentController()
        content.add(self, name: "apixSource")
        // The page is a hidden extractor only: every <video>/<audio> in every frame is forced
        // silent before the site's own scripts run, so no movie sound leaks while resolving.
        content.addUserScript(WKUserScript(source: Self.muteScript,
                                           injectionTime: .atDocumentStart,
                                           forMainFrameOnly: false))
        content.addUserScript(WKUserScript(source: Self.captureScript,
                                           injectionTime: .atDocumentStart,
                                           forMainFrameOnly: false))
        let configuration = WKWebViewConfiguration()
        configuration.userContentController = content
        configuration.allowsInlineMediaPlayback = true
        configuration.mediaTypesRequiringUserActionForPlayback = []
        configuration.allowsAirPlayForMediaPlayback = false
        configuration.allowsPictureInPictureMediaPlayback = false
        let frame = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first?.windows.first(where: { $0.isKeyWindow })?.bounds ?? CGRect(x: 0, y: 0, width: 390, height: 844)
        let browser = WKWebView(frame: frame, configuration: configuration)
        browser.customUserAgent = userAgent
        browser.navigationDelegate = self
        browser.isOpaque = false
        browser.alpha = 0.015
        browser.backgroundColor = .black
        browser.scrollView.isScrollEnabled = false
        browser.isUserInteractionEnabled = false
        webView = browser

        if let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first,
           let window = scene.windows.first(where: { $0.isKeyWindow }) {
            window.addSubview(browser)
        }
        startedAt = Date()
        lastActivity = startedAt
        browser.load(URLRequest(url: pageURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 22))
        pollTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.poll() }
        }
        browser.evaluateJavaScript(Self.scanScript, completionHandler: nil)
    }

    private func poll() {
        guard !finished else { return }
        webView?.evaluateJavaScript(Self.scanScript, completionHandler: nil)
        let elapsed = Date().timeIntervalSince(startedAt)
        let quiet = Date().timeIntervalSince(lastActivity)
        if elapsed >= maximumSeconds || (elapsed >= minimumSeconds && quiet >= quietSeconds) {
            finish()
        }
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard !finished, let value = message.body as? [String: Any],
              let type = value["type"] as? String else { return }
        lastActivity = Date()

        switch type {
        case "resource":
            if let url = value["url"] as? String {
                addURL(url, headers: value["headers"] as? [String: String] ?? [:], label: "", language: "", context: "resource")
            }
        case "master":
            if let url = value["url"] as? String {
                var final = url
                if source == .vixSrc {
                    final = signedVixURL(url: url, token: value["token"] as? String, expires: value["expires"] as? String)
                }
                addURL(final, headers: [:], label: "Auto", language: "", context: "resource")
            }
        case "track":
            if let url = value["url"] as? String {
                addURL(url, headers: [:],
                       label: value["label"] as? String ?? "",
                       language: value["language"] as? String ?? "",
                       context: "subtitle")
            }
        case "response":
            guard let url = value["url"] as? String,
                  let body = value["body"] as? String else { return }
            parseResponse(url: url, body: body)
        case "cookie":
            cookies = value["value"] as? String ?? cookies
        default:
            break
        }
    }

    private func parseResponse(url: String, body: String) {
        guard body.count < 1_800_000 else { return }
        let normalized = body.replacingOccurrences(of: "\\/", with: "/").replacingOccurrences(of: "&amp;", with: "&")
        if let data = normalized.data(using: .utf8),
           let json = try? JSONSerialization.jsonObject(with: data) {
            parseJSON(json, subtitleContext: url.lowercased().contains("subtitle"))
        }
        let pattern = #"https?:\/\/[^\s"'<>\\]+"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return }
        let ns = normalized as NSString
        for match in regex.matches(in: normalized, range: NSRange(location: 0, length: ns.length)) {
            let candidate = ns.substring(with: match.range).trimmingCharacters(in: CharacterSet(charactersIn: ".,;)]}"))
            addURL(candidate, headers: [:], label: "", language: "",
                   context: url.lowercased().contains("subtitle") ? "subtitle" : "resource")
        }
    }

    private func parseJSON(_ value: Any, subtitleContext: Bool, label: String = "", language: String = "") {
        if let array = value as? [Any] {
            array.forEach { parseJSON($0, subtitleContext: subtitleContext, label: label, language: language) }
            return
        }
        guard let object = value as? [String: Any] else { return }
        let lang = (object["language"] as? String) ?? (object["lang"] as? String) ?? (object["srclang"] as? String) ?? language
        let name = (object["label"] as? String) ?? (object["name"] as? String) ?? label
        let headers = stringMap(object["headers"])
        let type = ((object["type"] as? String) ?? (object["kind"] as? String) ?? "").lowercased()
        let isSubtitle = subtitleContext || type.contains("subtitle") || type.contains("caption") ||
            object["srclang"] != nil || object["language"] != nil && (object["file"] != nil || object["vtt"] != nil)
        let rawURL = (object["url"] as? String)
            ?? (object["src"] as? String)
            ?? (object["file"] as? String)
            ?? (object["playlist"] as? String)
            ?? (object["hlsMasterPlaylistUrl"] as? String)
            ?? (object["hlsManifestUrl"] as? String)
        if let rawURL {
            addURL(rawURL, headers: headers, label: name, language: lang,
                   context: isSubtitle ? "subtitle" : "resource")
        }
        for (key, child) in object {
            let keySubtitle = key.lowercased().contains("subtitle") || key.lowercased().contains("caption") || key.lowercased().contains("track")
            if ["url", "src", "file", "playlist", "hlsMasterPlaylistUrl", "hlsManifestUrl"].contains(key) { continue }
            parseJSON(child, subtitleContext: subtitleContext || keySubtitle, label: name, language: lang)
        }
    }

    private func addURL(
        _ raw: String,
        headers suppliedHeaders: [String: String],
        label: String,
        language rawLanguage: String,
        context: String
    ) {
        guard let url = absoluteURL(raw), let parsed = URLComponents(string: url),
              let host = parsed.host?.lowercased(), ["http", "https"].contains(parsed.scheme?.lowercased() ?? "") else { return }
        let path = parsed.path.lowercased()
        let isSubtitle = context == "subtitle" || looksLikeSubtitle(path, host: host)
        var headers = baseHeaders
        suppliedHeaders.forEach { headers[$0.key] = $0.value }
        if !cookies.isEmpty { headers["Cookie"] = cookies }

        if isSubtitle {
            let lang = detectLanguage(rawLanguage, label, url)
            guard lang == "ar" || lang == "en" else { return }
            var subtitleURL = url
            if path.lowercased().hasSuffix(".m3u8") {
                // HLS subtitle playlists are retained as VTT candidates only when the upstream
                // exposes a direct VTT path; the native player parser expects a text subtitle.
                subtitleURL = url
            }
            subtitles[subtitleURL] = PlayerSubtitleTrack(
                name: label.isEmpty ? (lang == "ar" ? "ترجمة عربية" : "English") : label,
                url: subtitleURL,
                languageCode: lang,
                headers: headers,
                mimeType: path.hasSuffix(".vtt") ? "text/vtt" : "application/x-subrip"
            )
            return
        }

        guard looksLikeMedia(path, host: host) else { return }
        let kind: MediaKind = path.hasSuffix(".mpd") || host.contains("mpddash") ? .dash : .hls
        let height = qualityHeight(url)
        let name = sourceName + (height > 0 ? " · \(height)p" : " · Auto")
        let key = canonical(url)
        servers[key] = PlayerServer(
            name: name,
            url: url,
            headers: headers,
            qualities: [PlayerQuality(label: height > 0 ? "\(height)p" : (kind == .dash ? "DASH" : "Auto"),
                                      bitrate: 0, fps: nil, requiredMbps: 0)],
            healthScore: height > 0 ? min(98, 65 + height / 100) : 65
        )
    }

    private var sourceName: String {
        switch source {
        case .vixSrc: return "VixSrc"
        case .cinemaOS: return "CinemaOS"
        case .aniEmbed: return "AniEmbed"
        case .animeEmbed: return "AnimeEmbed"
        }
    }

    private var baseHeaders: [String: String] {
        ["User-Agent": userAgent, "Referer": pageURL.absoluteString, "Origin": origin]
    }

    private func signedVixURL(url: String, token: String?, expires: String?) -> String {
        guard var parts = URLComponents(string: url), parts.scheme == "https" else { return url }
        var items = parts.queryItems ?? []
        func set(_ key: String, _ value: String?) {
            guard let value, !value.isEmpty, value != "null" else { return }
            items.removeAll { $0.name == key }
            items.append(URLQueryItem(name: key, value: value))
        }
        set("token", token)
        set("expires", expires)
        set("h", "1")
        set("lang", "en")
        parts.queryItems = items
        return parts.url?.absoluteString ?? url
    }

    private func absoluteURL(_ raw: String) -> String? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\\u0026", with: "&")
            .replacingOccurrences(of: "\\/", with: "/")
        guard !trimmed.isEmpty,
              let url = URL(string: trimmed, relativeTo: pageURL)?.absoluteURL,
              ["http", "https"].contains(url.scheme?.lowercased() ?? ""),
              url.user == nil, url.password == nil else { return nil }
        return url.absoluteString
    }

    private func looksLikeMedia(_ path: String, host: String) -> Bool {
        if path.hasSuffix(".mpd") || path.hasSuffix(".m3u8") || path.hasSuffix(".m3u8.png") ||
            path.hasSuffix(".mp4") || path.hasSuffix(".webm") || path.hasSuffix(".m4v") { return true }
        if path.contains("/media/") || path.contains("master.txt") || path.contains("playlist.txt") ||
            path.contains("/playlist/") || path.contains("/m3u8-proxy") || path.hasSuffix("/api/hlsproxy") { return true }
        if source == .cinemaOS &&
            ((host.contains("mpddash") && path.hasPrefix("/p/")) ||
             (host == "holly.cinemaos.in" && path.hasPrefix("/p/"))) { return true }
        if source == .animeEmbed && path.contains("/media/") { return true }
        return false
    }

    private func looksLikeSubtitle(_ path: String, host: String) -> Bool {
        [".srt", ".vtt", ".ass", ".ssa", ".ttml", ".dfxp"].contains(where: { path.hasSuffix($0) }) ||
            path.contains("/subtitle/") || path.contains("/subtitles/") || path.contains("/caption/") || path.contains("/captions/")
    }

    private func detectLanguage(_ raw: String, _ label: String, _ url: String) -> String {
        let value = "\(raw) \(label) \(url)".lowercased()
        if value.contains("arab") || value.contains("عرب") ||
            value.range(of: #"(^|[^a-z])(ar|ara)([^a-z]|$)"#, options: .regularExpression) != nil { return "ar" }
        if value.contains("english") ||
            value.range(of: #"(^|[^a-z])(en|eng)([^a-z]|$)"#, options: .regularExpression) != nil { return "en" }
        return ""
    }

    private func qualityHeight(_ value: String) -> Int {
        let lower = value.lowercased()
        let pattern = #"(4320|2160|1440|1080|720|576|540|480|360)"#
        guard let regex = try? NSRegularExpression(pattern: pattern),
              let match = regex.firstMatch(in: lower, range: NSRange(lower.startIndex..<lower.endIndex, in: lower)),
              let range = Range(match.range(at: 1), in: lower) else { return 0 }
        return Int(lower[range]) ?? 0
    }

    private func canonical(_ raw: String) -> String {
        guard var parts = URLComponents(string: raw) else { return raw }
        parts.fragment = nil
        return parts.url?.absoluteString.lowercased() ?? raw.lowercased()
    }

    private func stringMap(_ value: Any?) -> [String: String] {
        if let map = value as? [String: String] { return map }
        if let map = value as? [String: Any] { return map.compactMapValues { $0 as? String } }
        return [:]
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        let originHost = URL(string: origin)?.host ?? ""
        webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { [weak self] cookies in
            let header = cookies
                .filter { !originHost.isEmpty && $0.domain.contains(originHost) }
                .map { "\($0.name)=\($0.value)" }
                .joined(separator: "; ")
            Task { @MainActor in
                if !header.isEmpty { self?.cookies = header }
            }
        }
        webView.evaluateJavaScript(Self.scanScript, completionHandler: nil)
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        poll()
    }

    /// Stops the hidden page immediately (player closed / user cancelled).
    func cancel() {
        guard !finished else { return }
        servers = [:]
        subtitles = [:]
        finish()
    }

    private func finish() {
        guard !finished else { return }
        webView?.evaluateJavaScript("try{document.querySelectorAll('video,audio').forEach(m=>{m.pause();m.removeAttribute('src');m.load();});}catch(_){}", completionHandler: nil)
        finished = true
        pollTimer?.invalidate()
        pollTimer = nil
        webView?.stopLoading()
        webView?.navigationDelegate = nil
        webView?.configuration.userContentController.removeScriptMessageHandler(forName: "apixSource")
        webView?.removeFromSuperview()
        webView = nil
        let result = WebSourceResolution(
            servers: servers.values.sorted { $0.healthScore > $1.healthScore },
            subtitles: Array(subtitles.values)
        )
        let callback = completion
        completion = nil
        callback?(result)
    }

    private static let muteScript = """
    (() => {
      if (window.__apixMuted) return;
      window.__apixMuted = true;
      try {
        const proto = HTMLMediaElement.prototype;
        const mutedDesc = Object.getOwnPropertyDescriptor(proto, 'muted');
        const volumeDesc = Object.getOwnPropertyDescriptor(proto, 'volume');
        if (mutedDesc && mutedDesc.set) {
          Object.defineProperty(proto, 'muted', {
            configurable: true, enumerable: mutedDesc.enumerable,
            get() { return mutedDesc.get.call(this); },
            set(_) { mutedDesc.set.call(this, true); }
          });
        }
        if (volumeDesc && volumeDesc.set) {
          Object.defineProperty(proto, 'volume', {
            configurable: true, enumerable: volumeDesc.enumerable,
            get() { return volumeDesc.get.call(this); },
            set(_) { volumeDesc.set.call(this, 0); }
          });
        }
        const silence = m => { try { m.muted = true; m.volume = 0; m.setAttribute('muted', ''); } catch (_) {} };
        const originalPlay = proto.play;
        proto.play = function() { silence(this); return originalPlay.apply(this, arguments); };
        const scan = () => { try { document.querySelectorAll('video,audio').forEach(silence); } catch (_) {} };
        document.addEventListener('play', e => { if (e.target instanceof HTMLMediaElement) silence(e.target); }, true);
        document.addEventListener('volumechange', e => { if (e.target instanceof HTMLMediaElement && (!e.target.muted || e.target.volume > 0)) silence(e.target); }, true);
        new MutationObserver(scan).observe(document.documentElement || document, {childList: true, subtree: true});
        setInterval(scan, 300);
        scan();
      } catch (_) {}
      try {
        const Ctx = window.AudioContext || window.webkitAudioContext;
        if (Ctx) {
          const Silent = function() {
            const ctx = new Ctx(...arguments);
            try { ctx.suspend(); } catch (_) {}
            try { ctx.resume = () => Promise.resolve(); } catch (_) {}
            return ctx;
          };
          Silent.prototype = Ctx.prototype;
          window.AudioContext = Silent;
          window.webkitAudioContext = Silent;
        }
      } catch (_) {}
    })();
    """

    private static let captureScript = """
    (() => {
      if (window.__apixMediaCapture) return;
      window.__apixMediaCapture = true;
      const send = value => { try { window.webkit.messageHandlers.apixSource.postMessage(value); } catch (_) {} };
      const absolute = value => { try { return new URL(value, location.href).href; } catch (_) { return ''; } };
      const resources = () => {
        try {
          (performance.getEntriesByType('resource') || []).forEach(entry => {
            const url = absolute(entry.name || '');
            if (url) send({type:'resource', url});
          });
          document.querySelectorAll('video,source').forEach(node => {
            const url = absolute(node.currentSrc || node.src || node.getAttribute('src') || '');
            if (url) send({type:'resource', url});
          });
          document.querySelectorAll('track').forEach(node => {
            const url = absolute(node.src || node.getAttribute('src') || '');
            if (url) send({type:'track', url, language:node.srclang || '', label:node.label || ''});
          });
        } catch (_) {}
      };
      const master = () => {
        try {
          const p = window.masterPlaylist;
          if (typeof p === 'string') send({type:'master', url:absolute(p)});
          else if (p) send({type:'master', url:absolute(p.url || p.src || p.playlistUrl || p.playlist || ''), token:p.token || '', expires:p.expires == null ? '' : String(p.expires), subtitles:p.subtitles || p.tracks || []});
        } catch (_) {}
      };
      const watched = /api\\/relay\\/scrape|internal\\/source|rest\\/api\\/sources|source|subtitle/i;
      try {
        if (typeof window.fetch === 'function') {
          const originalFetch = window.fetch;
          window.fetch = function(input, init) {
            const raw = typeof input === 'string' ? input : (input && input.url) || '';
            const target = absolute(raw);
            const promise = originalFetch.apply(this, arguments);
            if (watched.test(raw)) {
              promise.then(response => {
                try { response.clone().text().then(body => send({type:'response', url:target, body:String(body).slice(0,1750000)})).catch(() => {}); } catch (_) {}
              }).catch(() => {});
            }
            return promise;
          };
        }
      } catch (_) {}
      try {
        const originalOpen = XMLHttpRequest.prototype.open;
        const originalSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function(method, url) {
          this.__apixURL = String(url || '');
          return originalOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function() {
          const xhr = this;
          if (watched.test(xhr.__apixURL || '')) {
            xhr.addEventListener('load', () => {
              try {
                send({type:'response', url:absolute(xhr.__apixURL), body:String(xhr.responseText || '').slice(0,1750000)});
              } catch (_) {}
            });
          }
          return originalSend.apply(this, arguments);
        };
      } catch (_) {}
      try {
        const cookie = document.cookie || '';
        if (cookie) send({type:'cookie', value:cookie});
        new PerformanceObserver(() => resources()).observe({entryTypes:['resource']});
      } catch (_) {}
      const play = () => {
        try {
          const video = document.querySelector('video');
          if (video && video.paused) video.play().catch(() => {});
          if (!window.__apixPlayAttempted) {
            const button = document.querySelector(
              '.plyr__control--overlaid, .vjs-big-play-button, .jw-display-icon-container, .play-button, .play-btn, [aria-label*="play" i]'
            );
            if (button) { window.__apixPlayAttempted = true; button.click(); }
          }
        } catch (_) {}
      };
      setInterval(() => { resources(); master(); play(); }, 500);
      resources(); master(); play();
    })();
    """

    private static let scanScript = "try { if (window.__apixMediaCapture) { (performance.getEntriesByType('resource') || []).forEach(() => {}); } } catch (_) {}"
}

#endif
