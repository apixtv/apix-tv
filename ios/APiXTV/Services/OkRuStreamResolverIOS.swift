import Foundation
#if !os(tvOS)
import WebKit
#endif
import UIKit

/// Resolves a direct OK.ru video/videoembed link to its HLS playlist.
/// Mirrors Android OkRuExtractor: normal WebKit page load, capture the HLS
/// resource URL, and use videoPlayerMetadata as a cookie-backed fallback.
@MainActor
enum OkRuStreamResolverIOS {
    private static let cacheTTL: TimeInterval = 15 * 60
    private static let cachePrefix = "apix_okru_hls_"
    private static let userAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15"

#if !os(tvOS)
    private static var activeCaptures: [String: OkRuWebCapture] = [:]
#endif

    static func isLiveURL(_ raw: String) -> Bool {
        guard let url = URL(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)),
              let host = url.host?.lowercased() else { return false }
        let validHost = host == "ok.ru" || host.hasSuffix(".ok.ru")
            || host == "odnoklassniki.ru" || host.hasSuffix(".odnoklassniki.ru")
        guard validHost else { return false }
        let path = url.path.lowercased()
        return (path.contains("/video/") || path.contains("/videoembed/")) && !path.hasSuffix(".mp4")
    }

    static func videoID(from raw: String) -> String? {
        guard let url = URL(string: raw),
              let host = url.host?.lowercased(),
              host == "ok.ru" || host.hasSuffix(".ok.ru") ||
              host == "odnoklassniki.ru" || host.hasSuffix(".odnoklassniki.ru") else {
            return nil
        }
        let parts = url.path.split(separator: "/").map(String.init)
        guard let index = parts.firstIndex(where: { $0 == "video" || $0 == "videoembed" }),
              parts.indices.contains(index + 1) else { return nil }
        let id = parts[index + 1].split(separator: ".").first.map(String.init) ?? ""
        return id.range(of: #"^\d{5,30}$"#, options: .regularExpression) != nil ? id : nil
    }

    static func resolve(_ raw: String) async -> String? {
        guard isLiveURL(raw), let id = videoID(from: raw) else { return nil }
        #if os(tvOS)
        // No WKWebView on tvOS: only a still-valid cached playlist can be used.
        let cacheKeyTV = cachePrefix + id
        if let cached = UserDefaults.standard.string(forKey: cacheKeyTV),
           let date = UserDefaults.standard.object(forKey: cacheKeyTV + "_at") as? Date,
           Date().timeIntervalSince(date) < cacheTTL {
            return cached
        }
        return nil
        #else
        let cacheKey = cachePrefix + id
        if let cached = UserDefaults.standard.string(forKey: cacheKey),
           let date = UserDefaults.standard.object(forKey: cacheKey + "_at") as? Date,
           Date().timeIntervalSince(date) < cacheTTL {
            return cached
        }

        let captureID = UUID().uuidString
        return await withCheckedContinuation { continuation in
            let capture = OkRuWebCapture(videoID: id, userAgent: userAgent) { result in
                if let result, result.hasPrefix("https://") {
                    UserDefaults.standard.set(result, forKey: cacheKey)
                    UserDefaults.standard.set(Date(), forKey: cacheKey + "_at")
                }
                activeCaptures.removeValue(forKey: captureID)
                continuation.resume(returning: result)
            }
            activeCaptures[captureID] = capture
            capture.start()
        }
        #endif
    }

    static func clearCache(for raw: String) {
        guard let id = videoID(from: raw) else { return }
        UserDefaults.standard.removeObject(forKey: cachePrefix + id)
        UserDefaults.standard.removeObject(forKey: cachePrefix + id + "_at")
    }
}

#if !os(tvOS)
@MainActor
private final class OkRuWebCapture: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
    private let videoID: String
    private let userAgent: String
    private var completion: ((String?) -> Void)?
    private var webView: WKWebView?
    private var finished = false
    private var pageCookie = ""

    init(videoID: String, userAgent: String, completion: @escaping (String?) -> Void) {
        self.videoID = videoID
        self.userAgent = userAgent
        self.completion = completion
    }

    func start() {
        let content = WKUserContentController()
        content.add(self, name: "apixOkru")
        content.addUserScript(WKUserScript(source: Self.captureScript,
                                           injectionTime: .atDocumentEnd,
                                           forMainFrameOnly: false))
        let configuration = WKWebViewConfiguration()
        configuration.userContentController = content
        configuration.allowsInlineMediaPlayback = true
        configuration.mediaTypesRequiringUserActionForPlayback = []
        let browser = WKWebView(frame: CGRect(x: 0, y: 0, width: 2, height: 2), configuration: configuration)
        browser.customUserAgent = userAgent
        browser.navigationDelegate = self
        browser.isOpaque = false
        browser.alpha = 0.01
        browser.backgroundColor = .black
        browser.scrollView.isScrollEnabled = false
        webView = browser

        // Keep the WebKit instance attached to the foreground window so media
        // playback and its normal resource requests are allowed to start.
        if let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first,
           let window = scene.windows.first(where: { $0.isKeyWindow }) {
            window.addSubview(browser)
        }
        let embed = URL(string: "https://ok.ru/videoembed/\(videoID)?nochat=1&autoplay=1")!
        browser.load(URLRequest(url: embed, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20))
        DispatchQueue.main.asyncAfter(deadline: .now() + 19) { [weak self] in
            self?.finish(nil)
        }
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard !finished, let candidate = message.body as? String,
              candidate.lowercased().contains(".m3u8"),
              candidate.hasPrefix("https://") else { return }
        finish(candidate.replacingOccurrences(of: "\\u0026", with: "&"))
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        guard !finished else { return }
        webView.evaluateJavaScript(Self.fallbackInfoScript) { [weak self] result, _ in
            guard let self, !self.finished,
                  let value = result as? [String: Any] else { return }
            self.pageCookie = value["cookie"] as? String ?? ""
            let tkn = value["tkn"] as? String ?? ""
            Task { await self.requestMetadata(tkn: tkn) }
        }
        // Try playing through the same visible page controls as the Android WebView path.
        webView.evaluateJavaScript(Self.playScript, completionHandler: nil)
    }

    private func requestMetadata(tkn: String) async {
        guard !finished else { return }
        let storeCookies = await withCheckedContinuation { continuation in
            guard let cookieStore = webView?.configuration.websiteDataStore.httpCookieStore else {
                continuation.resume(returning: "")
                return
            }
            cookieStore.getAllCookies { cookies in
                let joined = cookies
                    .filter { $0.domain.contains("ok.ru") || $0.domain.contains("odnoklassniki.ru") }
                    .map { "\($0.name)=\($0.value)" }
                    .joined(separator: "; ")
                continuation.resume(returning: joined)
            }
        }
        let cookie = [storeCookies, pageCookie].filter { !$0.isEmpty }.joined(separator: "; ")
        guard !cookie.isEmpty else { return }

        do {
            var components = URLComponents(string: "https://ok.ru/dk")!
            components.queryItems = [
                URLQueryItem(name: "cmd", value: "videoPlayerMetadata"),
                URLQueryItem(name: "mid", value: videoID)
            ]
            var request = URLRequest(url: components.url!, timeoutInterval: 14)
            request.httpMethod = "POST"
            request.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
            request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
            request.setValue(cookie, forHTTPHeaderField: "Cookie")
            request.setValue("https://ok.ru/video/\(videoID)", forHTTPHeaderField: "Referer")
            request.setValue("https://ok.ru", forHTTPHeaderField: "Origin")
            request.setValue("application/json, */*", forHTTPHeaderField: "Accept")
            request.setValue("XMLHttpRequest", forHTTPHeaderField: "X-Requested-With")
            if !tkn.isEmpty { request.setValue(tkn, forHTTPHeaderField: "tkn") }
            request.httpBody = "gwt.requested=1".data(using: .utf8)

            let (data, response) = try await URLSession.shared.data(for: request)
            guard !finished, (response as? HTTPURLResponse)?.statusCode == 200,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }

            let hls = (root["hlsMasterPlaylistUrl"] as? String)
                .flatMap { $0.isEmpty ? nil : $0 }
                ?? (root["hlsManifestUrl"] as? String).flatMap { $0.isEmpty ? nil : $0 }
            if let hls, hls.hasPrefix("https://") {
                finish(hls.replacingOccurrences(of: "\\u0026", with: "&"))
                return
            }
            if let videos = root["videos"] as? [[String: Any]] {
                let preferred = ["1080", "720", "480", "360", "240"]
                var map: [String: String] = [:]
                for row in videos {
                    guard let name = row["name"] as? String,
                          let url = row["url"] as? String, url.hasPrefix("https://") else { continue }
                    map[name] = url
                }
                if let selected = preferred.compactMap({ map[$0] }).first {
                    finish(selected)
                    return
                }
                finish(map.values.first)
            }
        } catch {
            // The page may still expose an HLS resource through the JS observer.
        }
    }

    private func finish(_ result: String?) {
        guard !finished else { return }
        finished = true
        webView?.stopLoading()
        webView?.navigationDelegate = nil
        webView?.configuration.userContentController.removeScriptMessageHandler(forName: "apixOkru")
        webView?.removeFromSuperview()
        webView = nil
        let callback = completion
        completion = nil
        callback?(result)
    }

    private static let captureScript = """
    (() => {
      const send = value => {
        if (!value || typeof value !== 'string') return;
        if (value.startsWith('https://') && value.toLowerCase().includes('.m3u8')) {
          try { window.webkit.messageHandlers.apixOkru.postMessage(value); } catch (_) {}
        }
      };
      const scan = () => {
        try {
          performance.getEntriesByType('resource').forEach(entry => send(entry.name));
          document.querySelectorAll('video, source').forEach(node => {
            send(node.currentSrc || node.src || node.getAttribute('src') || '');
          });
        } catch (_) {}
      };
      try {
        new PerformanceObserver(list => list.getEntries().forEach(entry => send(entry.name)))
          .observe({ entryTypes: ['resource'] });
      } catch (_) {}
      setInterval(scan, 300);
      document.addEventListener('click', scan, true);
      scan();
    })();
    """

    private static let playScript = """
    (() => {
      try {
        const video = document.querySelector('video');
        if (video) { video.muted = true; video.play().catch(() => {}); }
        ['[data-action=play]', '.vid-play-big', '.vid-controls_play', '.vp-play']
          .forEach(selector => { const button = document.querySelector(selector); if (button) button.click(); });
      } catch (_) {}
    })();
    """

    private static let fallbackInfoScript = """
    (() => {
      const html = document.documentElement ? document.documentElement.innerHTML : '';
      const match = html.match(/(?:tkn|token)\\s*["'=:\\s]+([A-Za-z0-9._-]{6,200})/i);
      return {
        cookie: document.cookie || '',
        tkn: match ? match[1] : '',
        current: (document.querySelector('video') || {}).currentSrc || ''
      };
    })();
    """
}

#endif
