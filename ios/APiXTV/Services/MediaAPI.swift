import Foundation

final class MediaAPI {
    private let session: URLSession = .shared
    private let decoder = JSONDecoder()

    func movieGatewayPost(_ body: [String: Any]) async throws -> [String: Any] {
        let endpoint = CloudConfig.baseURL.appending(path: "/functions/v1/movie-gateway")
        var request = URLRequest(url: endpoint, timeoutInterval: 25)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.setValue(KeychainDeviceID.get(), forHTTPHeaderField: "x-device-id")
        var payload = body
        payload["device_id"] = KeychainDeviceID.get()
        request.httpBody = try JSONSerialization.data(withJSONObject: payload, options: [.sortedKeys])
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard 200..<300 ~= http.statusCode else {
            let message = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? String
            throw NSError(domain: "APiX.MediaGateway", code: http.statusCode,
                          userInfo: [NSLocalizedDescriptionKey: message ?? "تعذر الاتصال بمحرك المحتوى"])
        }
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw URLError(.cannotParseResponse)
        }
        return json
    }

    func fetchMoviesConfig() async throws -> [String: Any] {
        let response = try await movieGatewayPost(["action": "config"])
        return response["config"] as? [String: Any] ?? [:]
    }

    func metadata(_ path: String, language: String = "en-US") async throws -> [String: Any] {
        guard path.hasPrefix("/3/"), !path.contains(".."), path.count < 1200 else {
            throw URLError(.badURL)
        }
        let response = try await movieGatewayPost([
            "action": "metadata",
            "path": path,
            "language": language
        ])
        guard let metadata = response["metadata"] as? [String: Any] else {
            throw NSError(domain: "APiX.TMDB", code: 502,
                          userInfo: [NSLocalizedDescriptionKey: "لم تصل بيانات المحتوى من TMDB"])
        }
        return metadata
    }

    func homeSections(for kind: MediaKind) async throws -> [MediaBrowseSection] {
        let recentCutoff = Self.date(yearsAgo: 1)
        switch kind {
        case .movie:
            async let popular = discover(
                "/3/discover/movie?sort_by=popularity.desc&vote_count.gte=20&include_adult=false&page=1",
                kind: .movie
            )
            async let recent = discover(
                "/3/discover/movie?primary_release_date.gte=\(recentCutoff)&sort_by=popularity.desc&vote_count.gte=5&include_adult=false&page=1",
                kind: .movie
            )
            return [
                MediaBrowseSection(id: "popular_movies", title: "أفلام رائجة", items: try await popular),
                MediaBrowseSection(id: "recent_movies", title: "أفلام حديثة", items: try await recent)
            ].filter { !$0.items.isEmpty }

        case .series:
            async let popular = discover(
                "/3/discover/tv?sort_by=popularity.desc&vote_count.gte=20&include_adult=false&page=1",
                kind: .series
            )
            async let recent = discover(
                "/3/discover/tv?first_air_date.gte=\(recentCutoff)&sort_by=popularity.desc&vote_count.gte=5&include_adult=false&page=1",
                kind: .series
            )
            return [
                MediaBrowseSection(id: "popular_series", title: "مسلسلات رائجة", items: try await popular),
                MediaBrowseSection(id: "recent_series", title: "مسلسلات ومواسم حديثة", items: try await recent)
            ].filter { !$0.items.isEmpty }

        case .anime:
            let anime = try await fetchAniListHome()
            let films = anime.filter(\.isMovieFormat)
            let series = anime.filter { !films.contains($0) }
            return [
                MediaBrowseSection(id: "popular_anime", title: "أنمي رائج", items: series),
                MediaBrowseSection(id: "anime_movies", title: "أفلام أنمي", items: films)
            ].filter { !$0.items.isEmpty }
        }
    }

    func search(_ query: String, kind: MediaKind) async throws -> [MediaItem] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return [] }
        if kind == .anime { return try await searchAniList(trimmed) }

        let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? trimmed
        let root = try await metadata("/3/search/multi?query=\(encoded)&page=1&include_adult=false")
        let results = root["results"] as? [[String: Any]] ?? []
        return results.compactMap { row in
            guard let mediaType = row["media_type"] as? String else { return nil }
            let actualKind: MediaKind = mediaType == "movie" ? .movie : .series
            guard actualKind == kind else { return nil }
            return mapTMDB(row, kind: actualKind)
        }
    }

    /// Resolves AniList-only anime to a genuine TMDB movie/TV id; never reuses AniList as TMDB.
    func resolveTMDBID(for item: MediaItem) async throws -> Int? {
        if item.tmdbId > 0 { return item.tmdbId }
        let isMovie = item.kind == .movie || item.isMovieFormat
        let wantedType = isMovie ? "movie" : "tv"
        let titles = (item.alternativeTitles + [item.originalTitle, item.title])
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { $0.count >= 2 }
            .reduce(into: [String]()) { output, title in
                if !output.contains(where: { $0.caseInsensitiveCompare(title) == .orderedSame }) {
                    output.append(title)
                }
            }
        guard !titles.isEmpty else { return nil }
        for title in titles.prefix(3) {
            var components = URLComponents()
            components.queryItems = [
                URLQueryItem(name: "query", value: title),
                URLQueryItem(name: "page", value: "1"),
                URLQueryItem(name: "include_adult", value: "false")
            ]
            let result = try await metadata("/3/search/multi?\(components.percentEncodedQuery ?? "")", language: "en-US")
            let rows = result["results"] as? [[String: Any]] ?? []
            let candidates = rows.filter { row in
                guard (row["media_type"] as? String) == wantedType else { return false }
                let genres = row["genre_ids"] as? [Int] ?? []
                let language = (row["original_language"] as? String ?? "").lowercased()
                return genres.contains(16) && ["ja", "ko", "zh"].contains(language)
            }
            let wantedYear = String(item.year.prefix(4))
            let ranked = candidates.map { row -> (Int, Int) in
                let candidateTitle = (row["title"] as? String) ?? (row["name"] as? String) ?? ""
                let date = (row["release_date"] as? String) ?? (row["first_air_date"] as? String) ?? ""
                let original = (row["original_title"] as? String) ?? (row["original_name"] as? String) ?? ""
                var score = candidateTitle.caseInsensitiveCompare(title) == .orderedSame ? 10 : 0
                if !wantedYear.isEmpty && date.hasPrefix(wantedYear) { score += 4 }
                if !item.originalTitle.isEmpty && original.caseInsensitiveCompare(item.originalTitle) == .orderedSame { score += 3 }
                return (row["id"] as? Int ?? 0, score)
            }.filter { $0.0 > 0 }
            if let id = ranked.sorted(by: { $0.1 > $1.1 }).first?.0 { return id }
        }
        return nil
    }

    func fetchDetails(for item: MediaItem) async throws -> MediaItem {
        if item.aniListId > 0 {
            let result = try await aniListMedia(id: item.aniListId)
            guard var mapped = mapAniList(result) else { return item }
            mapped.tmdbId = item.tmdbId
            mapped.imdbId = item.imdbId
            return mapped
        }
        guard item.tmdbId > 0 else { return item }
        let isMovie = item.kind == .movie || item.isMovieFormat
        let endpoint = isMovie ? "/3/movie/\(item.tmdbId)" : "/3/tv/\(item.tmdbId)"
        let detail = try await metadata(endpoint)
        var updated = mapTMDB(detail, kind: item.kind) ?? item
        updated.overview = (detail["overview"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? item.overview
        updated.episodeCount = detail["number_of_episodes"] as? Int ?? item.episodeCount

        let externalPath = isMovie
            ? "/3/movie/\(item.tmdbId)/external_ids"
            : "/3/tv/\(item.tmdbId)/external_ids"
        if let external = try? await metadata(externalPath),
           let imdb = external["imdb_id"] as? String, imdb.hasPrefix("tt") {
            updated.imdbId = imdb
        }
        if item.kind == .anime {
            let matchedID = updated.aniListId > 0
                ? updated.aniListId
                : ((try? await resolveAniListID(title: updated.title, year: updated.year)) ?? 0)
            if matchedID > 0, let media = try? await aniListMedia(id: matchedID),
               var anime = mapAniList(media) {
                anime.tmdbId = updated.tmdbId
                anime.imdbId = updated.imdbId
                return anime
            }
            updated.aniListId = matchedID
            updated.isMovieFormat = updated.isMovieFormat || item.isMovieFormat
        }
        return updated
    }

    func fetchSeasons(for item: MediaItem) async throws -> [MediaSeason] {
        if item.aniListId > 0 {
            return try await fetchAniListSeasons(item.aniListId)
        }
        guard item.tmdbId > 0, item.kind != .movie, !item.isMovieFormat else { return [] }
        let detail = try await metadata("/3/tv/\(item.tmdbId)")
        let seasons = detail["seasons"] as? [[String: Any]] ?? []
        var output: [MediaSeason] = []
        for row in seasons.sorted(by: { ($0["season_number"] as? Int ?? 0) < ($1["season_number"] as? Int ?? 0) }) {
            let number = row["season_number"] as? Int ?? 0
            guard number > 0 else { continue }
            guard let seasonData = try? await metadata("/3/tv/\(item.tmdbId)/season/\(number)") else { continue }
            let episodes = (seasonData["episodes"] as? [[String: Any]] ?? []).compactMap { episode -> MediaEpisode? in
                let n = episode["episode_number"] as? Int ?? 0
                guard n > 0 else { return nil }
                let airDate = episode["air_date"] as? String ?? ""
                return MediaEpisode(
                    id: "\(item.id)_s\(number)e\(n)",
                    number: n,
                    seasonNumber: number,
                    title: episode["name"] as? String ?? "الحلقة \(n)",
                    overview: episode["overview"] as? String ?? "",
                    stillURL: imageURL(episode["still_path"] as? String, size: "w300"),
                    airDate: airDate,
                    isLocked: airDate > Self.today()
                )
            }
            if !episodes.isEmpty {
                output.append(MediaSeason(number: number,
                                          title: seasonData["name"] as? String ?? "الموسم \(number)",
                                          aniListId: item.aniListId,
                                          episodes: episodes))
            }
        }
        return output
    }

    func fetchEpisode(for item: MediaItem, season: Int, episode: Int) async -> MediaEpisode? {
        if item.aniListId > 0 {
            let seasons = try? await fetchAniListSeasons(item.aniListId)
            return seasons?.first(where: { $0.number == season })?.episodes.first(where: { $0.number == episode })
        }
        guard item.tmdbId > 0 else { return nil }
        guard let detail = try? await metadata("/3/tv/\(item.tmdbId)/season/\(season)"),
              let rows = detail["episodes"] as? [[String: Any]],
              let row = rows.first(where: { ($0["episode_number"] as? Int) == episode }) else { return nil }
        return MediaEpisode(
            id: "\(item.id)_s\(season)e\(episode)",
            number: episode,
            seasonNumber: season,
            title: row["name"] as? String ?? "الحلقة \(episode)",
            overview: row["overview"] as? String ?? "",
            stillURL: imageURL(row["still_path"] as? String, size: "w300"),
            airDate: row["air_date"] as? String ?? "",
            isLocked: (row["air_date"] as? String ?? "") > Self.today()
        )
    }

    // MARK: - TMDB

    private func discover(_ path: String, kind: MediaKind) async throws -> [MediaItem] {
        let root = try await metadata(path)
        return (root["results"] as? [[String: Any]] ?? [])
            .compactMap { mapTMDB($0, kind: kind) }
            .filter { $0.kind == kind }
    }

    private func mapTMDB(_ row: [String: Any], kind: MediaKind) -> MediaItem? {
        let title = (row["title"] as? String) ?? (row["name"] as? String) ?? ""
        guard !title.isEmpty else { return nil }
        let id = row["id"] as? Int ?? 0
        guard id > 0 else { return nil }
        let date = (row["release_date"] as? String) ?? (row["first_air_date"] as? String) ?? ""
        let original = (row["original_title"] as? String) ?? (row["original_name"] as? String) ?? ""
        let genres = row["genre_ids"] as? [Int] ?? []
        let isAnime = genres.contains(16) &&
            ["ja", "ko", "zh"].contains((row["original_language"] as? String ?? "").lowercased())
        let actualKind: MediaKind = kind == .anime || isAnime ? .anime : kind
        return MediaItem(
            id: "tmdb_\(actualKind.rawValue)_\(id)",
            tmdbId: id,
            imdbId: row["imdb_id"] as? String ?? "",
            kind: actualKind,
            title: title,
            originalTitle: original,
            overview: row["overview"] as? String ?? "",
            posterURL: imageURL(row["poster_path"] as? String, size: "w500"),
            backdropURL: imageURL(row["backdrop_path"] as? String, size: "w780"),
            year: String(date.prefix(4)),
            rating: String(format: "%.1f", row["vote_average"] as? Double ?? 0),
            episodeCount: row["number_of_episodes"] as? Int ?? 0,
            isMovieFormat: kind == .movie
        ).withRelease(date, language: (row["original_language"] as? String ?? "").lowercased())
    }

    // MARK: - Android catalog parity (ApixRepository discover paths)

    /// One TMDB discover page mapped like Android's TIMPD sections.
    func discoverPage(_ path: String, kind: MediaKind) async throws -> [MediaItem] {
        let root = try await metadata(path)
        return (root["results"] as? [[String: Any]] ?? []).compactMap { mapTMDB($0, kind: kind) }
    }

    /// `/3/collection/{id}` parts, ordered by release date (Android fetchCollectionParts).
    func collectionParts(_ collectionID: String) async throws -> [MediaItem] {
        let clean = collectionID.replacingOccurrences(of: "collection:", with: "")
        let root = try await metadata("/3/collection/\(clean)")
        let parts = (root["parts"] as? [[String: Any]] ?? []).compactMap { mapTMDB($0, kind: .movie) }
        return parts.sorted { ($0.releaseDate.isEmpty ? "9999" : $0.releaseDate) < ($1.releaseDate.isEmpty ? "9999" : $1.releaseDate) }
    }

    // MARK: - AniList

    private func fetchAniListHome() async throws -> [MediaItem] {
        let query = """
        query {
          Page(page: 1, perPage: 36) {
            media(type: ANIME, sort: [TRENDING_DESC, POPULARITY_DESC], isAdult: false,
              format_in: [TV, TV_SHORT, MOVIE, OVA, ONA]) {
              id format episodes averageScore description
              title { romaji english native }
              coverImage { extraLarge large }
              bannerImage
              startDate { year }
              nextAiringEpisode { episode }
            }
          }
        }
        """
        let root = try await aniListRequest(query: query, variables: [:])
        let rows = root["data"] as? [String: Any]
        let page = rows?["Page"] as? [String: Any]
        return (page?["media"] as? [[String: Any]] ?? []).compactMap(mapAniList)
    }

    private func searchAniList(_ term: String) async throws -> [MediaItem] {
        let query = """
        query($search: String) {
          Page(page: 1, perPage: 30) {
            media(search: $search, type: ANIME, sort: [SEARCH_MATCH], isAdult: false) {
              id format episodes averageScore description
              title { romaji english native }
              coverImage { extraLarge large }
              bannerImage
              startDate { year }
              nextAiringEpisode { episode }
            }
          }
        }
        """
        let root = try await aniListRequest(query: query, variables: ["search": term])
        let page = (root["data"] as? [String: Any])?["Page"] as? [String: Any]
        return (page?["media"] as? [[String: Any]] ?? []).compactMap(mapAniList)
    }

    private func mapAniList(_ row: [String: Any]) -> MediaItem? {
        let id = row["id"] as? Int ?? 0
        guard id > 0 else { return nil }
        let title = row["title"] as? [String: Any] ?? [:]
        let english: String = (title["english"] as? String) ?? ""
        let romaji: String = (title["romaji"] as? String) ?? ""
        let native: String = (title["native"] as? String) ?? ""
        let display: String = [english, romaji, native].first(where: { !$0.isEmpty }) ?? "Anime #\(id)"
        let cover = row["coverImage"] as? [String: Any] ?? [:]
        let year = (row["startDate"] as? [String: Any])?["year"] as? Int ?? 0
        let format = row["format"] as? String ?? "TV"
        let next = (row["nextAiringEpisode"] as? [String: Any])?["episode"] as? Int
        let count = next.map { max(0, $0 - 1) } ?? (row["episodes"] as? Int ?? 0)
        return MediaItem(
            id: "anilist_\(id)",
            aniListId: id,
            kind: .anime,
            title: display,
            originalTitle: native.isEmpty ? romaji : native,
            alternativeTitles: [romaji, native].filter { !$0.isEmpty && $0 != display },
            overview: stripHTML(row["description"] as? String ?? ""),
            posterURL: (cover["extraLarge"] as? String) ?? (cover["large"] as? String) ?? "",
            backdropURL: row["bannerImage"] as? String ?? "",
            year: year > 0 ? String(year) : "",
            rating: String(format: "%.1f", Double(row["averageScore"] as? Int ?? 0) / 10),
            episodeCount: format == "MOVIE" ? 1 : count,
            isMovieFormat: format == "MOVIE"
        )
    }

    private func aniListMedia(id: Int) async throws -> [String: Any] {
        let query = """
        query($id: Int) {
          Media(id: $id, type: ANIME) {
            id format episodes averageScore description
            title { romaji english native }
            coverImage { extraLarge large }
            bannerImage startDate { year }
            nextAiringEpisode { episode }
          }
        }
        """
        let root = try await aniListRequest(query: query, variables: ["id": id])
        return ((root["data"] as? [String: Any])?["Media"] as? [String: Any]) ?? [:]
    }

    private func fetchAniListSeasons(_ id: Int) async throws -> [MediaSeason] {
        let query = """
        query($id: Int) {
          Media(id: $id, type: ANIME) {
            id episodes format nextAiringEpisode { episode }
            relations {
              edges { relationType node { id episodes format status nextAiringEpisode { episode } title { romaji english } } }
            }
          }
        }
        """
        let root = try await aniListRequest(query: query, variables: ["id": id])
        guard let media = (root["data"] as? [String: Any])?["Media"] as? [String: Any] else { return [] }
        var entries: [(Int, Int)] = [(id, availableEpisodes(media))]
        let relations = media["relations"] as? [String: Any]
        let edges = relations?["edges"] as? [[String: Any]] ?? []
        let sequels = edges.compactMap { edge -> (Int, Int)? in
            guard (edge["relationType"] as? String) == "SEQUEL",
                  let node = edge["node"] as? [String: Any] else { return nil }
            let format = node["format"] as? String ?? ""
            guard ["TV", "TV_SHORT", "ONA"].contains(format) else { return nil }
            let nodeID = node["id"] as? Int ?? 0
            return nodeID > 0 ? (nodeID, availableEpisodes(node)) : nil
        }
        entries.append(contentsOf: sequels)
        return entries.enumerated().compactMap { index, entry in
            let (entryID, count) = entry
            guard count > 0 else { return nil }
            let episodes = (1...min(count, 500)).map { number in
                MediaEpisode(
                    id: "anilist_\(entryID)_e\(number)",
                    number: number,
                    seasonNumber: index + 1,
                    title: "الحلقة \(number)",
                    aniListId: entryID,
                    aniListEpisode: number
                )
            }
            return MediaSeason(number: index + 1, title: "الموسم \(index + 1)",
                               aniListId: entryID, episodes: episodes)
        }
    }

    private func availableEpisodes(_ media: [String: Any]) -> Int {
        if let next = (media["nextAiringEpisode"] as? [String: Any])?["episode"] as? Int {
            return max(0, next - 1)
        }
        return media["episodes"] as? Int ?? 0
    }

    private func resolveAniListID(title: String, year: String) async throws -> Int {
        guard !title.isEmpty else { return 0 }
        let query = """
        query($search: String) {
          Page(page: 1, perPage: 8) {
            media(search: $search, type: ANIME, sort: [SEARCH_MATCH], isAdult: false) {
              id title { romaji english native } startDate { year }
            }
          }
        }
        """
        let root = try await aniListRequest(query: query, variables: ["search": title])
        let rows = ((root["data"] as? [String: Any])?["Page"] as? [String: Any])?["media"] as? [[String: Any]] ?? []
        let normalized = title.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let ranked = rows.map { row -> (Int, Int) in
            let names = row["title"] as? [String: Any] ?? [:]
            let options = [names["romaji"], names["english"], names["native"]].compactMap { $0 as? String }
            let exact = options.contains { $0.lowercased() == normalized }
            let rowYear = String((row["startDate"] as? [String: Any])?["year"] as? Int ?? 0)
            return (row["id"] as? Int ?? 0, (exact ? 10 : 0) + (year.isEmpty || rowYear == year ? 2 : 0))
        }
        return ranked.sorted { $0.1 > $1.1 }.first?.0 ?? 0
    }

    private func aniListRequest(query: String, variables: [String: Any]) async throws -> [String: Any] {
        var request = URLRequest(url: URL(string: "https://graphql.anilist.co")!, timeoutInterval: 18)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: ["query": query, "variables": variables])
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode else {
            throw URLError(.badServerResponse)
        }
        return try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
    }

    private static func date(yearsAgo: Int) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Baghdad") ?? .current
        let date = calendar.date(byAdding: .year, value: -yearsAgo, to: Date()) ?? Date()
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: date)
    }

    private func imageURL(_ path: String?, size: String) -> String {
        guard let path, !path.isEmpty, path != "null" else { return "" }
        if path.hasPrefix("https://") { return path }
        return "https://image.tmdb.org/t/p/\(size)\(path)"
    }

    private func stripHTML(_ value: String) -> String {
        let withoutTags = value.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
        return withoutTags
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func today() -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = TimeZone(identifier: "Asia/Baghdad")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: Date())
    }
}

private extension MediaItem {
    func withRelease(_ date: String, language: String) -> MediaItem {
        var copy = self
        copy.releaseDate = date
        copy.originalLanguage = language
        return copy
    }
}
