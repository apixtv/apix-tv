import SwiftUI

// MARK: - Watch history ("آخر ما تم مشاهدته", Android WatchHistoryStore + WatchHistoryUi)

struct MoviesHistoryEntry: Codable, Identifiable, Hashable {
    let item: MediaItem
    let season: Int?
    let episodeNumber: Int?
    let episodeTitle: String
    let episodeAniListId: Int
    let episodeAniListEpisode: Int
    let updatedAt: Date

    var id: String { item.id }
    var isEpisode: Bool { (episodeNumber ?? 0) > 0 }
    var episodeLabel: String? { isEpisode ? "الموسم \(season ?? 1) • الحلقة \(episodeNumber ?? 1)" : nil }

    var playbackRequest: MediaPlaybackRequest {
        guard let number = episodeNumber, number > 0 else {
            return MediaPlaybackRequest(item: item, season: nil, episode: nil)
        }
        let s = season ?? 1
        let episode = MediaEpisode(
            id: "\(item.id)_s\(s)_e\(number)", number: number, seasonNumber: s,
            title: episodeTitle, aniListId: episodeAniListId, aniListEpisode: episodeAniListEpisode
        )
        return MediaPlaybackRequest(item: item, season: s, episode: episode)
    }
}

enum MoviesHistoryStore {
    static let maxItems = 30
    private static let key = "ios_movies_watch_history_v1"

    static func load() -> [MoviesHistoryEntry] {
        guard let data = UserDefaults.standard.data(forKey: key),
              let list = try? JSONDecoder().decode([MoviesHistoryEntry].self, from: data) else { return [] }
        return list
    }

    static func save(_ list: [MoviesHistoryEntry]) {
        if let data = try? JSONEncoder().encode(Array(list.prefix(maxItems))) {
            UserDefaults.standard.set(data, forKey: key)
        }
    }
}

struct ApixContinueWatchingCard: View {
    let entry: MoviesHistoryEntry
    var width: CGFloat = 230
    let onResume: () -> Void
    let onDetails: () -> Void
    let onRemove: () -> Void

    var body: some View {
        Button(action: onResume) {
            VStack(alignment: .leading, spacing: 6) {
                ZStack {
                    let art = entry.item.backdropURL.isEmpty ? entry.item.posterURL : entry.item.backdropURL
                    ApixRemoteImage(url: art).frame(width: width, height: width * 9 / 16).clipped()
                    LinearGradient(colors: [.clear, Color.black.opacity(0.85)], startPoint: .top, endPoint: .bottom)
                    HStack(spacing: 4) {
                        Image(systemName: "play.fill").font(.system(size: 12, weight: .bold))
                        Text("استكمال المشاهدة").font(.system(size: 12, weight: .bold))
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.55))
                    .clipShape(Capsule())
                    if let label = entry.episodeLabel {
                        VStack {
                            HStack {
                                Text(label)
                                    .font(.system(size: 11, weight: .bold))
                                    .foregroundStyle(.black)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(ApixColors.gold)
                                    .clipShape(RoundedRectangle(cornerRadius: 8))
                                Spacer()
                            }
                            Spacer()
                        }
                        .padding(8)
                    }
                }
                .frame(width: width, height: width * 9 / 16)
                .clipShape(RoundedRectangle(cornerRadius: 16))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.white.opacity(0.12), lineWidth: 1))
                Text(entry.item.title)
                    .font(.system(size: 14, weight: .bold)).foregroundStyle(.white).lineLimit(1)
                Text(kindLabel(entry.item))
                    .font(.system(size: 12)).foregroundStyle(ApixColors.gray).lineLimit(1)
            }
            .frame(width: width, alignment: .leading)
            .contentShape(Rectangle())
        }
        .apixPlainButton()
        .contextMenu {
            Button { onResume() } label: { Label("استكمال المشاهدة", systemImage: "play.fill") }
            Button { onDetails() } label: { Label("صفحة العمل", systemImage: "info.circle") }
            Button(role: .destructive) { onRemove() } label: { Label("حذف من سجل المشاهدة", systemImage: "trash") }
        }
    }
}

struct MoviesHistoryRail: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore

    var body: some View {
        if !store.history.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                ApixSectionHeader(title: "آخر ما تم مشاهدته", action: "عرض الكل") { actions.push(.history) }
                    .padding(.horizontal, 18)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 14) {
                        ForEach(store.history.prefix(15)) { entry in
                            ApixContinueWatchingCard(
                                entry: entry,
                                onResume: { actions.play(entry.playbackRequest) },
                                onDetails: { actions.open(entry.item) },
                                onRemove: { store.removeHistory(entry.id) }
                            )
                        }
                    }
                    .padding(.horizontal, 18)
                }
            }
        }
    }
}

struct MoviesHistoryScreen: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    private let grid = [GridItem(.adaptive(minimum: 220, maximum: 260), spacing: 14, alignment: .top)]

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: "سجل المشاهدة", subtitle: "\(store.history.count) عمل", onBack: actions.back)
                if store.history.isEmpty {
                    ApixEmptyState(text: "لم تشاهد أي عمل بعد")
                } else {
                    HStack {
                        Spacer()
                        Button { store.clearHistory() } label: {
                            Label("مسح السجل", systemImage: "trash")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundStyle(Color(red: 1, green: 0.42, blue: 0.42))
                        }
                        .apixPlainButton()
                    }
                    .padding(.horizontal, 18)
                    LazyVGrid(columns: grid, spacing: 18) {
                        ForEach(store.history) { entry in
                            ApixContinueWatchingCard(
                                entry: entry, width: 220,
                                onResume: { actions.play(entry.playbackRequest) },
                                onDetails: { actions.open(entry.item) },
                                onRemove: { store.removeHistory(entry.id) }
                            )
                        }
                    }
                    .padding(.horizontal, 18)
                }
            }
            .padding(.bottom, 28)
        }
    }
}

// MARK: - Genres ("استكشف حسب التصنيف", Android ApixGenres + GenreCard)

struct MoviesGenre: Identifiable, Hashable {
    let slug: String
    let title: String
    let movieGenreId: Int
    let tvGenreId: Int?
    let icon: String
    let start: UInt32
    let end: UInt32
    var id: String { slug }

    func path(isMovie: Bool) -> String? {
        guard let genreId = isMovie ? movieGenreId : tvGenreId else { return nil }
        let excluded = genreId == 16 ? MoviesSection.blocked : "\(MoviesSection.blocked),16"
        return "/3/discover/\(isMovie ? "movie" : "tv")?with_genres=\(genreId)&without_genres=\(excluded)&sort_by=popularity.desc&vote_count.gte=20"
    }
}

let moviesGenres: [MoviesGenre] = [
    MoviesGenre(slug: "action", title: "أكشن", movieGenreId: 28, tvGenreId: 10759, icon: "flame.fill", start: 0xB71C1C, end: 0xFF6F00),
    MoviesGenre(slug: "adventure", title: "مغامرة", movieGenreId: 12, tvGenreId: 10759, icon: "map.fill", start: 0x1B5E20, end: 0x9E9D24),
    MoviesGenre(slug: "comedy", title: "كوميديا", movieGenreId: 35, tvGenreId: 35, icon: "face.smiling.fill", start: 0xF9A825, end: 0xFF7043),
    MoviesGenre(slug: "drama", title: "دراما", movieGenreId: 18, tvGenreId: 18, icon: "theatermasks.fill", start: 0x4A148C, end: 0xAD1457),
    MoviesGenre(slug: "horror", title: "رعب", movieGenreId: 27, tvGenreId: nil, icon: "moon.fill", start: 0x1A0000, end: 0x7F0000),
    MoviesGenre(slug: "thriller", title: "إثارة", movieGenreId: 53, tvGenreId: nil, icon: "bolt.fill", start: 0x263238, end: 0x00838F),
    MoviesGenre(slug: "scifi", title: "خيال علمي", movieGenreId: 878, tvGenreId: 10765, icon: "sparkles", start: 0x0D47A1, end: 0x00B8D4),
    MoviesGenre(slug: "fantasy", title: "فانتازيا", movieGenreId: 14, tvGenreId: 10765, icon: "wand.and.stars", start: 0x311B92, end: 0x7C4DFF),
    MoviesGenre(slug: "crime", title: "جريمة", movieGenreId: 80, tvGenreId: 80, icon: "shield.fill", start: 0x212121, end: 0x5D4037),
    MoviesGenre(slug: "mystery", title: "غموض", movieGenreId: 9648, tvGenreId: 9648, icon: "magnifyingglass", start: 0x1A237E, end: 0x37474F),
    MoviesGenre(slug: "romance", title: "رومانسي", movieGenreId: 10749, tvGenreId: nil, icon: "heart.fill", start: 0x880E4F, end: 0xFF4081),
    MoviesGenre(slug: "animation", title: "أنميشن", movieGenreId: 16, tvGenreId: 16, icon: "paintpalette.fill", start: 0x00695C, end: 0x64DD17),
    MoviesGenre(slug: "family", title: "عائلي", movieGenreId: 10751, tvGenreId: 10751, icon: "house.fill", start: 0x01579B, end: 0x4FC3F7),
    MoviesGenre(slug: "history", title: "تاريخي", movieGenreId: 36, tvGenreId: nil, icon: "building.columns.fill", start: 0x3E2723, end: 0xA1887F),
    MoviesGenre(slug: "war", title: "حروب", movieGenreId: 10752, tvGenreId: 10768, icon: "airplane", start: 0x33691E, end: 0x5D4037),
]

private extension Color {
    init(rgb: UInt32) {
        self.init(red: Double((rgb >> 16) & 0xFF) / 255, green: Double((rgb >> 8) & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255)
    }
}

struct ApixGenreCard: View {
    let genre: MoviesGenre
    let onClick: () -> Void
    var body: some View {
        Button(action: onClick) {
            ZStack(alignment: .bottomLeading) {
                LinearGradient(colors: [Color(rgb: genre.start), Color(rgb: genre.end)], startPoint: .topLeading, endPoint: .bottomTrailing)
                Image(systemName: genre.icon)
                    .font(.system(size: 76, weight: .bold))
                    .foregroundStyle(Color.white.opacity(0.28))
                    .rotationEffect(.degrees(-14))
                    .offset(x: 112, y: -4)
                VStack(alignment: .leading, spacing: 6) {
                    Image(systemName: genre.icon)
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 34, height: 34)
                        .background(Color.black.opacity(0.28))
                        .clipShape(Circle())
                    Text(genre.title).font(.system(size: 17, weight: .heavy)).foregroundStyle(.white)
                }
                .padding(14)
            }
            .frame(width: 170, height: 104)
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.white.opacity(0.2), lineWidth: 1))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }
}

struct MoviesGenreRail: View {
    let actions: MoviesActions
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            ApixSectionHeader(title: "استكشف حسب التصنيف").padding(.horizontal, 18)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 14) {
                    ForEach(moviesGenres) { genre in
                        ApixGenreCard(genre: genre) { actions.push(.genre(genre.slug)) }
                    }
                }
                .padding(.horizontal, 18)
            }
        }
    }
}

/// One genre, movies or series, with the same sort pills as a studio page.
struct MoviesGenreScreen: View {
    let slug: String
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var tab: MediaKind = .movie
    @State private var sort: MoviesSort = .popular
    private let grid = [GridItem(.adaptive(minimum: 160, maximum: 180), spacing: 14, alignment: .top)]

    var body: some View {
        let genre = moviesGenres.first { $0.slug == slug }
        let hasSeries = genre?.tvGenreId != nil
        let effective: MediaKind = hasSeries ? tab : .movie
        let key = "genre:\(slug):\(effective == .movie ? "movie" : "series")"
        let page = store.browsePages[key] ?? MoviesBrowsePage()
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: genre?.title ?? "", subtitle: "استكشف حسب التصنيف", onBack: actions.back)
                if hasSeries {
                    HStack(spacing: 10) {
                        ApixCategoryPill(text: "أفلام", selected: effective == .movie) { tab = .movie }
                        ApixCategoryPill(text: "مسلسلات", selected: effective == .series) { tab = .series }
                        Spacer()
                    }
                    .padding(.horizontal, 18)
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        Image(systemName: "arrow.up.arrow.down").foregroundStyle(ApixColors.gold)
                        ForEach(MoviesSort.allCases, id: \.self) { option in
                            ApixCategoryPill(text: option.label, selected: sort == option) { sort = option }
                        }
                    }
                    .padding(.horizontal, 18)
                }
                if page.items.isEmpty && page.loading {
                    ApixLoadingView().frame(height: 360)
                } else if page.items.isEmpty {
                    ApixEmptyState(text: page.error ?? "لا يوجد محتوى حالياً")
                } else {
                    LazyVGrid(columns: grid, spacing: 18) {
                        ForEach(page.items) { item in ApixPosterCard(item: item) { actions.open(item) } }
                    }
                    .padding(.horizontal, 18)
                    if !page.exhausted {
                        ApixLoadMoreButton(loading: page.loading) { Task { await store.loadMore(key) } }
                    }
                }
            }
            .padding(.bottom, 28)
        }
        .task(id: "\(key)-\(sort.rawValue)") { await store.ensureBrowse(key, sort: sort) }
    }
}
