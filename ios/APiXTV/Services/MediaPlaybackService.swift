import Foundation

private final class MediaPlaybackDiagnostics {
    var messages: [String] = []
    func append(_ message: String) { messages.append(message) }
}

enum MediaPlaybackUpdate {
    case servers([PlayerServer])
    case subtitles([PlayerSubtitleTrack])
}

final class MediaPlaybackService {
    private let api = MediaAPI()
    private let session = URLSession.shared

    /// Resolves every engine in parallel and reports each batch through `onUpdate` as soon as it
    /// arrives; the returned result is the final, complete list.
    func resolveStreaming(
        item: MediaItem,
        season: Int?,
        episode: MediaEpisode?,
        onUpdate: @escaping @MainActor (MediaPlaybackUpdate) -> Void
    ) async -> MediaPlaybackResult {
        let diagnostics = MediaPlaybackDiagnostics()
        let workerDiagnostics = MediaPlaybackDiagnostics()
        let providerDiagnostics = MediaPlaybackDiagnostics()
        let config = (try? await api.fetchMoviesConfig()) ?? [:]
        if (config["enabled"] as? Bool) == false {
            return MediaPlaybackResult(servers: [], subtitles: [], diagnostics: ["محرك الأفلام والمسلسلات معطل من لوحة التحكم"])
        }
        var lookupItem = item
        if item.kind == .anime && item.aniListId == 0 {
            lookupItem = (try? await api.fetchDetails(for: item)) ?? item
        }
        if lookupItem.kind == .anime && lookupItem.tmdbId <= 0 {
            lookupItem.tmdbId = (try? await api.resolveTMDBID(for: lookupItem)) ?? 0
        }

        let appEnabled = (config["enabled"] as? Bool) != false
        let subtitleConfig = config["subtitleEngines"] as? [String: Any] ?? [:]
        let internalSubtitleEnabled = (subtitleConfig["internal"] as? [String: Any])?["enabled"] as? Bool != false
        let animeEpisode = lookupItem.kind == .anime && !lookupItem.isMovieFormat && episode != nil
        let animeEntryID = episode?.aniListId ?? lookupItem.aniListId
        let vidyEnabled = appEnabled && (config["vidyEnabled"] as? Bool) != false
        let vixEnabled = appEnabled && (config["vixsrcEnabled"] as? Bool) != false && lookupItem.tmdbId > 0
        let cinemaEnabled = appEnabled && (config["cinemaOsEnabled"] as? Bool) != false
            && lookupItem.tmdbId > 0
        let animeOneEnabled = appEnabled && (config["animeSource1Enabled"] as? Bool) != false
            && animeEpisode && animeEntryID > 0
        let animeTwoEnabled = appEnabled && (config["animeSource2Enabled"] as? Bool) != false
            && animeEpisode && animeEntryID > 0

        let subtitleLanguages = subtitleConfig["requiredLanguages"] as? [String] ?? ["ar", "en"]
        func allowedSubtitles(_ tracks: [PlayerSubtitleTrack]) -> [PlayerSubtitleTrack] {
            tracks.compactMap { track in
                let language = normalizedSubtitleLanguage(track.languageCode)
                guard subtitleLanguages.contains(language), !track.url.isEmpty else { return nil }
                return PlayerSubtitleTrack(name: track.name, url: track.url, languageCode: language,
                                           headers: track.headers, mimeType: track.mimeType)
            }
        }

        // Android-style race: every engine starts at once and each one's servers are handed to
        // the player the moment that engine finishes, so playback begins with the first source
        // found ("سيرفر رئيسي 1") while the slower engines keep filling the list in background.
        enum Part {
            case servers(String, [PlayerServer], [PlayerSubtitleTrack])
            case freeSubtitles([PlayerSubtitleTrack])
        }
        var seenServerURLs = Set<String>()
        var seenSubtitleURLs = Set<String>()
        var allServers: [PlayerServer] = []
        var allSubtitles: [PlayerSubtitleTrack] = []
        var engineCounts: [String] = []
        var nextNumber = 1

        let item0 = lookupItem
        await withTaskGroup(of: Part.self) { group in
            group.addTask {
                .servers("Worker", await self.resolveEngine3(
                    item: item0, season: season, episode: episode?.number, config: config,
                    diagnostics: workerDiagnostics
                ), [])
            }
            group.addTask {
                .servers("مزودات", await self.resolveConfiguredProviders(
                    item: item0, season: season, episode: episode?.number, config: config,
                    diagnostics: providerDiagnostics
                ), [])
            }
            group.addTask {
                .servers("Vidy", await self.resolveVidy(
                    enabled: vidyEnabled, item: item0, season: season, episode: episode?.number
                ), [])
            }
            group.addTask {
                let r = await self.resolveVix(enabled: vixEnabled, item: item0, season: season, episode: episode)
                return .servers("VixSrc", r.servers, r.subtitles)
            }
            group.addTask {
                let r = await self.resolveCinemaOS(enabled: cinemaEnabled, item: item0, season: season, episode: episode)
                return .servers("CinemaOS", r.servers, r.subtitles)
            }
            group.addTask {
                let r = await self.resolveAniEmbed(enabled: animeOneEnabled, item: item0, season: season, episode: episode)
                return .servers("AniEmbed", r.servers, r.subtitles)
            }
            group.addTask {
                let r = await self.resolveAnimeEmbed(enabled: animeTwoEnabled, item: item0, season: season, episode: episode)
                return .servers("AnimeEmbed", r.servers, r.subtitles)
            }
            group.addTask {
                var initial: [PlayerSubtitleTrack] = []
                if vidyEnabled && internalSubtitleEnabled {
                    initial = await VidyResolverIOS.resolveSubtitles(
                        item: item0, season: season, episode: episode?.number
                    )
                }
                return .freeSubtitles(await self.resolveSubtitles(
                    item: item0, season: season, episode: episode, config: config,
                    initialTracks: initial, includePaidFallback: false, diagnostics: diagnostics
                ))
            }

            for await part in group {
                var newSubtitles: [PlayerSubtitleTrack] = []
                switch part {
                case let .servers(engine, servers, subtitles):
                    engineCounts.append("\(engine) \(servers.count)")
                    let engineSubtitles = allowedSubtitles(subtitles)
                    newSubtitles = engineSubtitles
                    let fresh = servers.filter { !$0.url.isEmpty && seenServerURLs.insert($0.url).inserted }
                    // Viewers never see provider names: one source's qualities are merged into one
                    // server, then numbered in arrival order.
                    var named: [PlayerServer] = []
                    for server in NativePlayerCoordinator.groupQualityServers(fresh) {
                        named.append(PlayerServer(
                            name: "سيرفر رئيسي \(nextNumber)", url: server.url, headers: server.headers,
                            clearKey: server.clearKey, qualities: server.qualities,
                            subtitles: engineSubtitles.isEmpty ? server.subtitles : engineSubtitles,
                            audioSources: server.audioSources, healthScore: server.healthScore
                        ))
                        nextNumber += 1
                    }
                    if !named.isEmpty {
                        allServers.append(contentsOf: named)
                        await onUpdate(.servers(named))
                    }
                case let .freeSubtitles(tracks):
                    newSubtitles = tracks
                }
                let freshSubtitles = newSubtitles.filter { seenSubtitleURLs.insert($0.url).inserted }
                if !freshSubtitles.isEmpty {
                    allSubtitles.append(contentsOf: freshSubtitles)
                    await onUpdate(.subtitles(freshSubtitles))
                }
            }
        }

        // Paid-key fallback only after every free engine answered without Arabic.
        if !Task.isCancelled && !allSubtitles.contains(where: { $0.languageCode == "ar" }) {
            let paid = await resolveSubtitles(
                item: lookupItem, season: season, episode: episode, config: config,
                includeFree: false, diagnostics: diagnostics
            ).filter { seenSubtitleURLs.insert($0.url).inserted }
            if !paid.isEmpty {
                allSubtitles.append(contentsOf: paid)
                await onUpdate(.subtitles(paid))
            }
        }

        diagnostics.messages.append(contentsOf: workerDiagnostics.messages)
        diagnostics.messages.append(contentsOf: providerDiagnostics.messages)
        diagnostics.append("محركات الفيديو: " + engineCounts.joined(separator: "، "))
        diagnostics.append("الترجمات: \(allSubtitles.count) مسار")
        return MediaPlaybackResult(servers: allServers, subtitles: allSubtitles, diagnostics: diagnostics.messages)
    }

    private func resolveVidy(
        enabled: Bool, item: MediaItem, season: Int?, episode: Int?
    ) async -> [PlayerServer] {
        guard enabled else { return [] }
        return await VidyResolverIOS.resolve(item: item, season: season, episode: episode)
    }

    private func resolveVix(
        enabled: Bool, item: MediaItem, season: Int?, episode: MediaEpisode?
    ) async -> WebSourceResolution {
        guard enabled else { return WebSourceResolution() }
        return await WebSourceResolverIOS.resolve(source: .vixSrc, item: item, season: season, episode: episode)
    }

    private func resolveCinemaOS(
        enabled: Bool, item: MediaItem, season: Int?, episode: MediaEpisode?
    ) async -> WebSourceResolution {
        guard enabled else { return WebSourceResolution() }
        return await WebSourceResolverIOS.resolve(source: .cinemaOS, item: item, season: season, episode: episode)
    }

    private func resolveAniEmbed(
        enabled: Bool, item: MediaItem, season: Int?, episode: MediaEpisode?
    ) async -> WebSourceResolution {
        guard enabled else { return WebSourceResolution() }
        return await WebSourceResolverIOS.resolve(source: .aniEmbed, item: item, season: season, episode: episode)
    }

    private func resolveAnimeEmbed(
        enabled: Bool, item: MediaItem, season: Int?, episode: MediaEpisode?
    ) async -> WebSourceResolution {
        guard enabled else { return WebSourceResolution() }
        return await WebSourceResolverIOS.resolve(source: .animeEmbed, item: item, season: season, episode: episode)
    }

    // MARK: - Movie Engine 3 (ordered Worker failover)

    private func resolveEngine3(
        item: MediaItem,
        season: Int?,
        episode: Int?,
        config: [String: Any],
        diagnostics: MediaPlaybackDiagnostics
    ) async -> [PlayerServer] {
        let settings = config["movieEngine3"] as? [String: Any] ?? [:]
        guard (settings["enabled"] as? Bool) == true else {
            diagnostics.append("محرك Worker غير مفعّل")
            return []
        }
        let workers = (settings["workers"] as? [String] ??
                       settings["urls"] as? [String] ??
                       settings["workerUrls"] as? [String] ?? [])
            .compactMap(normalizeWorkerURL)
        guard !workers.isEmpty else {
            diagnostics.append("لا توجد روابط Worker لمحرك الأفلام")
            return []
        }

        let isMovie = item.kind == .movie || item.isMovieFormat
        let payload: [String: Any] = [
            "schemaVersion": 1,
            "engine": "apix-movie-engine-3",
            "type": isMovie ? "movie" : item.kind.gatewayType,
            "kind": item.kind.gatewayType,
            "tmdbId": item.tmdbId > 0 ? item.tmdbId as Any : NSNull(),
            "imdbId": item.imdbId.isEmpty ? NSNull() : item.imdbId as Any,
            "aniListId": item.aniListId > 0 ? item.aniListId as Any : NSNull(),
            "title": item.title,
            "altTitles": item.alternativeTitles,
            "year": Int(item.year).map { $0 as Any } ?? NSNull(),
            "season": isMovie ? NSNull() : (season ?? 1) as Any,
            "episode": isMovie ? NSNull() : (episode ?? 1) as Any
        ]

        for (index, worker) in workers.prefix(5).enumerated() {
            do {
                var request = URLRequest(url: worker, timeoutInterval: 24)
                request.httpMethod = "POST"
                request.setValue("application/json", forHTTPHeaderField: "Content-Type")
                request.setValue("application/json", forHTTPHeaderField: "Accept")
                request.httpBody = try JSONSerialization.data(withJSONObject: payload)
                let (data, response) = try await session.data(for: request)
                guard let http = response as? HTTPURLResponse else { continue }
                let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
                let parsed = parseWorkerSources(root)
                if !parsed.isEmpty {
                    diagnostics.append("Worker \(index + 1): \(parsed.count) سيرفر")
                    return parsed
                }
                let exhausted = (root["workerStatus"] as? String)?.lowercased() == "exhausted"
                    || (root["status"] as? String)?.lowercased() == "quota_exhausted"
                if http.statusCode == 429 || http.statusCode >= 500 || exhausted {
                    diagnostics.append("Worker \(index + 1): انتقال للمصدر التالي")
                    continue
                }
                if http.statusCode == 200 && (root["ok"] as? Bool) == true {
                    diagnostics.append("Worker \(index + 1): لا توجد روابط")
                    return []
                }
                diagnostics.append("Worker \(index + 1): HTTP \(http.statusCode)")
            } catch {
                diagnostics.append("Worker \(index + 1): \(error.localizedDescription)")
            }
        }
        return []
    }

    private func parseWorkerSources(_ root: [String: Any]) -> [PlayerServer] {
        let rows = (root["results"] as? [[String: Any]])
            ?? (root["sources"] as? [[String: Any]])
            ?? (root["sourceResults"] as? [[String: Any]])
            ?? []
        var output: [PlayerServer] = []
        var seen = Set<String>()

        for (sourceIndex, row) in rows.enumerated() {
            let status = (row["status"] as? String ?? "success").lowercased()
            guard ["success", "partial", "ok", "complete"].contains(status) else { continue }
            let config = (row["config"] as? [String: Any])
                ?? (row["streamConfig"] as? [String: Any])
                ?? (row["payload"] as? [String: Any])
                ?? row
            let provider = (row["sourceName"] as? String)
                ?? (row["name"] as? String)
                ?? (config["sourceName"] as? String)
                ?? "مصدر \(sourceIndex + 1)"
            let rootHeaders = stringMap(config["headers"]) .merging(stringMap(config["customHeaders"])) { _, new in new }
            let rootDRM = config["drm"] as? [String: Any]
            let servers = config["servers"] as? [[String: Any]] ?? []

            if !servers.isEmpty {
                for (serverIndex, server) in servers.enumerated() {
                    let serverName = server["name"] as? String ?? "سيرفر \(serverIndex + 1)"
                    let headers = rootHeaders.merging(stringMap(server["headers"])) { _, new in new }
                    let drm = (server["drm"] as? [String: Any]) ?? rootDRM
                    let variants = server["variants"] as? [[String: Any]] ?? []
                    if !variants.isEmpty {
                        for variant in variants {
                            let url = variant["url"] as? String ?? ""
                            let finalHeaders = headers.merging(stringMap(variant["headers"])) { _, new in new }
                            appendServer(url: url, name: "\(provider) – \(serverName) \(variant["name"] as? String ?? "")",
                                         headers: finalHeaders, drm: (variant["drm"] as? [String: Any]) ?? drm,
                                         subtitleOwner: server, fallbackOwner: config, output: &output, seen: &seen)
                        }
                    } else {
                        appendServer(url: server["url"] as? String ?? "", name: "\(provider) – \(serverName)",
                                     headers: headers, drm: drm, subtitleOwner: server,
                                     fallbackOwner: config, output: &output, seen: &seen)
                    }
                }
            } else {
                let variants = config["variants"] as? [[String: Any]] ?? []
                if !variants.isEmpty {
                    for variant in variants {
                        let headers = rootHeaders.merging(stringMap(variant["headers"])) { _, new in new }
                        appendServer(url: variant["url"] as? String ?? "",
                                     name: "\(provider) – \(variant["name"] as? String ?? "جودة")",
                                     headers: headers, drm: (variant["drm"] as? [String: Any]) ?? rootDRM,
                                     subtitleOwner: variant, fallbackOwner: config, output: &output, seen: &seen)
                    }
                } else {
                    appendServer(url: config["url"] as? String ?? "", name: provider,
                                 headers: rootHeaders, drm: rootDRM,
                                 subtitleOwner: config, fallbackOwner: config, output: &output, seen: &seen)
                }
            }
        }
        return output
    }

    private func appendServer(
        url rawURL: String,
        name: String,
        headers: [String: String],
        drm: [String: Any]?,
        subtitleOwner: [String: Any],
        fallbackOwner: [String: Any],
        output: inout [PlayerServer],
        seen: inout Set<String>
    ) {
        guard let url = safeHTTPURL(rawURL), seen.insert(url).inserted else { return }
        let drmObject = drm ?? [:]
        let clearKey = (drmObject["clearKeyCombined"] as? String)
            ?? (drmObject["combined"] as? String)
            ?? {
                let kid = drmObject["keyId"] as? String ?? ""
                let key = drmObject["key"] as? String ?? ""
                return kid.isEmpty || key.isEmpty ? nil : "\(kid):\(key)"
            }()
        let trackRows = (subtitleOwner["subtitleTracks"] as? [[String: Any]])
            ?? (fallbackOwner["subtitleTracks"] as? [[String: Any]])
            ?? []
        let tracks = trackRows.compactMap { row -> PlayerSubtitleTrack? in
            guard let subtitleURL = safeHTTPURL(row["url"] as? String ?? "") else { return nil }
            return PlayerSubtitleTrack(
                name: row["name"] as? String ?? "ترجمة",
                url: subtitleURL,
                languageCode: (row["language"] as? String ?? "ar").lowercased(),
                headers: headers.merging(stringMap(row["headers"])) { _, new in new },
                mimeType: row["mimeType"] as? String ?? mimeType(for: subtitleURL)
            )
        }
        output.append(PlayerServer(name: name, url: url, headers: headers, clearKey: clearKey,
                                   qualities: [PlayerQuality(label: qualityLabel(name), bitrate: 0,
                                                             fps: nil, requiredMbps: 0)],
                                   subtitles: tracks, healthScore: max(40, 100 - output.count)))
    }

    // MARK: - Configured provider fallback (HTTP/regex/JSON rule subset)

    private func resolveConfiguredProviders(
        item: MediaItem,
        season: Int?,
        episode: Int?,
        config: [String: Any],
        diagnostics: MediaPlaybackDiagnostics
    ) async -> [PlayerServer] {
        let providers = config["providers"] as? [[String: Any]] ?? []
        var output: [PlayerServer] = []
        var seen = Set<String>()
        for provider in providers.prefix(30) where (provider["enabled"] as? Bool) != false {
            let name = provider["name"] as? String ?? provider["id"] as? String ?? "مصدر"
            guard var urlString = provider["url"] as? String, !urlString.isEmpty else { continue }
            urlString = expand(urlString, item: item, season: season, episode: episode)
            guard let url = URL(string: urlString), ["http", "https"].contains(url.scheme?.lowercased() ?? "") else { continue }
            var request = URLRequest(url: url, timeoutInterval: min(45, max(8, (provider["timeoutMs"] as? Double ?? 20000) / 1000)))
            request.httpMethod = "GET"
            for (key, value) in stringMap(provider["headers"]) { request.setValue(value, forHTTPHeaderField: key) }
            do {
                let (data, _) = try await session.data(for: request)
                let body = String(data: data, encoding: .utf8) ?? ""
                let workflow = (provider["workflow"] as? [[String: Any]])
                    ?? (provider["steps"] as? [[String: Any]]) ?? []
                var candidates: [String] = []
                if workflow.isEmpty {
                    candidates.append(contentsOf: findMediaURLs(body))
                } else {
                    var current = [body]
                    for step in workflow.prefix(25) {
                        let type = (step["type"] as? String ?? "").lowercased()
                        if type == "regex", let pattern = step["pattern"] as? String,
                           let regex = try? NSRegularExpression(pattern: pattern) {
                            var next: [String] = []
                            for value in current {
                                let ns = value as NSString
                                let matches = regex.matches(in: value, range: NSRange(location: 0, length: ns.length))
                                for match in matches.prefix(30) {
                                    let group = step["group"] as? Int ?? 1
                                    if group < match.numberOfRanges, match.range(at: group).location != NSNotFound {
                                        next.append(ns.substring(with: match.range(at: group)))
                                    }
                                }
                            }
                            current = next
                        } else if ["direct", "emit", "host_extractor"].contains(type) {
                            candidates.append(contentsOf: current)
                        } else if type == "decode" {
                            let decoder = (step["decoder"] as? String ?? "").lowercased()
                            if decoder.contains("base64") {
                                current = current.compactMap { value in
                                    let clean = value.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
                                    guard let bytes = Data(base64Encoded: clean, options: .ignoreUnknownCharacters) else { return nil }
                                    return String(data: bytes, encoding: .utf8)
                                }
                            }
                        } else if ["json", "jsonpath"].contains(type), let path = step["path"] as? String {
                            current = current.flatMap { jsonValues($0, path: path) }
                        } else if type == "request" || type == "http" || type == "rest",
                                  let relative = step["url"] as? String,
                                  let target = URL(string: expand(relative, item: item, season: season, episode: episode), relativeTo: url) {
                            var nextRequest = URLRequest(url: target, timeoutInterval: 20)
                            nextRequest.httpMethod = step["method"] as? String ?? "GET"
                            for (key, value) in stringMap(step["headers"]) { nextRequest.setValue(expand(value, item: item, season: season, episode: episode), forHTTPHeaderField: key) }
                            if let bodyText = step["body"] as? String, !bodyText.isEmpty { nextRequest.httpBody = bodyText.data(using: .utf8) }
                            if let (nextData, _) = try? await session.data(for: nextRequest) {
                                current = [String(data: nextData, encoding: .utf8) ?? ""]
                            }
                        }
                    }
                    candidates.append(contentsOf: current.filter { safeHTTPURL($0) != nil })
                }
                candidates.append(contentsOf: findMediaURLs(body))
                for candidate in candidates {
                    guard let mediaURL = safeHTTPURL(candidate), seen.insert(mediaURL).inserted else { continue }
                    output.append(PlayerServer(name: name, url: mediaURL,
                                               headers: stringMap(provider["headers"]),
                                               qualities: [PlayerQuality(label: qualityLabel(mediaURL), bitrate: 0, fps: nil, requiredMbps: 0)],
                                               healthScore: 55))
                }
                if !output.isEmpty { diagnostics.append("\(name): \(output.count) روابط") }
            } catch {
                diagnostics.append("\(name): \(error.localizedDescription)")
            }
        }
        return output
    }

    // MARK: - Subtitle engines

    private func resolveSubtitles(
        item: MediaItem,
        season: Int?,
        episode: MediaEpisode?,
        config: [String: Any],
        initialTracks: [PlayerSubtitleTrack] = [],
        includeFree: Bool = true,
        includePaidFallback: Bool = true,
        diagnostics: MediaPlaybackDiagnostics
    ) async -> [PlayerSubtitleTrack] {
        let subtitleConfig = config["subtitleEngines"] as? [String: Any] ?? [:]
        let languages = subtitleConfig["requiredLanguages"] as? [String] ?? ["ar", "en"]
        let internalSubtitleEnabled = (subtitleConfig["internal"] as? [String: Any])?["enabled"] as? Bool != false
        let maxPerLanguage = min(40, max(1, subtitleConfig["maxPerLanguage"] as? Int ?? 20))
        let isMovie = item.kind == .movie || item.isMovieFormat
        let targetSeason = season ?? 1
        let targetEpisode = episode?.number ?? 1
        var absoluteEpisode = item.kind == .anime ? targetEpisode : 0
        let aniListId = episode?.aniListId ?? item.aniListId
        if item.kind == .anime && targetSeason > 1 {
            let seasons = (try? await api.fetchSeasons(for: item)) ?? []
            let completedBefore = seasons.filter { $0.number < targetSeason }.reduce(0) { $0 + $1.episodes.count }
            if completedBefore > 0 { absoluteEpisode = completedBefore + targetEpisode }
        }
        var tracks: [PlayerSubtitleTrack] = []
        var seen = Set<String>()
        var imdbID = item.imdbId
        if !imdbID.hasPrefix("tt"), item.tmdbId > 0 {
            let mediaType = isMovie ? "movie" : "tv"
            if let external = try? await api.metadata("/3/\(mediaType)/\(item.tmdbId)/external_ids"),
               let value = external["imdb_id"] as? String, value.hasPrefix("tt") {
                imdbID = value
            }
        }
        var subtitleItem = item
        subtitleItem.imdbId = imdbID

        func add(_ track: PlayerSubtitleTrack) {
            let language = normalizedSubtitleLanguage(track.languageCode)
            guard languages.contains(language), seen.insert("\(language)|\(track.url)").inserted else { return }
            tracks.append(PlayerSubtitleTrack(
                name: track.name, url: track.url, languageCode: language,
                headers: track.headers, mimeType: track.mimeType
            ))
        }
        initialTracks.forEach(add)

        let worker = subtitleConfig["worker"] as? [String: Any] ?? [:]
        if includeFree && (worker["enabled"] as? Bool) == true {
            let urls = worker["urls"] as? [String] ?? []
            for root in urls.prefix(5) {
                guard let endpoint = subtitleWorkerURL(
                    root: root, item: subtitleItem, isMovie: isMovie,
                    season: targetSeason, episode: targetEpisode, absoluteEpisode: absoluteEpisode,
                    aniListId: episode?.aniListId ?? item.aniListId,
                    aniListEpisode: episode?.aniListEpisode ?? targetEpisode,
                    languages: languages, maxPerLanguage: maxPerLanguage
                ) else { continue }
                do {
                    var request = URLRequest(url: endpoint, timeoutInterval: 18)
                    request.setValue("application/json", forHTTPHeaderField: "Accept")
                    let (data, response) = try await session.data(for: request)
                    guard (response as? HTTPURLResponse).map({ 200..<300 ~= $0.statusCode }) == true else { continue }
                    let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
                    for row in json["subtitles"] as? [[String: Any]] ?? [] {
                        guard let url = safeHTTPURL(row["url"] as? String ?? "") else { continue }
                        let language = (row["language"] as? String ?? "").lowercased()
                        add(PlayerSubtitleTrack(
                            name: row["displayLanguage"] as? String ?? row["release"] as? String ?? language.uppercased(),
                            url: url, languageCode: language,
                            headers: stringMap(row["headers"]), mimeType: row["mimeType"] as? String ?? mimeType(for: url)
                        ))
                    }
                    if tracks.contains(where: { $0.languageCode.lowercased() == "ar" }) { break }
                } catch {
                    diagnostics.append("Worker الترجمة: \(error.localizedDescription)")
                }
            }
        }

        if includeFree && internalSubtitleEnabled && !tracks.contains(where: { $0.languageCode == "ar" }), !imdbID.isEmpty {
            let videoId = isMovie ? imdbID : "\(imdbID):\(targetSeason):\(targetEpisode)"
            let path = isMovie ? "/subtitles/movie/\(videoId).json" : "/subtitles/series/\(videoId).json"
            if let url = URL(string: "https://opensubtitles-v3.strem.io\(path)") {
                if let (data, _) = try? await session.data(from: url),
                   let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                    for row in json["subtitles"] as? [[String: Any]] ?? [] {
                        guard let subtitleURL = safeHTTPURL(row["url"] as? String ?? "") else { continue }
                        let lang = (row["lang"] as? String ?? row["language"] as? String ?? "").lowercased()
                        add(PlayerSubtitleTrack(name: row["label"] as? String ?? lang.uppercased(),
                                                 url: subtitleURL, languageCode: lang))
                    }
                }
            }
        }

        // Paid-key API fallback is called only when the free/internal engines return no tracks.
        if includePaidFallback && !tracks.contains(where: { $0.languageCode.lowercased() == "ar" }) {
            var body: [String: Any] = [
                "action": "subtitle_fallback",
                "type": isMovie ? "movie" : "tv",
                "title": item.title,
                "year": item.year,
                "isAnime": item.kind == .anime
            ]
            if item.tmdbId > 0 { body["tmdbId"] = item.tmdbId }
            if !imdbID.isEmpty { body["imdbId"] = imdbID }
            if item.kind == .anime && aniListId > 0 {
                body["aniListId"] = aniListId
            }
            if !isMovie {
                body["season"] = targetSeason
                body["episode"] = targetEpisode
                if item.kind == .anime {
                    body["aniListEpisode"] = episode?.aniListEpisode ?? targetEpisode
                    body["absoluteEpisode"] = absoluteEpisode
                }
            }
            if let response = try? await api.movieGatewayPost(body) {
                for row in response["subtitles"] as? [[String: Any]] ?? [] {
                    if (row["archive"] as? Bool) == true { continue }
                    guard let url = safeHTTPURL(row["url"] as? String ?? "") else { continue }
                    let language = (row["language"] as? String ?? "").lowercased()
                    add(PlayerSubtitleTrack(
                        name: row["release"] as? String ?? language.uppercased(),
                        url: url, languageCode: language,
                        headers: stringMap(row["headers"]),
                        mimeType: (row["mimeType"] as? String) ?? mimeType(for: url)
                    ))
                }
            }
        }
        return tracks
    }

    private func subtitleWorkerURL(
        root: String,
        item: MediaItem,
        isMovie: Bool,
        season: Int,
        episode: Int,
        absoluteEpisode: Int,
        aniListId: Int,
        aniListEpisode: Int,
        languages: [String],
        maxPerLanguage: Int
    ) -> URL? {
        guard var components = URLComponents(string: root.trimmingCharacters(in: CharacterSet(charactersIn: "/"))) else { return nil }
        if components.path.hasSuffix("/v1/subtitles") { components.path = String(components.path.dropLast("/v1/subtitles".count)) }
        components.path = components.path.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + "/v1/subtitles"
        var query = [
            URLQueryItem(name: "type", value: isMovie ? "movie" : "series"),
            URLQueryItem(name: "languages", value: languages.joined(separator: ",")),
            URLQueryItem(name: "maxPerLanguage", value: String(maxPerLanguage))
        ]
        let contentID = !item.imdbId.isEmpty ? item.imdbId : (item.tmdbId > 0 ? String(item.tmdbId) : "")
        if !contentID.isEmpty { query.append(URLQueryItem(name: "imdbId", value: contentID)) }
        query.append(URLQueryItem(name: "title", value: item.title))
        if !item.year.isEmpty { query.append(URLQueryItem(name: "year", value: item.year)) }
        if item.kind == .anime && aniListId > 0 {
            query.append(URLQueryItem(name: "aniListId", value: String(aniListId)))
        }
        if !isMovie {
            query.append(URLQueryItem(name: "season", value: String(season)))
            query.append(URLQueryItem(name: "episode", value: String(episode)))
            if item.kind == .anime {
                query.append(URLQueryItem(name: "absoluteEpisode", value: String(absoluteEpisode)))
                if aniListEpisode > 0 { query.append(URLQueryItem(name: "aniListEpisode", value: String(aniListEpisode))) }
            }
        }
        components.queryItems = query
        return components.url
    }

    // MARK: - Rule and URL helpers

    private func expand(_ template: String, item: MediaItem, season: Int?, episode: Int?) -> String {
        let title = item.title.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? item.title
        return template
            .replacingOccurrences(of: "{title:url}", with: title)
            .replacingOccurrences(of: "{title}", with: title)
            .replacingOccurrences(of: "{id}", with: !item.imdbId.isEmpty ? item.imdbId : (item.tmdbId > 0 ? String(item.tmdbId) : String(item.aniListId)))
            .replacingOccurrences(of: "{season}", with: String(season ?? 1))
            .replacingOccurrences(of: "{episode}", with: String(episode ?? 1))
            .replacingOccurrences(of: "{year}", with: item.year)
    }

    private func findMediaURLs(_ text: String) -> [String] {
        let normalized = text
            .replacingOccurrences(of: "\\/", with: "/")
            .replacingOccurrences(of: "\\u0026", with: "&")
        let pattern = #"https?://[^"'\s<>]+?\.(?:m3u8|mpd|mp4|m4v|webm)(?:\?[^"'\s<>]*)?"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return [] }
        let ns = normalized as NSString
        return regex.matches(in: normalized, range: NSRange(location: 0, length: ns.length)).compactMap {
            guard $0.range.location != NSNotFound else { return nil }
            return ns.substring(with: $0.range)
        }
    }


    private func jsonValues(_ text: String, path: String) -> [String] {
        guard let data = text.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) else { return [] }
        let value = path.split(separator: ".").reduce(root as Any?) { current, key in
            guard let current else { return nil }
            if let object = current as? [String: Any] { return object[String(key)] }
            if let array = current as? [Any], let index = Int(key), array.indices.contains(index) { return array[index] }
            return nil
        }
        if let string = value as? String { return [string] }
        if let values = value as? [String] { return values }
        if let values = value as? [Any] { return values.compactMap { $0 as? String } }
        return []
    }

    private func normalizeWorkerURL(_ raw: String) -> URL? {
        guard var components = URLComponents(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)),
              components.scheme?.lowercased() == "https",
              components.host != nil,
              components.user == nil, components.password == nil else { return nil }
        components.query = nil
        components.fragment = nil
        return components.url
    }

    private func safeHTTPURL(_ raw: String) -> String? {
        guard let components = URLComponents(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)),
              ["http", "https"].contains(components.scheme?.lowercased() ?? ""),
              components.host != nil, components.user == nil, components.password == nil else { return nil }
        return components.url?.absoluteString
    }

    private func stringMap(_ value: Any?) -> [String: String] {
        if let map = value as? [String: String] { return map }
        if let map = value as? [String: Any] {
            return map.compactMapValues { $0 as? String }
        }
        return [:]
    }

    private func qualityLabel(_ value: String) -> String {
        let lower = value.lowercased()
        if lower.contains("2160") || lower.contains("4k") { return "4K" }
        if lower.contains("1080") { return "1080p" }
        if lower.contains("720") { return "720p" }
        if lower.contains("480") { return "480p" }
        return "تلقائي"
    }

    private func normalizedSubtitleLanguage(_ raw: String) -> String {
        let value = raw.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
            .split(separator: "-").first.map(String.init) ?? ""
        if ["ar", "ara", "arabic"].contains(value) { return "ar" }
        if ["en", "eng", "english"].contains(value) { return "en" }
        return value
    }

    private func mimeType(for url: String) -> String {
        let lower = url.lowercased()
        if lower.contains(".vtt") { return "text/vtt" }
        if lower.contains(".ass") || lower.contains(".ssa") { return "text/x-ssa" }
        return "application/x-subrip"
    }
}
