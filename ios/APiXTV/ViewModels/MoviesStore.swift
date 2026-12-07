import Foundation
import CryptoKit
import SwiftUI

/// Android `ApixSectionCategory` + TIMPD discover paths from ApixRepository.kt.
enum MoviesSection: String, CaseIterable {
    case moviesForeign = "movies_foreign"
    case moviesAnimation = "movies_animation"
    case moviesKorean = "movies_ko"
    case moviesArabic = "movies_ar"
    case seriesForeign = "series_foreign"
    case seriesKorean = "series_ko"
    case seriesArabic = "series_ar"
    case animeForeign = "anime_foreign"
    case upcomingMovies = "upcoming_movies"
    case upcomingAnime = "upcoming_anime"

    static let blocked = "99,10402"

    var title: String {
        switch self {
        case .moviesForeign: return "أفلام أجنبية"
        case .moviesAnimation: return "أفلام أنميشن"
        case .moviesKorean: return "أفلام كورية"
        case .moviesArabic: return "أفلام عربية"
        case .seriesForeign: return "مسلسلات أجنبية"
        case .seriesKorean: return "مسلسلات كورية"
        case .seriesArabic: return "مسلسلات عربية"
        case .animeForeign: return "مسلسلات أنيميشن"
        case .upcomingMovies, .upcomingAnime: return "سينزل قريباً"
        }
    }

    /// Kind used for mapping and playback. Western animation series stay on the TMDB engines.
    var kind: MediaKind {
        switch self {
        case .moviesForeign, .moviesAnimation, .moviesKorean, .moviesArabic, .upcomingMovies: return .movie
        case .seriesForeign, .seriesKorean, .seriesArabic, .animeForeign: return .series
        case .upcomingAnime: return .anime
        }
    }

    /// Tab the section belongs to.
    var tab: MediaKind {
        switch self {
        case .animeForeign, .upcomingAnime: return .anime
        default: return kind
        }
    }

    var path: String {
        let b = Self.blocked
        switch self {
        case .moviesArabic: return "/3/discover/movie?with_original_language=ar&sort_by=popularity.desc&vote_count.gte=20&without_genres=\(b)"
        case .moviesForeign: return "/3/discover/movie?without_original_language=ar,ko,ja,zh&sort_by=popularity.desc&vote_count.gte=20&without_genres=\(b),16"
        case .moviesAnimation: return "/3/discover/movie?with_genres=16&without_original_language=ja,ko,zh&sort_by=popularity.desc&vote_count.gte=20&without_genres=\(b)"
        case .moviesKorean: return "/3/discover/movie?with_original_language=ko&sort_by=popularity.desc&vote_count.gte=20&without_genres=\(b),16"
        case .seriesArabic: return "/3/discover/tv?with_original_language=ar&sort_by=popularity.desc&vote_count.gte=20&without_genres=\(b)"
        case .seriesForeign: return "/3/discover/tv?without_original_language=ar,ko&without_genres=\(b),16&sort_by=popularity.desc&vote_count.gte=20"
        case .seriesKorean: return "/3/discover/tv?with_original_language=ko&without_genres=\(b),16&sort_by=popularity.desc&vote_count.gte=20"
        case .animeForeign: return "/3/discover/tv?with_genres=16&without_original_language=ja,ko,zh&sort_by=popularity.desc&vote_count.gte=10&without_genres=\(b)"
        case .upcomingMovies: return "/3/discover/movie?primary_release_date.gte=\(MoviesDates.today())&primary_release_date.lte=\(MoviesDates.addDays(180))&without_genres=\(b)"
        case .upcomingAnime: return "/3/discover/tv?with_genres=16&with_original_language=ja|ko&first_air_date.gte=\(MoviesDates.today())&first_air_date.lte=\(MoviesDates.addDays(180))&without_genres=\(b)"
        }
    }

    static func sections(for tab: MediaKind) -> [MoviesSection] {
        switch tab {
        case .movie: return [.moviesForeign, .moviesAnimation, .moviesKorean, .moviesArabic]
        case .series: return [.seriesForeign, .seriesKorean, .seriesArabic]
        case .anime: return [.animeForeign, .upcomingAnime]
        }
    }
}

/// Android `ApixSort` + `BrowseRules.orderedPath`.
enum MoviesSort: String, CaseIterable {
    case newest, oldest, popular
    var label: String {
        switch self { case .newest: return "الأحدث"; case .oldest: return "الأقدم"; case .popular: return "الأكثر شهرة" }
    }
    func value(isMovie: Bool) -> String {
        switch self {
        case .newest: return isMovie ? "primary_release_date.desc" : "first_air_date.desc"
        case .oldest: return isMovie ? "primary_release_date.asc" : "first_air_date.asc"
        case .popular: return "popularity.desc"
        }
    }
    static func orderedPath(_ path: String, sort: MoviesSort, page: Int) -> String {
        let parts = path.split(separator: "?", maxSplits: 1).map(String.init)
        let base = parts[0]
        let params = (parts.count > 1 ? parts[1] : "").split(separator: "&").map(String.init)
            .filter { !$0.isEmpty && !$0.hasPrefix("sort_by=") && !$0.hasPrefix("page=") }
        return base + "?" + (params + ["sort_by=\(sort.value(isMovie: base.hasSuffix("/movie")))", "page=\(max(1, page))"]).joined(separator: "&")
    }
}

enum MoviesDates {
    static func today() -> String { format(Date()) }
    static func addDays(_ days: Int) -> String { format(Calendar.current.date(byAdding: .day, value: days, to: Date()) ?? Date()) }
    static func format(_ date: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd"; return f.string(from: date)
    }
    /// Android `ReleaseDates.display`: dd/MM/yyyy.
    static func display(_ raw: String) -> String {
        let p = raw.split(separator: "-")
        guard p.count == 3 else { return raw }
        return "\(p[2])/\(p[1])/\(p[0])"
    }
}

struct MoviesStudio: Identifiable, Hashable {
    let id: String
    let name: String
    let logo: String
    let accent: Color
    let overview: String
    let moviePath: String
    let seriesPath: String
}

/// Android GLOBAL_STUDIOS + the studio discover paths of ApixRepository.
let moviesStudios: [MoviesStudio] = [
    MoviesStudio(id: "netflix", name: "Netflix", logo: "https://image.tmdb.org/t/p/w500/wwemzKWzjKYJFfCeiB57q3r4Bcm.png", accent: Color(red: 0.90, green: 0.04, blue: 0.08), overview: "عالم نيتفلكس", moviePath: "/3/discover/movie?with_companies=178464&sort_by=popularity.desc", seriesPath: "/3/discover/tv?with_networks=213&sort_by=popularity.desc&vote_count.gte=10"),
    MoviesStudio(id: "prime", name: "Prime Video", logo: "https://image.tmdb.org/t/p/w500/w7HfLNm9CWwRmAMU58udl2L7We7.png", accent: Color(red: 0, green: 0.66, blue: 0.88), overview: "أعمال برايم فيديو الحصرية", moviePath: "/3/discover/movie?with_companies=20580&sort_by=popularity.desc&vote_count.gte=10", seriesPath: "/3/discover/tv?with_networks=1024&sort_by=popularity.desc&vote_count.gte=10"),
    MoviesStudio(id: "disney", name: "Disney+", logo: "https://image.tmdb.org/t/p/w500/1edZOYAfoyZyZ3rklNSiUpXX30Q.png", accent: Color(red: 0.07, green: 0.24, blue: 0.81), overview: "ديزني ومارفل وستار وورز", moviePath: "/3/discover/movie?with_companies=2&sort_by=popularity.desc&vote_count.gte=10", seriesPath: "/3/discover/tv?with_networks=2739&sort_by=popularity.desc&vote_count.gte=10"),
    MoviesStudio(id: "hbo", name: "HBO Max", logo: "https://image.tmdb.org/t/p/w500/tuomPhY2UtuPTqqFnKMVHvSb724.png", accent: Color(red: 0.6, green: 0, blue: 1), overview: "مسلسلات وأفلام HBO الأصلية", moviePath: "/3/discover/movie?with_companies=3268&sort_by=popularity.desc&vote_count.gte=10", seriesPath: "/3/discover/tv?with_networks=49&sort_by=popularity.desc&vote_count.gte=10"),
    MoviesStudio(id: "apple", name: "Apple TV+", logo: "https://image.tmdb.org/t/p/w500/bngHRFi794mnMq34gfVcm9nDxN1.png", accent: .white, overview: "إنتاجات آبل الأصلية", moviePath: "/3/discover/movie?with_companies=194232&sort_by=popularity.desc&vote_count.gte=10", seriesPath: "/3/discover/tv?with_networks=2552&sort_by=popularity.desc&vote_count.gte=10"),
    // Android CURATED_STUDIOS: app-drawn logos (ApixBuiltinStudioLogo).
    MoviesStudio(id: "pixar", name: "Pixar", logo: "builtin:pixar", accent: Color(red: 0.18, green: 0.50, blue: 0.93), overview: "أفلام بيكسار", moviePath: "/3/discover/movie?with_companies=3&sort_by=popularity.desc", seriesPath: "/3/discover/tv?with_companies=3&sort_by=popularity.desc"),
    MoviesStudio(id: "imdb_top", name: "أعلى تقييمات IMDb", logo: "builtin:imdb_top", accent: Color(red: 0.96, green: 0.77, blue: 0.09), overview: "الأعلى تقييماً", moviePath: "/3/discover/movie?vote_count.gte=8000&without_genres=99,10402,16&sort_by=popularity.desc", seriesPath: "/3/discover/tv?vote_count.gte=3000&without_genres=99,10402,16&sort_by=popularity.desc"),
    MoviesStudio(id: "oscar", name: "جوائز الأوسكار", logo: "builtin:oscar", accent: Color(red: 0.83, green: 0.69, blue: 0.22), overview: "الأفلام الفائزة بأوسكار أفضل فيلم", moviePath: "", seriesPath: ""),
]

/// Studios whose page has films only (no «مسلسلات» tab).
let moviesOnlyStudios: Set<String> = ["pixar", "oscar"]

/// Android FAMOUS_COLLECTIONS.
private typealias RawCollection = (String, String, String, String, String, String, String, String)
private let rawCollections: [RawCollection] = [
    ("86311", "سلسلة المنتقمون (Avengers)", "عالم مارفل السينمائي", "جميع أجزاء سلسلة المنتقمون ملحمة الأبطال الخارقين الكاملة", "/tL6n05PPbK8c6DoxO9Ucx6w21iN.jpg", "/2UNUv4NJdC36E5myDHACBJ99EwL.jpg", "8.6", "2012-2019"),
    ("1241", "سلسلة هاري بوتر (Harry Potter)", "عالم السحر وهوغوورتس", "المجموعة الكاملة لجميع أفلام هاري بوتر من البداية حتى النهاية", "/eVPs2Y0LyvTLZn6AP5Z6taG9cuC.jpg", "/4gV0rKUjB1nLUdZB4zIltLvNZZr.jpg", "8.4", "2001-2011"),
    ("119", "سلسلة سيد الخواتم (The Lord of the Rings)", "ثلاثية الأرض الوسطى الملحمية", "ثلاثية سيد الخواتم الحائزة على جوائز الأوسكار", "/p4A545t1q1iW9Xl3Qf84L4m90N5.jpg", "/bccR2CGTWVVSZAG0yqmy3DIvhTX.jpg", "8.9", "2001-2003"),
    ("531241", "سلسلة سبايدرمان (Spider-Man)", "أفلام الرجل العنكبوت", "مغامرات الرجل العنكبوت بيتر باركر في مواجهة أشرس الأعداء", "/8X0Xn1f33kC4ZfV5Qf84L4m90N5.jpg", "/AvnqpRwlEaYNVL6wzC4RN94EdSd.jpg", "8.3", "2017-2021"),
    ("9485", "سلسلة السرعة والغضب (Fast & Furious)", "سباقات ومغامرات دوم توريتو وعائلته", "جميع أجزاء سلسلة Fast & Furious الحافلة بالإثارة والسيارات الخارقة", "/mBaXZzM19r5eZgK1N94EdSd8.jpg", "/zBG5B6LpXfG5mN64EdSd9.jpg", "7.5", "2001-2023"),
    ("263", "سلسلة فارس الظلام (The Dark Knight)", "ثلاثية كريستوفر نولان الأسطورية", "ملحمة باتمان في مواجهة الجوكر وبين في مدينة غوثام", "/qJ2tW6WMUDux911r6m7haRef0WH.jpg", "/c86hn5lq1K0lO2uL8yR1xV7wG.jpg", "9.0", "2005-2012"),
    ("404609", "سلسلة جون ويك (John Wick)", "أسطورة القاتل المأجور بابا ياجا", "المجموعة الكاملة لجميع أجزاء فيلم الأكشن الشهير جون ويك", "/fZPS29VPZ572BI05MuT6eaJ2j5A.jpg", "/vI5n4m4f346eM47aN32b21.jpg", "8.5", "2014-2023"),
    ("295", "سلسلة قراصنة الكاريبي (Pirates of the Caribbean)", "مغامرات الكابتن جاك سبارو في أعالي البحار", "جميع أجزاء قراصنة الكاريبي ورحلات البحث عن الكنوز الغامضة", "/tL6n05PPbK8c6DoxO9Ucx6w21iN.jpg", "/7FjXN3Y1Z7R9X1X2.jpg", "8.2", "2003-2017"),
    ("87359", "سلسلة مهمة مستحيلة (Mission: Impossible)", "عمليات إيثان هانت وأخطر المغامرات الجاسوسية", "المجموعة الكاملة لأفلام توم كروز في مهمة مستحيلة", "/AkGQo80a4xJjG5m61.jpg", "/628Dep6AxEtDxjUI4888oxbm2.jpg", "8.0", "1996-2023"),

]
let moviesCollections: [MediaItem] = rawCollections.map { (row: RawCollection) -> MediaItem in
    MediaItem(id: "collection:\(row.0)", kind: .movie, title: row.1, originalTitle: row.2, overview: row.3,
              posterURL: "https://image.tmdb.org/t/p/w500\(row.4)", backdropURL: "https://image.tmdb.org/t/p/w1280\(row.5)",
              year: row.7, rating: row.6)
}

struct MoviesBrowsePage {
    var items: [MediaItem] = []
    var page = 0
    var sort: MoviesSort = .popular
    var loading = false
    var exhausted = false
    var error: String?
}

/// iOS counterpart of Android ApixViewModel state for the movies app (catalog, browse pages,
/// favourites). Uses the same movie-gateway TMDB metadata endpoint and AniList for anime.
@MainActor
final class MoviesStore: ObservableObject {
    @Published private(set) var rails: [String: [MediaItem]] = [:]
    @Published private(set) var aniListRails: [MediaBrowseSection] = []
    @Published private(set) var upcoming: [MediaItem] = []
    @Published private(set) var loading = false
    @Published private(set) var error: String?
    @Published var browsePages: [String: MoviesBrowsePage] = [:]
    @Published private(set) var favorites: [MediaItem] = []
    @Published var searchResults: [MediaItem] = []
    @Published var searchLoading = false
    @Published var searchQuery = ""
    @Published private(set) var history: [MoviesHistoryEntry] = MoviesHistoryStore.load()
    /// «محتوى مشابه» per item id (Android `similarItems`).
    @Published private(set) var similarItems: [String: [MediaItem]] = [:]

    private let api = MediaAPI()
    private var loaded = false
    private static let favoritesKey = "ios_movies_favorites_v1"

    init() {
        favorites = Self.readFavorites(Self.favoritesStorageKey())
        Task { await self.syncFavorites() }
    }

    func items(_ section: MoviesSection) -> [MediaItem] { rails[section.rawValue] ?? [] }

    var featured: [MediaItem] {
        let foreign = items(.moviesForeign).filter { !["ar", "ko"].contains($0.originalLanguage) }
        return Array(foreign.prefix(6))
    }

    var animeSeries: [MediaItem] { aniListRails.first(where: { $0.id == "popular_anime" })?.items ?? [] }
    var animeMovies: [MediaItem] { aniListRails.first(where: { $0.id == "anime_movies" })?.items ?? [] }

    func load(force: Bool = false) async {
        if loaded && !force { return }
        guard !loading else { return }
        // Pull-to-refresh cancels its task as soon as the gesture ends; the reload runs in its
        // own task so a cancelled refresh can never wipe the sections that were on screen.
        await Task { await self.reload() }.value
    }

    private func reload() async {
        loading = true
        error = nil
        var fresh: [String: [MediaItem]] = [:]
        await withTaskGroup(of: (String, [MediaItem]).self) { group in
            for section in MoviesSection.allCases {
                let api = self.api
                let path = section.path
                let kind = section.kind
                group.addTask {
                    var items = (try? await api.discoverPage(path, kind: kind)) ?? []
                    if items.isEmpty { items = (try? await api.discoverPage(path, kind: kind)) ?? [] }
                    return (section.rawValue, items)
                }
            }
            for await (key, items) in group { fresh[key] = items }
        }
        // Keep the previous list of any section that came back empty (timeout, offline…).
        for (key, items) in fresh where !items.isEmpty { rails[key] = items }
        let upcomingNow = items(.upcomingMovies).filter { $0.releaseDate >= MoviesDates.today() }
        if !upcomingNow.isEmpty || upcoming.isEmpty { upcoming = upcomingNow }
        let anime = (try? await api.homeSections(for: .anime)) ?? []
        if !anime.isEmpty { aniListRails = anime }
        // Occasion rail: refreshed with everything else.
        if let event = SeasonalEvents.active() {
            let key = SeasonalEvents.browseKey(event)
            if (browsePages[key]?.items ?? []).isEmpty { browsePages[key] = nil }
            await ensureBrowse(key, sort: .popular)
        }
        loading = false
        loaded = true
        if rails.values.allSatisfy({ $0.isEmpty }) && aniListRails.isEmpty {
            error = "تعذر تحميل المحتوى، تحقق من الاتصال ثم اضغط تحديث"
        }
    }

    // MARK: Browse ("المزيد")

    func pathFor(browseKey: String) -> (String, MediaKind)? {
        if let section = MoviesSection(rawValue: browseKey) { return (section.path, section.kind) }
        if browseKey.hasPrefix("genre:") {
            let parts = browseKey.split(separator: ":").map(String.init)
            guard parts.count == 3, let genre = moviesGenres.first(where: { $0.slug == parts[1] }) else { return nil }
            let isMovie = parts[2] == "movie"
            guard let path = genre.path(isMovie: isMovie) else { return nil }
            return (path, isMovie ? .movie : .series)
        }
        if browseKey.hasPrefix("studio:") {
            let parts = browseKey.split(separator: ":").map(String.init)
            guard parts.count == 3, let studio = moviesStudios.first(where: { $0.id == parts[1] }) else { return nil }
            if parts[2] != "movie" && moviesOnlyStudios.contains(studio.id) { return nil }
            return parts[2] == "movie" ? (studio.moviePath, .movie) : (studio.seriesPath, .series)
        }
        return nil
    }

    func ensureBrowse(_ key: String, sort: MoviesSort) async {
        if let page = browsePages[key], page.sort == sort, page.page > 0 || page.loading { return }
        browsePages[key] = MoviesBrowsePage(sort: sort)
        await loadMore(key)
    }

    func loadMore(_ key: String) async {
        let seasonal = SeasonalEvents.fromKey(key)
        guard seasonal != nil || pathFor(browseKey: key) != nil else { return }
        var page = browsePages[key] ?? MoviesBrowsePage()
        guard !page.loading, !page.exhausted else { return }
        page.loading = true
        page.error = nil
        browsePages[key] = page
        let next = page.page + 1
        do {
            let incoming: [MediaItem]
            if let seasonal {
                incoming = try await api.seasonalItems(seasonal, page: next)
            } else if key == "studio:oscar:movie" {
                incoming = await api.oscarWinners(page: next)
            } else if key.hasPrefix("studio:imdb_top:") && page.sort == .popular {
                // Highest-rated titles with a very large number of votes (the IMDb Top style list).
                let isMovie = key.hasSuffix(":movie")
                let path = isMovie
                    ? "/3/discover/movie?sort_by=vote_average.desc&vote_count.gte=8000&without_genres=99,10402,16&page=\(next)"
                    : "/3/discover/tv?sort_by=vote_average.desc&vote_count.gte=3000&without_genres=99,10402,16&page=\(next)"
                incoming = try await api.discoverPage(path, kind: isMovie ? .movie : .series)
            } else if let target = pathFor(browseKey: key) {
                incoming = try await api.discoverPage(MoviesSort.orderedPath(target.0, sort: page.sort, page: next), kind: target.1)
            } else {
                incoming = []
            }
            var seen = Set(page.items.map(\.id))
            page.items += incoming.filter { seen.insert($0.id).inserted }
            page.page = next
            page.exhausted = incoming.isEmpty
        } catch {
            page.error = error.localizedDescription
        }
        page.loading = false
        browsePages[key] = page
    }

    // MARK: Search (TMDB + AniList, grouped like Android)

    func search(_ raw: String) async {
        let q = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        searchQuery = q
        guard q.count >= 2 else { searchResults = []; return }
        searchLoading = true
        async let movies = safeSearch(q, .movie)
        async let series = safeSearch(q, .series)
        async let anime = safeSearch(q, .anime)
        let m = await movies
        let s = await series
        let a = await anime
        let all = m + s + a
        guard searchQuery == q else { return }
        var seen = Set<String>()
        searchResults = all.filter { seen.insert($0.id).inserted }
        searchLoading = false
    }

    private func safeSearch(_ q: String, _ kind: MediaKind) async -> [MediaItem] {
        (try? await api.search(q, kind: kind)) ?? []
    }

    // MARK: Watch history ("آخر ما تم مشاهدته")

    func recordHistory(_ request: MediaPlaybackRequest) {
        let item = request.item
        guard !item.id.isEmpty, !item.id.hasPrefix("collection:") else { return }
        let entry = MoviesHistoryEntry(
            item: item,
            season: request.episode?.seasonNumber ?? request.season,
            episodeNumber: request.episode?.number,
            episodeTitle: request.episode?.title ?? "",
            episodeAniListId: request.episode?.aniListId ?? 0,
            episodeAniListEpisode: request.episode?.aniListEpisode ?? 0,
            updatedAt: Date()
        )
        var list = history.filter { $0.id != item.id }
        list.insert(entry, at: 0)
        history = Array(list.prefix(MoviesHistoryStore.maxItems))
        MoviesHistoryStore.save(history)
    }

    func removeHistory(_ id: String) {
        history.removeAll { $0.id == id }
        MoviesHistoryStore.save(history)
    }

    func clearHistory() {
        history = []
        MoviesHistoryStore.save(history)
    }

    // MARK: Favourites

    func isFavorite(_ id: String) -> Bool {
        let key = Self.canonicalKey(localId: id)
        return favorites.contains { $0.id == id || (key != nil && Self.canonicalKey($0) == key) }
    }

    func isFavorite(_ item: MediaItem) -> Bool {
        let key = Self.canonicalKey(item)
        return favorites.contains { $0.id == item.id || (key != nil && Self.canonicalKey($0) == key) }
    }

    func toggleFavorite(_ item: MediaItem) {
        let key = Self.canonicalKey(item)
        let matches: (MediaItem) -> Bool = { $0.id == item.id || (key != nil && Self.canonicalKey($0) == key) }
        let removing = favorites.contains(where: matches)
        if removing {
            favorites.removeAll(where: matches)
        } else {
            favorites.insert(item, at: 0)
        }
        Self.writeFavorites(favorites, key: Self.favoritesStorageKey())
        // VIP accounts keep favourites on the server (same list as Android / Windows).
        if let payload = Self.serverItem(item) {
            queuePending(id: payload["id"] as? String ?? "", action: removing ? "remove" : "add", item: payload)
            Task { await self.syncFavorites() }
        }
    }

    // MARK: VIP favourites sync (Android FavoriteStore)

    private static let vipCodeKey = "ios_vip_access_code"
    private var syncingFavorites = false

    private static func vipCode() -> String {
        (UserDefaults.standard.string(forKey: vipCodeKey) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private static func sha256(_ value: String) -> String {
        SHA256.hash(data: Data(value.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// Cache partitioned by VIP code, like Android: switching accounts never mixes lists.
    private static func favoritesStorageKey() -> String {
        let code = vipCode()
        return code.isEmpty ? favoritesKey : favoritesKey + "_" + sha256(code)
    }

    private static func readFavorites(_ key: String) -> [MediaItem] {
        guard let data = UserDefaults.standard.data(forKey: key),
              let items = try? JSONDecoder().decode([MediaItem].self, from: data) else { return [] }
        return items
    }

    private static func writeFavorites(_ items: [MediaItem], key: String) {
        if let data = try? JSONEncoder().encode(items) { UserDefaults.standard.set(data, forKey: key) }
    }

    private static func androidKind(_ item: MediaItem) -> String {
        switch item.kind {
        case .movie: return "MOVIE"
        case .series: return "SERIES"
        case .anime: return "ANIME"
        }
    }

    /// Android FavoriteIdentity.canonicalId: "tmdb:movie:123", collections keep their id.
    static func canonicalKey(_ item: MediaItem) -> String? {
        if item.id.hasPrefix("collection:") { return item.id }
        let tmdb = item.tmdbId > 0 ? item.tmdbId : (canonicalKey(localId: item.id).flatMap { Int($0.split(separator: ":").last ?? "") } ?? 0)
        guard tmdb > 0 else { return nil }
        return "tmdb:\(androidKind(item).lowercased()):\(tmdb)"
    }

    static func canonicalKey(localId id: String) -> String? {
        if id.hasPrefix("collection:") { return id }
        if id.hasPrefix("tmdb:") { return id }
        let parts = id.split(separator: "_")
        guard parts.count == 3, parts[0] == "tmdb", let n = Int(parts[2]), n > 0,
              let kind = MediaKind(rawValue: String(parts[1])) else { return nil }
        return "tmdb:\(kind.rawValue):\(n)"
    }

    /// The item exactly as Android stores it on the server (vip_movie_favorites.item).
    private static func serverItem(_ item: MediaItem) -> [String: Any]? {
        guard let id = canonicalKey(item) else { return nil }
        var tags: [String] = []
        if item.kind == .anime {
            tags.append("animation")
            if item.isMovieFormat { tags.append("movie") }
        }
        let tmdb = Int(id.split(separator: ":").last ?? "") ?? item.tmdbId
        return [
            "id": id,
            "tmdbId": id.hasPrefix("collection:") ? item.tmdbId : tmdb,
            "kind": androidKind(item),
            "title": item.title,
            "posterUrl": item.posterURL,
            "backdropUrl": item.backdropURL,
            "year": item.year,
            "rating": item.rating,
            "genre": "",
            "tags": tags
        ]
    }

    /// A server (Android-format) favourite as an iOS item that opens the right detail page.
    private static func localItem(_ raw: [String: Any]) -> MediaItem? {
        let rawKind = (raw["kind"] as? String ?? "").uppercased()
        let kind: MediaKind
        switch rawKind {
        case "MOVIE": kind = .movie
        case "SERIES": kind = .series
        case "ANIME": kind = .anime
        default: return nil
        }
        let id = raw["id"] as? String ?? ""
        guard !id.isEmpty else { return nil }
        let tags = (raw["tags"] as? [String] ?? []).map { $0.lowercased() }
        var tmdb = (raw["tmdbId"] as? Int) ?? Int((raw["tmdbId"] as? String) ?? "") ?? 0
        if tmdb <= 0 { tmdb = Int(id.split(separator: ":").last.map(String.init)?.split(separator: "_").last ?? "") ?? 0 }
        let isMovieFormat = kind == .movie || (kind == .anime && (tags.contains("movie") || id.contains(":movie:") || id.contains("anime_movie")))
        let localId = id.hasPrefix("collection:") ? id : (tmdb > 0 ? "tmdb_\(kind.rawValue)_\(tmdb)" : id)
        return MediaItem(
            id: localId,
            tmdbId: tmdb,
            kind: kind,
            title: raw["title"] as? String ?? "",
            posterURL: raw["posterUrl"] as? String ?? "",
            backdropURL: raw["backdropUrl"] as? String ?? "",
            year: raw["year"] as? String ?? "",
            rating: raw["rating"] as? String ?? "",
            isMovieFormat: isMovieFormat
        )
    }

    private func pendingKey() -> String { "ios_movies_favorites_pending_" + Self.sha256(Self.vipCode()) }

    private func queuePending(id: String, action: String, item: [String: Any]) {
        guard !Self.vipCode().isEmpty, !id.isEmpty else { return }
        var pending = UserDefaults.standard.dictionary(forKey: pendingKey()) ?? [:]
        pending[id] = ["action": action, "item": item]
        UserDefaults.standard.set(pending, forKey: pendingKey())
    }

    /// Pushes queued add/remove operations, then reads the account's list from the server and
    /// merges it with this device's list (server first), exactly like Android FavoriteStore.sync.
    func syncFavorites() async {
        let code = Self.vipCode()
        let storageKey = Self.favoritesStorageKey()
        guard !code.isEmpty else {
            favorites = Self.readFavorites(storageKey)
            return
        }
        guard !syncingFavorites else { return }
        syncingFavorites = true
        defer { syncingFavorites = false }

        // First VIP sync on this device: favourites saved before the code are uploaded, not lost.
        if UserDefaults.standard.data(forKey: storageKey) == nil {
            let guest = Self.readFavorites(Self.favoritesKey)
            Self.writeFavorites(guest, key: storageKey)
            for item in guest { if let payload = Self.serverItem(item) { queuePending(id: payload["id"] as? String ?? "", action: "add", item: payload) } }
        }
        favorites = Self.readFavorites(storageKey)

        var pending = UserDefaults.standard.dictionary(forKey: pendingKey()) ?? [:]
        for (id, value) in pending {
            guard Self.vipCode() == code,
                  let op = value as? [String: Any], let action = op["action"] as? String,
                  let item = op["item"] as? [String: Any] else { continue }
            do {
                let response = try await api.movieGatewayPost(["action": action, "item": item, "code": code])
                guard response["success"] as? Bool == true else { return }
                pending.removeValue(forKey: id)
                UserDefaults.standard.set(pending, forKey: pendingKey())
            } catch {
                return // offline / not authorised yet: keep the queue and the local list
            }
        }

        guard Self.vipCode() == code,
              let response = try? await api.movieGatewayPost(["action": "favorites", "code": code]),
              let rows = response["items"] as? [[String: Any]] else { return }
        let serverItems = rows.compactMap(Self.localItem)
        let local = Self.readFavorites(storageKey)
        var merged: [MediaItem] = []
        var seen = Set<String>()
        for server in serverItems {
            let key = Self.canonicalKey(server) ?? server.id
            // Keep this device's richer copy (overview, AniList id…) when it has the same title.
            let localCopy = local.first { (Self.canonicalKey($0) ?? $0.id) == key }
            let use = localCopy ?? server
            if seen.insert(key).inserted { merged.append(use) }
        }
        for item in local {
            let key = Self.canonicalKey(item) ?? item.id
            // A local title the server no longer has stays only if it is still queued or local-only.
            let queued = (UserDefaults.standard.dictionary(forKey: pendingKey()) ?? [:])[key] != nil
            if Self.canonicalKey(item) == nil || queued, seen.insert(key).inserted { merged.append(item) }
        }
        guard Self.vipCode() == code else { return }
        favorites = merged
        Self.writeFavorites(merged, key: storageKey)
    }

    func collectionParts(_ id: String) async -> [MediaItem] {
        (try? await api.collectionParts(id)) ?? []
    }

    /// Seasons that loaded once, kept so a failed reload (after a long episode, a dropped
    /// connection…) never replaces them with «لا توجد حلقات».
    private var seasonsCache: [String: [MediaSeason]] = [:]

    func details(_ item: MediaItem, forceRefresh: Bool = false) async throws -> (MediaItem, [MediaSeason]) {
        let detailed: MediaItem
        do { detailed = try await api.fetchDetails(for: item) } catch {
            if !forceRefresh, let cached = seasonsCache[item.id], !cached.isEmpty { return (item, cached) }
            throw error
        }
        var seasons: [MediaSeason] = []
        if detailed.kind != .movie && !detailed.isMovieFormat {
            seasons = (try? await api.fetchSeasons(for: detailed)) ?? []
            if seasons.isEmpty {
                // One quiet retry before giving up (Android ApixViewModel episode retry).
                try? await Task.sleep(nanoseconds: 800_000_000)
                seasons = (try? await api.fetchSeasons(for: detailed)) ?? []
            }
            if seasons.isEmpty, let cached = seasonsCache[item.id] { seasons = cached }
            if !seasons.isEmpty { seasonsCache[item.id] = seasons }
        }
        return (detailed, seasons)
    }

    /// «محتوى مشابه» for the detail screen.
    func loadSimilar(_ item: MediaItem, key: String? = nil) async {
        let id = key ?? item.id
        if let cached = similarItems[id], !cached.isEmpty { return }
        let found = await api.similar(for: item).filter { $0.id != item.id && $0.id != id }
        if !found.isEmpty { similarItems[id] = found }
    }
}

/// Android FavoriteGroup.
enum MoviesFavoriteGroup: CaseIterable {
    case movies, series, anime, animation, collections
    var title: String {
        switch self {
        case .movies: return "الأفلام"
        case .series: return "المسلسلات"
        case .anime: return "الأنمي"
        case .animation: return "الأنيميشن"
        case .collections: return "سلاسل الأفلام"
        }
    }
    func matches(_ item: MediaItem) -> Bool {
        let collection = item.id.hasPrefix("collection:")
        let anime = item.kind == .anime || item.aniListId > 0
        switch self {
        case .collections: return collection
        case .anime: return !collection && anime
        case .animation: return false
        case .series: return !collection && !anime && item.kind == .series
        case .movies: return !collection && !anime && item.kind == .movie
        }
    }
}
