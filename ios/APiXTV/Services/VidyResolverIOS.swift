import Foundation

private enum VidyPayloadIOS {
    private static let golden: UInt32 = 2_654_435_769

    private static func mix32(_ input: UInt32) -> UInt32 {
        var value = input
        value ^= value >> 16
        value = value &* 2_246_822_507
        value ^= value >> 13
        value = value &* 3_266_489_909
        value ^= value >> 16
        return value
    }

    private static func fnv1a32(_ text: String) -> UInt32 {
        var hash: UInt32 = 2_166_136_261
        for codeUnit in text.utf16 {
            hash = (hash ^ UInt32(codeUnit)) &* 16_777_619
        }
        return hash
    }

    private static func rotateLeft(_ value: UInt32, _ amount: Int) -> UInt32 {
        let shift = amount & 31
        guard shift != 0 else { return value }
        return (value << UInt32(shift)) | (value >> UInt32(32 - shift))
    }

    private struct KeyStream {
        private var state = [UInt32](repeating: 0, count: 61)
        private var initialized = [Bool](repeating: false, count: 61)
        private var accumulator: UInt32
        private var counter: UInt32 = 0

        init(seed: String, mediaID: Int) {
            var value = mix32(mix32(fnv1a32(seed)) ^ mix32(UInt32(bitPattern: Int32(truncatingIfNeeded: mediaID)) ^ golden))
            for index in 0..<8 {
                let slot = Int(value % 61)
                value = rotateLeft(value &+ golden, 7 + (7 & index))
                state[slot] = value ^ mix32(value)
                initialized[slot] = true
                value = mix32(value &+ UInt32(slot))
            }
            accumulator = mix32(0xA5A5A5A5 ^ value)
        }

        mutating func next() -> UInt32 {
            let previous = accumulator
            let slot = Int(previous % 61)
            let exists = initialized[slot]
            let mask: UInt32 = exists ? UInt32.max : 0
            let current = exists ? state[slot] : 0
            let counterMask = current ^ (golden &* (counter &+ 1))
            let mixedInput = (previous ^ counterMask) | (previous & counterMask & mask)
            let rotatedA = rotateLeft(mixedInput &+ previous, 31 & slot)
            let rotatedB = rotateLeft(previous, 31 & (slot * 7))
            let next = mix32((rotatedA ^ rotatedB) &+ golden)
            state[slot] = next
            initialized[slot] = true
            accumulator = next
            counter &+= 1
            return next
        }
    }

    static func decode(_ encoded: String, seed: String, mediaID: Int) -> String? {
        var normalized = encoded.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = normalized.count % 4
        if remainder > 0 { normalized += String(repeating: "=", count: 4 - remainder) }
        guard let cipher = Data(base64Encoded: normalized) else { return nil }

        var stream = KeyStream(seed: seed, mediaID: mediaID)
        var plain = [UInt8](repeating: 0, count: cipher.count)
        let encrypted = [UInt8](cipher)
        var offset = 0
        while offset < encrypted.count {
            let word = stream.next()
            for index in 0..<4 where offset < encrypted.count {
                let keyByte = UInt8((word >> UInt32(index * 8)) & 0xff)
                plain[offset] = encrypted[offset] ^ keyByte
                offset += 1
            }
        }
        guard plain.count >= 4,
              plain[0] == 109, plain[1] == 118, plain[2] == 109, plain[3] == 49 else {
            return nil
        }
        return String(data: Data(plain.dropFirst(4)), encoding: .utf8)
    }
}

enum VidyResolverIOS {
    private static let apiOrigin = "https://api.wecollege.net"
    private static let vidyOrigin = "https://www.vidy.st"
    private static let userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36"
    private static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 18
        configuration.timeoutIntervalForResource = 35
        configuration.httpAdditionalHeaders = [
            "User-Agent": userAgent,
            "Origin": vidyOrigin,
            "Referer": vidyOrigin + "/",
            "Accept-Encoding": "identity"
        ]
        return URLSession(configuration: configuration)
    }()

    static func resolve(item: MediaItem, season: Int?, episode: Int?) async -> [PlayerServer] {
        do {
            guard let tmdbID = try await resolveTMDBID(item), tmdbID > 0 else { return [] }
            let isMovie = item.kind == .movie || item.isMovieFormat
            let mediaType = isMovie ? "movie" : "tv"
            let detailPath = "/3/\(mediaType)/\(tmdbID)?append_to_response=external_ids"
            let detail = try await MediaAPI().metadata(detailPath, language: "en-US")
            let external = detail["external_ids"] as? [String: Any] ?? [:]
            let title = ((detail["title"] as? String) ?? (detail["name"] as? String) ?? item.title)
            let yearSource = ((detail["release_date"] as? String) ?? (detail["first_air_date"] as? String) ?? item.year)
            let year = String(yearSource.prefix(4))
            let imdb = (external["imdb_id"] as? String) ?? item.imdbId

            let seedURL = try makeURL("\(apiOrigin)/seed", [
                URLQueryItem(name: "mediaId", value: String(tmdbID))
            ])
            let seedJSON = try await getJSONText(seedURL)
            guard let seed = (try JSONSerialization.jsonObject(with: Data(seedJSON.utf8)) as? [String: Any])?["seed"] as? String,
                  !seed.isEmpty else { return [] }

            // Android's client URL-encodes the title before adding it as a query parameter.
            // URLComponents then encodes the percent signs once more to match Vidy's client.
            let preEncodedTitle = title.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? title
            var items = [
                URLQueryItem(name: "title", value: preEncodedTitle),
                URLQueryItem(name: "mediaType", value: mediaType),
                URLQueryItem(name: "year", value: year),
                URLQueryItem(name: "tmdbId", value: String(tmdbID)),
                URLQueryItem(name: "enc", value: "2"),
                URLQueryItem(name: "seed", value: seed)
            ]
            if !isMovie {
                items.append(URLQueryItem(name: "seasonId", value: String(max(1, season ?? 1))))
                items.append(URLQueryItem(name: "episodeId", value: String(max(1, episode ?? 1))))
                if let total = detail["number_of_seasons"] as? Int, total > 0 {
                    items.append(URLQueryItem(name: "totalSeasons", value: String(total)))
                }
            }
            if imdb.hasPrefix("tt") { items.append(URLQueryItem(name: "imdbId", value: imdb)) }
            let sourceURL = try makeURL("\(apiOrigin)/miami/sources", items)
            let encrypted = try await getJSONText(sourceURL)
            guard encrypted.utf8.count <= 2_000_000,
                  let decoded = VidyPayloadIOS.decode(encrypted, seed: seed, mediaID: tmdbID),
                  let root = try JSONSerialization.jsonObject(with: Data(decoded.utf8)) as? [String: Any] else {
                return []
            }

            let rows = root["sources"] as? [[String: Any]] ?? []
            var seen = Set<String>()
            var servers: [PlayerServer] = []
            for row in rows {
                guard let raw = row["url"] as? String,
                      let url = safeURL(raw), url.lowercased().contains(".m3u8"),
                      seen.insert(url).inserted else { continue }
                let label = (row["quality"] as? String) ?? "Auto"
                let height = qualityHeight(label + " " + url)
                servers.append(PlayerServer(
                    name: "Vidy · \(label)",
                    url: url,
                    headers: playbackHeaders,
                    qualities: [PlayerQuality(label: label, bitrate: 0, fps: nil, requiredMbps: 0)],
                    healthScore: height > 0 ? min(98, 75 + height / 100) : 74
                ))
            }

            if servers.isEmpty, let playlist = root["playlist"] as? String, let url = safeURL(playlist) {
                servers = [PlayerServer(
                    name: "Vidy · Auto", url: url, headers: playbackHeaders,
                    qualities: [PlayerQuality(label: "Auto", bitrate: 0, fps: nil, requiredMbps: 0)],
                    healthScore: 75
                )]
            }
            return servers.sorted {
                qualityHeight($0.name) > qualityHeight($1.name)
            }
        } catch {
            print("APiX Vidy stream resolution failed: \(error.localizedDescription)")
            return []
        }
    }

    static func resolveSubtitles(item: MediaItem, season: Int?, episode: Int?) async -> [PlayerSubtitleTrack] {
        do {
            var imdb = item.imdbId
            if !imdb.hasPrefix("tt"), item.tmdbId > 0 {
                let type = (item.kind == .movie || item.isMovieFormat) ? "movie" : "tv"
                if let external = try? await MediaAPI().metadata("/3/\(type)/\(item.tmdbId)/external_ids"),
                   let value = external["imdb_id"] as? String {
                    imdb = value
                }
            }
            guard imdb.hasPrefix("tt") else { return [] }

            var query = [URLQueryItem(name: "id", value: imdb)]
            let isMovie = item.kind == .movie || item.isMovieFormat
            if !isMovie {
                query.append(URLQueryItem(name: "season", value: String(max(1, season ?? 1))))
                query.append(URLQueryItem(name: "episode", value: String(max(1, episode ?? 1))))
            }
            let url = try makeURL("https://subtitles.vidy.st/search", query)
            var request = URLRequest(url: url, timeoutInterval: 12)
            request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
            request.setValue(vidyOrigin, forHTTPHeaderField: "Origin")
            request.setValue(vidyOrigin + "/", forHTTPHeaderField: "Referer")
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            let (data, response) = try await session.data(for: request)
            guard (response as? HTTPURLResponse).map({ 200..<300 ~= $0.statusCode }) == true else { return [] }
            let root = try JSONSerialization.jsonObject(with: data)
            let rows = Self.findSubtitleRows(root)
            var counts: [String: Int] = [:]
            var output: [PlayerSubtitleTrack] = []
            for row in rows {
                let language = normalizeLanguage(row["language"] ?? row["languageCode"] ?? row["lang"] ?? row["display"] ?? row["label"])
                guard language == "ar" || language == "en", (counts[language] ?? 0) < 3 else { continue }
                let id = (row["id"] as? String) ?? (row["subtitleId"] as? String) ?? ""
                var rawURL = (row["downloadUrl"] as? String)
                    ?? (row["download_url"] as? String)
                    ?? (row["srtUrl"] as? String)
                    ?? (row["srt_url"] as? String)
                    ?? (row["vttUrl"] as? String)
                    ?? (row["url"] as? String)
                    ?? ""
                if rawURL.isEmpty, !id.isEmpty {
                    rawURL = "https://subtitles.vidy.st/download?id=\(id.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? id)"
                }
                guard let finalURL = safeURL(rawURL) else { continue }
                let ext = URL(string: finalURL)?.pathExtension.lowercased() ?? ""
                let mime: String
                if ext == "vtt" { mime = "text/vtt" }
                else if ext == "ass" || ext == "ssa" { mime = "text/x-ssa" }
                else { mime = "application/x-subrip" }
                output.append(PlayerSubtitleTrack(
                    name: language == "ar" ? "Vidy · العربية" : "Vidy · English",
                    url: finalURL, languageCode: language,
                    headers: ["User-Agent": userAgent, "Origin": vidyOrigin, "Referer": vidyOrigin + "/"],
                    mimeType: mime
                ))
                counts[language, default: 0] += 1
            }
            return output
        } catch {
            print("APiX Vidy subtitle lookup failed: \(error.localizedDescription)")
            return []
        }
    }

    private static func resolveTMDBID(_ item: MediaItem) async throws -> Int? {
        try await MediaAPI().resolveTMDBID(for: item)
    }

    private static func findSubtitleRows(_ value: Any) -> [[String: Any]] {
        if let array = value as? [[String: Any]] { return array }
        if let object = value as? [String: Any] {
            for key in ["subtitles", "results", "items", "tracks", "data", "result", "response"] {
                if let child = object[key], let rows = child as? [[String: Any]] { return rows }
            }
            return object.values.flatMap { findSubtitleRows($0) }
        }
        return []
    }

    private static func normalizeLanguage(_ value: Any?) -> String {
        let raw = (value as? String ?? "").lowercased()
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let code = raw.split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init) ?? raw
        if ["ar", "ara", "arabic"].contains(code) || raw.contains("عرب") || raw.contains("arabic") { return "ar" }
        if ["en", "eng", "english"].contains(code) || raw.contains("english") { return "en" }
        return ""
    }

    private static func getJSONText(_ url: URL) async throws -> String {
        try await getJSONText(url.absoluteString)
    }

    private static func getJSONText(_ rawURL: String) async throws -> String {
        guard let url = URL(string: rawURL) else { throw URLError(.badURL) }
        var request = URLRequest(url: url, timeoutInterval: 18)
        request.httpMethod = "GET"
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(vidyOrigin, forHTTPHeaderField: "Origin")
        request.setValue(vidyOrigin + "/", forHTTPHeaderField: "Referer")
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode else {
            throw URLError(.badServerResponse)
        }
        if let encoding = http.value(forHTTPHeaderField: "Content-Encoding"), !encoding.isEmpty,
           encoding.lowercased() != "identity" {
            throw URLError(.cannotDecodeContentData)
        }
        guard data.count <= 2_000_000,
              let body = String(data: data, encoding: .utf8),
              !body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw URLError(.cannotDecodeContentData)
        }
        return body.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func makeURL(_ raw: String, _ query: [URLQueryItem]) throws -> URL {
        guard var components = URLComponents(string: raw) else { throw URLError(.badURL) }
        components.queryItems = query
        guard let url = components.url else { throw URLError(.badURL) }
        return url
    }

    private static func safeURL(_ raw: String) -> String? {
        guard let components = URLComponents(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)),
              components.scheme?.lowercased() == "https",
              components.host != nil, components.user == nil, components.password == nil else { return nil }
        return components.url?.absoluteString
    }

    private static func qualityHeight(_ text: String) -> Int {
        let lower = text.lowercased()
        if lower.contains("4k") || lower.contains("2160") || lower.contains("uhd") { return 2160 }
        let regex = try? NSRegularExpression(pattern: "(4320|2160|1440|1080|720|576|540|480|360)")
        let range = NSRange(lower.startIndex..<lower.endIndex, in: lower)
        if let match = regex?.firstMatch(in: lower, range: range),
           let r = Range(match.range(at: 1), in: lower) {
            return Int(lower[r]) ?? 0
        }
        return 0
    }

    private static var playbackHeaders: [String: String] {
        ["User-Agent": userAgent, "Origin": vidyOrigin, "Referer": vidyOrigin + "/"]
    }
}
