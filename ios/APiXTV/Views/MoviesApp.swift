import SwiftUI
import Combine

// iOS port of the Android movies app (com.apix.app.ui.Home.Movies.ui.*):
// ApixTheme, ApixComponents, DashboardScreen, SectionScreen, DetailScreen,
// FavoritesScreen, SearchScreen, SettingsScreen and the Bottom/Side navigation.

// MARK: - Theme (ApixTheme.kt)

enum ApixColors {
    static let gold = Color(red: 1.0, green: 0.824, blue: 0.290)          // #FFD24A
    static let black = Color.black
    static let surface = Color(red: 0.075, green: 0.075, blue: 0.075)     // #131313
    static let surface2 = Color(red: 0.110, green: 0.110, blue: 0.110)    // #1C1C1C
    static let gray = Color(red: 0.725, green: 0.725, blue: 0.725)        // #B9B9B9
}

// MARK: - Navigation

enum MoviesTab: CaseIterable {
    case home, movies, series, anime, settings
    var label: String {
        switch self {
        case .home: return "الرئيسية"
        case .movies: return "الأفلام"
        case .series: return "المسلسلات"
        case .anime: return "الأنمي"
        case .settings: return "الإعدادات"
        }
    }
    var icon: String {
        switch self {
        case .home: return "house.fill"
        case .movies: return "film"
        case .series: return "tv"
        case .anime: return "play.circle.fill"
        case .settings: return "gearshape.fill"
        }
    }
    var kind: MediaKind? {
        switch self {
        case .movies: return .movie
        case .series: return .series
        case .anime: return .anime
        default: return nil
        }
    }
}

enum MoviesRoute: Hashable {
    case browse(String, String)          // key, title
    case aniList(String)                 // AniList rail id
    case studio(String)
    case collection(MediaItem)
    case detail(MediaItem)
    case search
    case favorites
    case history
    case genre(String)
    case download(MediaItem, MediaEpisode?)
    case downloads
}

struct MoviesAppView: View {
    let onExit: () -> Void
    @StateObject private var store = MoviesStore()
    @State private var tab: MoviesTab = .home
    @State private var stack: [MoviesRoute] = []
    @State private var playback: MediaPlaybackRequest?
    @Environment(\.horizontalSizeClass) private var hSize
    @Environment(\.verticalSizeClass) private var vSize

    var body: some View {
        GeometryReader { geo in
            // Landscape (iPhone or iPad) = side rail on the right; portrait = bottom bar like a phone.
            let wide = geo.size.width > geo.size.height
            let dedicated = stack.last.map { route -> Bool in
                switch route {
                case .detail, .search, .collection, .studio, .genre, .download, .downloads: return true
                default: return false
                }
            } ?? false
            ZStack {
                ApixColors.black.ignoresSafeArea()
                #if targetEnvironment(macCatalyst)
                // Mac keyboard: Esc = back, ⌘F = search, ⌘1 = home.
                Group {
                    Button("") { pop() }.keyboardShortcut(.cancelAction)
                    Button("") { push(.search) }.keyboardShortcut("f", modifiers: .command)
                    Button("") { stack.removeAll(); tab = .home }.keyboardShortcut("1", modifiers: .command)
                }
                .opacity(0).frame(width: 0, height: 0).accessibilityHidden(true)
                #endif
                if wide {
                    HStack(spacing: 0) {
                        if !dedicated { sideNav }
                        content(wide: true)
                    }
                } else {
                    VStack(spacing: 0) {
                        content(wide: false)
                        if !dedicated { bottomNav }
                    }
                }
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
        #if os(tvOS)
        // Siri Remote Menu/Back button walks back through the screens, like the Android TV back key.
        .onExitCommand { pop() }
        #endif
        .environmentObject(store)
        .preferredColorScheme(.dark)
        .task { await store.load() }
        .fullScreenCover(item: $playback) { request in
            MediaPlaybackView(request: request)
                .environment(\.layoutDirection, .leftToRight)
                .preferredColorScheme(.dark)
        }
    }

    private func push(_ route: MoviesRoute) { stack.append(route) }
    private func pop() { if !stack.isEmpty { stack.removeLast() } else if tab != .home { tab = .home } else { onExit() } }

    @ViewBuilder
    private func content(wide: Bool) -> some View {
        let actions = MoviesActions(
            open: { push(.detail($0)) },
            push: { push($0) },
            back: { pop() },
            play: { request in store.recordHistory(request); playback = request },
            exit: onExit
        )
        Group {
            if let route = stack.last {
                switch route {
                case .detail(let item):
                    MoviesDetailScreen(item: item, wide: wide, actions: actions).id(item.id)
                case .search:
                    MoviesSearchScreen(actions: actions)
                case .favorites:
                    MoviesFavoritesScreen(actions: actions)
                case .history:
                    MoviesHistoryScreen(actions: actions)
                case .genre(let slug):
                    MoviesGenreScreen(slug: slug, actions: actions).id(slug)
                case .collection(let item):
                    MoviesCollectionScreen(collection: item, actions: actions).id(item.id)
                case .studio(let id):
                    MoviesStudioScreen(studioID: id, actions: actions).id(id)
                case .browse(let key, let title):
                    MoviesBrowseScreen(key: key, title: title, actions: actions).id(key)
                case .aniList(let id):
                    MoviesAniListGrid(railID: id, actions: actions).id(id)
                case .download(let item, let episode):
                    MoviesDownloadSourceScreen(item: item, episode: episode, actions: actions)
                        .id("\(item.id)-\(episode?.id ?? "movie")")
                case .downloads:
                    MoviesDownloadsScreen(actions: actions)
                }
            } else {
                switch tab {
                case .home: MoviesDashboardScreen(wide: wide, actions: actions)
                case .movies: MoviesSectionScreen(kind: .movie, actions: actions)
                case .series: MoviesSectionScreen(kind: .series, actions: actions)
                case .anime: MoviesSectionScreen(kind: .anime, actions: actions)
                case .settings: MoviesSettingsScreen(actions: actions)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // ApixComponents.BottomNav: 76pt, surface, gold selected.
    private var bottomNav: some View {
        HStack(spacing: 0) {
            ForEach(MoviesTab.allCases, id: \.self) { item in
                let selected = stack.isEmpty && tab == item
                Button {
                    stack.removeAll(); tab = item
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: item.icon).font(.system(size: 20))
                        Text(item.label).font(.system(size: 11, weight: .bold)).lineLimit(1)
                    }
                    .foregroundStyle(selected ? ApixColors.gold : ApixColors.gray)
                    .frame(maxWidth: .infinity, minHeight: 64)
                    .contentShape(Rectangle())
                }
                .apixPlainButton()
            }
        }
        .padding(.bottom, 4)
        .background(ApixColors.surface.ignoresSafeArea(edges: .bottom))
    }

    // ApixComponents.SideNav: 196pt rail, logo, NavItem rows.
    private var sideNav: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("APiX TV")
                .font(.system(size: 22, weight: .black))
                .foregroundStyle(ApixColors.gold)
                .padding(.bottom, 12)
            ForEach(MoviesTab.allCases, id: \.self) { item in
                let selected = stack.isEmpty && tab == item
                Button {
                    stack.removeAll(); tab = item
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: item.icon).font(.system(size: 18))
                        Text(item.label).font(.system(size: 15, weight: .bold))
                        Spacer(minLength: 0)
                    }
                    .foregroundStyle(selected ? .black : .white)
                    .padding(.horizontal, 14)
                    .frame(height: 48)
                    .background(selected ? ApixColors.gold : Color.clear)
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    .contentShape(Rectangle())
                }
                .apixPlainButton()
            }
            Spacer()
            Button(action: onExit) {
                HStack(spacing: 12) {
                    Image(systemName: "arrow.backward").font(.system(size: 18))
                    Text("القائمة الرئيسية").font(.system(size: 14, weight: .bold))
                    Spacer(minLength: 0)
                }
                .foregroundStyle(ApixColors.gray)
                .padding(.horizontal, 14)
                .frame(height: 44)
                .contentShape(Rectangle())
            }
            .apixPlainButton()
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 28)
        .frame(width: 196)
        .frame(maxHeight: .infinity)
        .background(ApixColors.surface.ignoresSafeArea())
    }
}

struct MoviesActions {
    let open: (MediaItem) -> Void
    let push: (MoviesRoute) -> Void
    let back: () -> Void
    let play: (MediaPlaybackRequest) -> Void
    let exit: () -> Void
}

// MARK: - Components (ApixComponents.kt)

struct ApixRemoteImage: View {
    let url: String
    var body: some View {
        if let u = URL(string: url), !url.isEmpty {
            AsyncImage(url: u, transaction: Transaction(animation: .easeOut(duration: 0.2))) { phase in
                switch phase {
                case .success(let image): image.resizable().scaledToFill()
                default: ApixColors.surface2
                }
            }
        } else {
            ApixColors.surface2
        }
    }
}

struct ApixTopBar: View {
    let title: String
    var subtitle: String = ""
    var onBack: (() -> Void)?
    var body: some View {
        HStack(spacing: 12) {
            if let onBack = onBack {
                Button(action: onBack) {
                    Image(systemName: "arrow.backward")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(ApixColors.surface2)
                        .clipShape(Circle())
                }
                .apixPlainButton()
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.system(size: 22, weight: .black)).foregroundStyle(.white).lineLimit(1)
                if !subtitle.isEmpty {
                    Text(subtitle).font(.system(size: 13)).foregroundStyle(ApixColors.gray).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 18)
        .padding(.top, 12)
        .padding(.bottom, 8)
    }
}

/// ApixActionButton: gold pill with icon, fixed 46pt height on phones so it never collapses.
struct ApixActionButton: View {
    let text: String
    var icon: String = "play.fill"
    var primary = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: icon).font(.system(size: 15, weight: .bold))
                Text(text).font(.system(size: 14, weight: .black)).lineLimit(1)
            }
            .foregroundStyle(primary ? .black : .white)
            .padding(.horizontal, 20)
            .frame(minWidth: 132, minHeight: 46)
            .background(primary ? ApixColors.gold : Color.white.opacity(0.14))
            .clipShape(Capsule())
            .contentShape(Capsule())
        }
        .apixPlainButton()
    }
}

struct ApixHeroCard: View {
    let item: MediaItem
    var actionText = "شاهد الآن"
    var height: CGFloat = 430
    let onClick: () -> Void
    var body: some View {
        // The card's size comes only from the fixed height and the available width: the artwork
        // is an overlay, so a wide backdrop can never stretch the card past the screen and push
        // the title or the watch button out of view (iPhone / iPad portrait).
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .overlay {
                ApixRemoteImage(url: item.backdropURL.isEmpty ? item.posterURL : item.backdropURL)
                    .allowsHitTesting(false)
            }
            .overlay {
                LinearGradient(colors: [.clear, Color.black.opacity(0.55), Color.black.opacity(0.94)],
                               startPoint: .top, endPoint: .bottom)
                    .allowsHitTesting(false)
            }
            .overlay(alignment: .bottomLeading) {
            VStack(alignment: .leading, spacing: 9) {
                HStack(spacing: 8) {
                    if !item.rating.isEmpty && item.rating != "0.0" { ApixMetaPill(text: "★ \(item.rating)") }
                    if !item.year.isEmpty { ApixMetaPill(text: item.year) }
                    ApixMetaPill(text: kindLabel(item))
                }
                Text(item.title)
                    .font(.system(size: 30, weight: .black))
                    .foregroundStyle(.white)
                    .lineLimit(2)
                    .minimumScaleFactor(0.7)
                if !item.overview.isEmpty {
                    Text(item.overview)
                        .font(.system(size: 14))
                        .foregroundStyle(Color.white.opacity(0.82))
                        .lineLimit(3)
                }
                ApixActionButton(text: actionText, action: onClick)
                    .padding(.top, 4)
                    .fixedSize()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(22)
            }
        .clipShape(RoundedRectangle(cornerRadius: 30))
        .contentShape(RoundedRectangle(cornerRadius: 30))
        .onTapGesture(perform: onClick)
    }
}

struct ApixMetaPill: View {
    let text: String
    var body: some View {
        Text(text)
            .font(.system(size: 12, weight: .bold))
            .foregroundStyle(.white)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(Color.black.opacity(0.45))
            .clipShape(Capsule())
            .lineLimit(1)
    }
}

struct ApixSectionHeader: View {
    let title: String
    var action: String?
    var onAction: (() -> Void)?
    var body: some View {
        HStack {
            Text(title).font(.system(size: 21, weight: .black)).foregroundStyle(.white)
            Spacer()
            if let action = action, let onAction = onAction {
                Button(action: onAction) {
                    Text(action)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(ApixColors.gold)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .contentShape(Rectangle())
                }
                .apixPlainButton()
            }
        }
    }
}

struct ApixPosterCard: View {
    let item: MediaItem
    var width: CGFloat = 160
    var showDate = false
    let onClick: () -> Void
    var body: some View {
        Button(action: onClick) {
            VStack(alignment: .leading, spacing: 8) {
                ZStack(alignment: .topLeading) {
                    ApixRemoteImage(url: item.posterURL)
                        .frame(width: width, height: width * 1.5)
                        .clipped()
                    if !item.rating.isEmpty && item.rating != "0.0" {
                        Text("★ \(item.rating)")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(ApixColors.gold)
                            .padding(.horizontal, 8).padding(.vertical, 4)
                            .background(Color.black.opacity(0.7))
                            .clipShape(Capsule())
                            .padding(8)
                    }
                }
                .frame(width: width, height: width * 1.5)
                .clipShape(RoundedRectangle(cornerRadius: 22))
                Text(item.title)
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Text(showDate && !item.releaseDate.isEmpty ? MoviesDates.display(item.releaseDate) : subtitle(item))
                    .font(.system(size: 12))
                    .foregroundStyle(showDate ? ApixColors.gold : ApixColors.gray)
                    .lineLimit(1)
            }
            .frame(width: width, alignment: .leading)
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }

    private func subtitle(_ item: MediaItem) -> String {
        [item.year, kindLabel(item)].filter { !$0.isEmpty }.joined(separator: " • ")
    }
}

struct ApixStudioCard: View {
    let studio: MoviesStudio
    let onClick: () -> Void
    var body: some View {
        Button(action: onClick) {
            VStack(spacing: 10) {
                if studio.logo.hasPrefix("builtin:") {
                    ApixBuiltinStudioLogo(key: String(studio.logo.dropFirst("builtin:".count)))
                        .frame(width: 130, height: 44)
                } else {
                    ApixRemoteImage(url: studio.logo)
                        .scaledToFit()
                        .frame(width: 110, height: 44)
                }
                Text(studio.name).font(.system(size: 13, weight: .black)).foregroundStyle(.white).lineLimit(1)
            }
            .frame(width: 170, height: 118)
            .background(
                LinearGradient(colors: [studio.accent.opacity(0.35), ApixColors.surface2], startPoint: .topLeading, endPoint: .bottomTrailing)
            )
            .clipShape(RoundedRectangle(cornerRadius: 24))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(studio.accent.opacity(0.45), lineWidth: 1))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }
}

struct ApixCollectionCard: View {
    let item: MediaItem
    let onClick: () -> Void
    var body: some View {
        Button(action: onClick) {
            ZStack(alignment: .bottomLeading) {
                ApixRemoteImage(url: item.backdropURL).frame(width: 290, height: 165).clipped()
                LinearGradient(colors: [.clear, Color.black.opacity(0.9)], startPoint: .top, endPoint: .bottom)
                VStack(alignment: .leading, spacing: 3) {
                    Text(item.title).font(.system(size: 15, weight: .black)).foregroundStyle(.white).lineLimit(1)
                    Text(item.originalTitle).font(.system(size: 12)).foregroundStyle(ApixColors.gold).lineLimit(1)
                }
                .padding(14)
            }
            .frame(width: 290, height: 165)
            .clipShape(RoundedRectangle(cornerRadius: 24))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }
}

struct ApixCategoryPill: View {
    let text: String
    let selected: Bool
    let onClick: () -> Void
    var body: some View {
        Button(action: onClick) {
            Text(text)
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(selected ? .black : .white)
                .padding(.horizontal, 16)
                .frame(height: 38)
                .background(selected ? ApixColors.gold : ApixColors.surface2)
                .clipShape(Capsule())
                .contentShape(Capsule())
        }
        .apixPlainButton()
    }
}

struct ApixPosterRail: View {
    let items: [MediaItem]
    var showDate = false
    let onClick: (MediaItem) -> Void
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(alignment: .top, spacing: 14) {
                ForEach(items) { item in
                    ApixPosterCard(item: item, showDate: showDate) { onClick(item) }
                }
            }
            .padding(.horizontal, 18)
        }
    }
}

struct ApixLoadMoreButton: View {
    let loading: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if loading { ProgressView().tint(.black) }
                Text(loading ? "جارٍ التحميل..." : "المزيد").font(.system(size: 14, weight: .black))
            }
            .foregroundStyle(.black)
            .frame(maxWidth: 260, minHeight: 46)
            .background(ApixColors.gold)
            .clipShape(Capsule())
        }
        .apixPlainButton()
        .disabled(loading)
        .frame(maxWidth: .infinity)
    }
}

struct ApixEmptyState: View {
    let text: String
    var body: some View {
        Text(text)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(ApixColors.gray)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(40)
    }
}

struct ApixLoadingView: View {
    var body: some View {
        VStack(spacing: 12) {
            ProgressView().tint(ApixColors.gold).scaleEffect(1.3)
            Text("جارٍ تحميل المحتوى...").foregroundStyle(ApixColors.gray).font(.system(size: 14))
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

func kindLabel(_ item: MediaItem) -> String {
    if item.id.hasPrefix("collection:") { return "سلسلة" }
    switch item.kind {
    case .movie: return "فيلم"
    case .series: return "مسلسل"
    case .anime: return item.isMovieFormat ? "فيلم أنمي" : "أنمي"
    }
}

private let posterGrid = [GridItem(.adaptive(minimum: 160, maximum: 180), spacing: 14, alignment: .top)]

private func openItem(_ item: MediaItem, _ actions: MoviesActions) {
    if item.id.hasPrefix("collection:") { actions.push(.collection(item)) } else { actions.open(item) }
}

// MARK: - Dashboard (DashboardScreen.kt)

/// Android FeaturedSlider: swipeable pages, auto-advance every 5 s that restarts after each
/// settled move (so it never bounces between two works), tap anywhere on the card to open its
/// details, arrows (landscape / wide) bottom-left and dots on the right.
struct ApixFeaturedSlider: View {
    let items: [MediaItem]
    @Binding var index: Int
    let showArrows: Bool
    let height: CGFloat
    let onOpen: (MediaItem) -> Void

    private func go(_ delta: Int) {
        guard !items.isEmpty else { return }
        withAnimation(.easeInOut(duration: 0.45)) {
            index = (index + delta + items.count) % items.count
        }
    }

    var body: some View {
        VStack(spacing: 10) {
            TabView(selection: $index) {
                ForEach(Array(items.enumerated()), id: \.element.id) { i, item in
                    ApixHeroCard(item: item, height: height) { onOpen(item) }
                        .padding(.horizontal, 18)
                        .tag(i)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .frame(height: height)
            // Restarted on every settled page change (auto or manual): one clean step forward.
            .task(id: index) {
                guard items.count > 1 else { return }
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                if Task.isCancelled { return }
                go(+1)
            }
            .onChange(of: items.count) { count in
                if count > 0 && index >= count { index = 0 }
            }
            // Physical left/right regardless of RTL: arrows bottom-left, dots on the right.
            HStack(spacing: 10) {
                if showArrows {
                    // RTL pager: the next work sits to the LEFT, so the left arrow moves forward.
                    ApixSliderArrow(left: true) { go(+1) }
                    ApixSliderArrow(left: false) { go(-1) }
                }
                Spacer()
                HStack(spacing: 5) {
                    ForEach((0..<items.count).reversed(), id: \.self) { i in
                        Capsule()
                            .fill(i == index ? ApixColors.gold : Color.white.opacity(0.25))
                            .frame(width: i == index ? 18 : 6, height: 6)
                    }
                }
                .animation(.easeInOut(duration: 0.25), value: index)
            }
            .padding(.horizontal, 18)
            .environment(\.layoutDirection, .leftToRight)
        }
    }
}

struct ApixSliderArrow: View {
    let left: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: left ? "chevron.left" : "chevron.right")
                .font(.system(size: 18, weight: .bold))
                .foregroundStyle(.white)
                .frame(width: 42, height: 42)
                .background(Color.white.opacity(0.10))
                .clipShape(Circle())
                .overlay(Circle().stroke(Color.white.opacity(0.25), lineWidth: 1))
        }
        .apixPlainButton()
        .accessibilityLabel(left ? "العمل التالي" : "العمل السابق")
    }
}

struct MoviesDashboardScreen: View {
    let wide: Bool
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var heroIndex = 0

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 24) {
                topRow
                if store.loading && store.rails.isEmpty {
                    ApixLoadingView().frame(height: 420)
                } else if let error = store.error {
                    VStack(spacing: 14) {
                        ApixEmptyState(text: error)
                        ApixActionButton(text: "تحديث", icon: "arrow.clockwise") { Task { await store.load(force: true) } }
                    }
                } else {
                    let featured = store.featured
                    if !featured.isEmpty {
                        ApixFeaturedSlider(items: featured, index: $heroIndex, showArrows: wide,
                                           height: wide ? 430 : 520, onOpen: { actions.open($0) })
                    }
                    VStack(alignment: .leading, spacing: 14) {
                        ApixSectionHeader(title: "الشركات العالمية").padding(.horizontal, 18)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 14) {
                                ForEach(moviesStudios) { studio in
                                    ApixStudioCard(studio: studio) { actions.push(.studio(studio.id)) }
                                }
                            }
                            .padding(.horizontal, 18)
                        }
                    }
                    MoviesHistoryRail(actions: actions)
                    // Occasion rail (رأس السنة، الهالوين، العيد…): only around the occasion.
                    MoviesSeasonalRail(actions: actions)
                    rail(.moviesForeign, title: "أفلام")
                    rail(.seriesForeign, title: "مسلسلات")
                    if !store.animeSeries.isEmpty {
                        VStack(alignment: .leading, spacing: 14) {
                            ApixSectionHeader(title: "أنمي", action: "المزيد") { actions.push(.aniList("popular_anime")) }
                                .padding(.horizontal, 18)
                            ApixPosterRail(items: Array(store.animeSeries.prefix(18))) { actions.open($0) }
                        }
                    }
                    if !store.upcoming.isEmpty {
                        VStack(alignment: .leading, spacing: 14) {
                            ApixSectionHeader(title: "سينزل قريباً", action: "المزيد") {
                                actions.push(.browse(MoviesSection.upcomingMovies.rawValue, "سينزل قريباً"))
                            }
                            .padding(.horizontal, 18)
                            ApixPosterRail(items: Array(store.upcoming.prefix(18)), showDate: true) { actions.open($0) }
                        }
                    }
                    MoviesGenreRail(actions: actions)
                    VStack(alignment: .leading, spacing: 14) {
                        ApixSectionHeader(title: "سلاسل الأفلام").padding(.horizontal, 18)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 14) {
                                ForEach(moviesCollections) { item in
                                    ApixCollectionCard(item: item) { actions.push(.collection(item)) }
                                }
                            }
                            .padding(.horizontal, 18)
                        }
                    }
                }
            }
            .padding(.bottom, 28)
        }
        .refreshable { await store.load(force: true) }
    }

    private var topRow: some View {
        HStack(spacing: 10) {
            if !wide {
                // Top-right (RTL leading) button back to the APiX home hub.
                Button(action: actions.exit) {
                    Image(systemName: "house.fill")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(ApixColors.gold)
                        .frame(width: 44, height: 44)
                        .background(ApixColors.surface2)
                        .clipShape(Circle())
                }
                .apixPlainButton()
                .accessibilityLabel("الواجهة الرئيسية")
            }
            HStack(spacing: 8) {
                Image(systemName: "calendar").foregroundStyle(ApixColors.gold)
                Text(todayArabic()).font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
            }
            .padding(.horizontal, 14)
            .frame(height: 44)
            .background(ApixColors.surface2)
            .clipShape(Capsule())
            Spacer()
            Button { actions.push(.search) } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.black)
                    .frame(width: 48, height: 48)
                    .background(ApixColors.gold)
                    .clipShape(Circle())
            }
            .apixPlainButton()
        }
        .padding(.horizontal, 18)
        .padding(.top, 12)
    }

    @ViewBuilder
    private func rail(_ section: MoviesSection, title: String) -> some View {
        let items = store.items(section)
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                ApixSectionHeader(title: title, action: "المزيد") { actions.push(.browse(section.rawValue, section.title)) }
                    .padding(.horizontal, 18)
                ApixPosterRail(items: Array(items.prefix(18))) { actions.open($0) }
            }
        }
    }

    private func todayArabic() -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar")
        f.dateFormat = "EEEE d MMMM"
        return f.string(from: Date())
    }
}

// MARK: - Section tab (SectionScreen.kt)

struct MoviesSectionScreen: View {
    let kind: MediaKind
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var selected: String = "all"

    private var title: String {
        switch kind { case .movie: return "الأفلام"; case .series: return "المسلسلات"; case .anime: return "الأنمي" }
    }

    private struct Rail: Identifiable {
        let id: String
        let title: String
        let items: [MediaItem]
        let route: MoviesRoute?
        var showDate = false
    }

    private var rails: [Rail] {
        var out: [Rail] = []
        if kind == .anime {
            if !store.animeSeries.isEmpty { out.append(Rail(id: "popular_anime", title: "مسلسلات أنمي", items: store.animeSeries, route: .aniList("popular_anime"))) }
            if !store.animeMovies.isEmpty { out.append(Rail(id: "anime_movies", title: "أفلام أنمي", items: store.animeMovies, route: .aniList("anime_movies"))) }
        }
        for section in MoviesSection.sections(for: kind) {
            let items = store.items(section)
            if !items.isEmpty {
                out.append(Rail(id: section.rawValue, title: section.title, items: items,
                                route: .browse(section.rawValue, section.title), showDate: section == .upcomingAnime))
            }
        }
        if kind == .movie && !store.upcoming.isEmpty {
            out.append(Rail(id: "upcoming_movies", title: "سينزل قريباً", items: store.upcoming,
                            route: .browse(MoviesSection.upcomingMovies.rawValue, "سينزل قريباً"), showDate: true))
        }
        return out
    }

    var body: some View {
        let all = rails
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 22) {
                ApixTopBar(title: title, subtitle: "\(all.reduce(0) { $0 + $1.items.count }) عنوان")
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ApixCategoryPill(text: "الكل", selected: selected == "all") { selected = "all" }
                        ForEach(all) { rail in
                            ApixCategoryPill(text: rail.title, selected: selected == rail.id) { selected = rail.id }
                        }
                    }
                    .padding(.horizontal, 18)
                }
                if store.loading && all.isEmpty {
                    ApixLoadingView().frame(height: 360)
                } else if all.isEmpty {
                    ApixEmptyState(text: "لا يوجد محتوى حالياً")
                } else if selected == "all" {
                    if kind == .movie { MoviesSeasonalRail(actions: actions) }
                    ForEach(all) { rail in
                        VStack(alignment: .leading, spacing: 14) {
                            ApixSectionHeader(title: rail.title, action: "المزيد") {
                                if let route = rail.route { actions.push(route) }
                            }
                            .padding(.horizontal, 18)
                            ApixPosterRail(items: Array(rail.items.prefix(18)), showDate: rail.showDate) { actions.open($0) }
                        }
                    }
                } else if let rail = all.first(where: { $0.id == selected }) {
                    LazyVGrid(columns: posterGrid, spacing: 18) {
                        ForEach(rail.items) { item in
                            ApixPosterCard(item: item, showDate: rail.showDate) { actions.open(item) }
                        }
                    }
                    .padding(.horizontal, 18)
                    if let route = rail.route {
                        ApixLoadMoreButton(loading: false) { actions.push(route) }
                    }
                }
            }
            .padding(.bottom, 28)
        }
        .refreshable { await store.load(force: true) }
    }
}

// MARK: - Browse grid with sort + paging (SectionScreen browse mode)

struct MoviesBrowseScreen: View {
    let key: String
    let title: String
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var sort: MoviesSort = .popular

    var body: some View {
        let page = store.browsePages[key] ?? MoviesBrowsePage()
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: title, subtitle: "\(page.items.count) عنوان", onBack: actions.back)
                if !key.hasPrefix("seasonal:") { sortRow }
                if page.items.isEmpty && page.loading {
                    ApixLoadingView().frame(height: 360)
                } else if page.items.isEmpty {
                    ApixEmptyState(text: page.error ?? "لا يوجد محتوى حالياً")
                } else {
                    LazyVGrid(columns: posterGrid, spacing: 18) {
                        ForEach(page.items) { item in
                            ApixPosterCard(item: item, showDate: key.hasPrefix("upcoming")) { actions.open(item) }
                        }
                    }
                    .padding(.horizontal, 18)
                    if !page.exhausted {
                        ApixLoadMoreButton(loading: page.loading) { Task { await store.loadMore(key) } }
                    }
                }
            }
            .padding(.bottom, 28)
        }
        .task(id: sort) { await store.ensureBrowse(key, sort: sort) }
    }

    private var sortRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                Image(systemName: "arrow.up.arrow.down").foregroundStyle(ApixColors.gold)
                ForEach(MoviesSort.allCases, id: \.self) { option in
                    ApixCategoryPill(text: option.label, selected: sort == option) { sort = option }
                }
            }
            .padding(.horizontal, 18)
        }
    }
}

struct MoviesAniListGrid: View {
    let railID: String
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    var body: some View {
        let items = railID == "anime_movies" ? store.animeMovies : store.animeSeries
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: railID == "anime_movies" ? "أفلام أنمي" : "مسلسلات أنمي",
                           subtitle: "\(items.count) عنوان", onBack: actions.back)
                LazyVGrid(columns: posterGrid, spacing: 18) {
                    ForEach(items) { item in ApixPosterCard(item: item) { actions.open(item) } }
                }
                .padding(.horizontal, 18)
            }
            .padding(.bottom, 28)
        }
    }
}

// MARK: - Studio (SectionScreen studio mode)

struct MoviesStudioScreen: View {
    let studioID: String
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var tab: MediaKind = .movie
    @State private var sort: MoviesSort = .popular

    var body: some View {
        let studio = moviesStudios.first { $0.id == studioID }
        let key = "studio:\(studioID):\(tab == .movie ? "movie" : "series")"
        let page = store.browsePages[key] ?? MoviesBrowsePage()
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: studio?.name ?? "", subtitle: studio?.overview ?? "", onBack: actions.back)
                if !moviesOnlyStudios.contains(studioID) {
                    HStack(spacing: 10) {
                        ApixCategoryPill(text: "أفلام", selected: tab == .movie) { tab = .movie }
                        ApixCategoryPill(text: "مسلسلات", selected: tab == .series) { tab = .series }
                        Spacer()
                    }
                    .padding(.horizontal, 18)
                }
                if studioID != "oscar" {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        Image(systemName: "arrow.up.arrow.down").foregroundStyle(ApixColors.gold)
                        ForEach(MoviesSort.allCases, id: \.self) { option in
                            ApixCategoryPill(text: option.label, selected: sort == option) { sort = option }
                        }
                    }
                    .padding(.horizontal, 18)
                }
                }
                if page.items.isEmpty && page.loading {
                    ApixLoadingView().frame(height: 360)
                } else if page.items.isEmpty {
                    ApixEmptyState(text: page.error ?? "لا يوجد محتوى حالياً")
                } else {
                    LazyVGrid(columns: posterGrid, spacing: 18) {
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

// MARK: - Collection (CollectionScreen)

struct MoviesCollectionScreen: View {
    let collection: MediaItem
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var parts: [MediaItem] = []
    @State private var loading = true

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                ApixTopBar(title: collection.title, subtitle: collection.originalTitle, onBack: actions.back)
                ApixHeroCard(item: collection, actionText: store.isFavorite(collection.id) ? "في المفضلة" : "أضف للمفضلة", height: 300) {
                    store.toggleFavorite(collection)
                }
                .padding(.horizontal, 18)
                ApixSectionHeader(title: "أجزاء السلسلة").padding(.horizontal, 18)
                if loading {
                    ApixLoadingView().frame(height: 260)
                } else if parts.isEmpty {
                    ApixEmptyState(text: "لا توجد أجزاء متاحة")
                } else {
                    LazyVGrid(columns: posterGrid, spacing: 18) {
                        ForEach(parts) { item in ApixPosterCard(item: item) { actions.open(item) } }
                    }
                    .padding(.horizontal, 18)
                }
            }
            .padding(.bottom, 28)
        }
        .task {
            parts = await store.collectionParts(collection.id)
            loading = false
        }
    }
}

// MARK: - Detail (DetailScreen.kt)

struct MoviesDetailScreen: View {
    let item: MediaItem
    let wide: Bool
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var detailed: MediaItem?
    @State private var seasons: [MediaSeason] = []
    @State private var loading = true
    @State private var error: String?
    @State private var selectedSeason = 0
    @State private var reversed = false
    @State private var followingSeries = false
    @State private var followingRelease = false
    @State private var showEpisodePicker = false

    private var current: MediaItem { detailed ?? item }
    private var canFollow: Bool { isEpisodic && current.tmdbId > 0 }
    /// Android `ApixItem.isUnreleased`: a future TIMPD release date locks playback.
    private var isUnreleased: Bool {
        let date = current.releaseDate
        if date.count >= 10 { return date > MoviesDates.today() }
        return current.isUpcoming && date.isEmpty
    }
    /// Anime films never get notification buttons (Android DetailScreen).
    private var isAnimeFilm: Bool { current.kind == .anime && current.isMovieFormat }
    private var lockedText: String? {
        guard isUnreleased else { return nil }
        let kind = (current.kind == .movie || current.isMovieFormat) ? "الفيلم" : "المسلسل"
        return current.releaseDate.count >= 10
            ? "\(kind) سينزل بتاريخ \(MoviesDates.display(current.releaseDate))"
            : "\(kind) سينزل قريباً"
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 20) {
                ApixTopBar(title: current.title, subtitle: kindLabel(current), onBack: actions.back)
                hero
                    .padding(.horizontal, 18)
                #if !os(tvOS)
                if lockedText == nil {
                    downloadButton
                        .padding(.horizontal, 18)
                        .padding(.top, -8)
                }
                #endif
                notificationButton
                    .padding(.horizontal, 18)
                infoBlock
                    .padding(.horizontal, 18)
                if loading {
                    ProgressView().tint(ApixColors.gold).frame(maxWidth: .infinity).padding(24)
                } else if let error = error {
                    refreshBlock(error)
                } else if !seasons.isEmpty {
                    episodesBlock
                } else if isEpisodic {
                    // A failed episode load (after a long episode, a dropped connection…) offers
                    // «تحديث» instead of leaving «لا توجد حلقات» for good (Android DetailScreen).
                    refreshBlock("لا توجد حلقات لهذا الموسم حالياً")
                }
                similarBlock
            }
            .padding(.bottom, 32)
        }
        .task { await load() }
        .sheet(isPresented: $showEpisodePicker) {
            MoviesDownloadEpisodePicker(item: current, seasons: seasons) { episode in
                actions.push(.download(current, episode))
            }
        }
        .onAppear {
            followingSeries = SeriesFollowStoreIOS.isFollowed(item.tmdbId)
            followingRelease = ReleaseFollowStoreIOS.isFollowed(item)
        }
        .onChange(of: detailed?.releaseDate ?? "") { _ in
            followingRelease = ReleaseFollowStoreIOS.isFollowed(current)
        }
    }

    private func toggleReleaseFollow() {
        let enable = !followingRelease
        followingRelease = enable
        let target = current
        Task {
            if enable { await AppNotificationsIOS.shared.requestPermission() }
            await ReleaseFollowStoreIOS.setFollowed(target, enabled: enable)
        }
    }

    /// Android DetailScreen: "نبّهني عند النزول" for titles not out yet, otherwise
    /// "تفعيل إشعارات المسلسل" for series (new episodes). Anime films get neither.
    @ViewBuilder
    private var notificationButton: some View {
        if isAnimeFilm {
            EmptyView()
        } else if isUnreleased && current.tmdbId > 0 {
            wideBellButton(on: followingRelease,
                           text: followingRelease ? "إيقاف تنبيه النزول" : "نبّهني عند النزول",
                           action: toggleReleaseFollow)
        } else if canFollow {
            wideBellButton(on: followingSeries,
                           text: followingSeries ? "إيقاف إشعارات المسلسل" : "تفعيل إشعارات المسلسل",
                           action: toggleFollow)
        }
    }

    private func wideBellButton(on: Bool, text: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: on ? "bell.slash.fill" : "bell.fill").font(.system(size: 15, weight: .bold))
                Text(text).font(.system(size: 14, weight: .black)).lineLimit(1)
            }
            .foregroundStyle(on ? .black : .white)
            .frame(maxWidth: .infinity, minHeight: 46)
            .background(on ? ApixColors.gold : Color.white.opacity(0.14))
            .clipShape(Capsule())
            .contentShape(Capsule())
        }
        .apixPlainButton()
    }

    private func toggleFollow() {
        let enable = !followingSeries
        followingSeries = enable
        let target = current
        Task {
            if enable { await AppNotificationsIOS.shared.requestPermission() }
            await SeriesFollowStoreIOS.setFollowed(target, enabled: enable)
        }
    }

    private var isEpisodic: Bool { current.kind != .movie && !current.isMovieFormat }
    private var isFav: Bool { store.isFavorite(item) || store.isFavorite(current) }

    private var hero: some View {
        // Fixed-size card (Android HeroCard): artwork is an overlay so its aspect ratio never
        // changes the card or hides the watch / favourite buttons on iPad portrait.
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: wide ? 420 : 400)
            .overlay {
                ApixRemoteImage(url: current.backdropURL.isEmpty ? current.posterURL : current.backdropURL)
                    .allowsHitTesting(false)
            }
            .overlay {
                LinearGradient(colors: [.clear, Color.black.opacity(0.92)], startPoint: .center, endPoint: .bottom)
                    .allowsHitTesting(false)
            }
            .overlay(alignment: .bottomLeading) {
            HStack(alignment: .bottom, spacing: 16) {
                ApixRemoteImage(url: current.posterURL)
                    .frame(width: wide ? 150 : 104, height: wide ? 225 : 156)
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                VStack(alignment: .leading, spacing: 10) {
                    Text(current.title)
                        .font(.system(size: wide ? 30 : 22, weight: .black))
                        .foregroundStyle(.white)
                        .lineLimit(2)
                        .minimumScaleFactor(0.7)
                    HStack(spacing: 8) {
                        if !current.rating.isEmpty && current.rating != "0.0" { ApixMetaPill(text: "★ \(current.rating)") }
                        if !current.year.isEmpty { ApixMetaPill(text: current.year) }
                    }
                    if let lockedText {
                        HStack(spacing: 5) {
                            Image(systemName: "lock.fill").font(.system(size: 12, weight: .bold))
                            Text(lockedText).font(.system(size: 13, weight: .bold)).lineLimit(1)
                        }
                        .foregroundStyle(ApixColors.gold)
                    }
                    HStack(spacing: 10) {
                        if lockedText != nil {
                            // Not out yet: the watch button is a lock (Android "مقفلة").
                            ApixActionButton(text: "مقفل", icon: "lock.fill") {}
                                .fixedSize()
                                .allowsHitTesting(false)
                        } else {
                            ApixActionButton(text: isEpisodic ? "شاهد الحلقة 1" : "شاهد الآن") { playFirst() }
                                .fixedSize()
                        }
                        Button { store.toggleFavorite(current) } label: {
                            Image(systemName: isFav ? "heart.fill" : "heart")
                                .font(.system(size: 18, weight: .bold))
                                .foregroundStyle(isFav ? ApixColors.gold : .white)
                                .frame(width: 46, height: 46)
                                .background(Color.white.opacity(0.14))
                                .clipShape(Circle())
                        }
                        .apixPlainButton()
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(18)
            }
        .clipShape(RoundedRectangle(cornerRadius: 30))
    }

    /// «تحميل» under the hero card, full width (Android DetailScreen): films open the quality
    /// list, series pick a season then an episode first.
    private var downloadButton: some View {
        Button {
            if isEpisodic { showEpisodePicker = true } else { actions.push(.download(current, nil)) }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "arrow.down.to.line.circle.fill")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(ApixColors.gold)
                Text("تحميل").font(.system(size: 15, weight: .black)).foregroundStyle(.white)
            }
            .frame(maxWidth: .infinity, minHeight: 48)
            .background(Color.white.opacity(0.06))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color(white: 0.29), lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .contentShape(RoundedRectangle(cornerRadius: 20))
        }
        .apixPlainButton()
        .accessibilityLabel("تحميل")
    }

    private var infoBlock: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !current.originalTitle.isEmpty && current.originalTitle != current.title {
                Text(current.originalTitle).font(.system(size: 14, weight: .semibold)).foregroundStyle(ApixColors.gold)
            }
            if !current.overview.isEmpty {
                Text(current.overview)
                    .font(.system(size: 15))
                    .foregroundStyle(Color.white.opacity(0.85))
                    .lineSpacing(4)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var episodesBlock: some View {
        let season = seasons.indices.contains(selectedSeason) ? seasons[selectedSeason] : seasons[0]
        let episodes = reversed ? Array(season.episodes.reversed()) : season.episodes
        return VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("الحلقات").font(.system(size: 21, weight: .black)).foregroundStyle(.white)
                Spacer()
                Button { reversed.toggle() } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.up.arrow.down")
                        Text(reversed ? "من الأحدث" : "من الأقدم").font(.system(size: 13, weight: .bold))
                    }
                    .foregroundStyle(ApixColors.gold)
                    .padding(.horizontal, 12)
                    .frame(height: 38)
                    .background(ApixColors.surface2)
                    .clipShape(Capsule())
                }
                .apixPlainButton()
            }
            .padding(.horizontal, 18)
            if seasons.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(Array(seasons.enumerated()), id: \.offset) { index, value in
                            ApixCategoryPill(text: value.title, selected: index == selectedSeason) { selectedSeason = index }
                        }
                    }
                    .padding(.horizontal, 18)
                }
            }
            LazyVStack(spacing: 10) {
                ForEach(episodes) { episode in
                    episodeRow(episode, season: season)
                }
            }
            .padding(.horizontal, 18)
        }
    }

    private func episodeRow(_ episode: MediaEpisode, season: MediaSeason) -> some View {
        Button {
            guard !episode.isLocked else { return }
            actions.play(MediaPlaybackRequest(item: current, season: episode.seasonNumber, episode: episode))
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    ApixRemoteImage(url: episode.stillURL.isEmpty ? current.backdropURL : episode.stillURL)
                        .frame(width: 128, height: 72)
                        .clipped()
                    Image(systemName: episode.isLocked ? "lock.fill" : "play.fill")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(episode.isLocked ? ApixColors.gray : .black)
                        .frame(width: 34, height: 34)
                        .background(episode.isLocked ? Color.black.opacity(0.6) : ApixColors.gold)
                        .clipShape(Circle())
                }
                .frame(width: 128, height: 72)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 4) {
                    Text("الحلقة \(episode.number)").font(.system(size: 12, weight: .bold)).foregroundStyle(ApixColors.gold)
                    Text(episode.title).font(.system(size: 14, weight: .bold)).foregroundStyle(.white).lineLimit(1)
                    Text(episode.isLocked && !episode.airDate.isEmpty ? "تنزل بتاريخ \(MoviesDates.display(episode.airDate))" : episode.overview)
                        .font(.system(size: 12))
                        .foregroundStyle(ApixColors.gray)
                        .lineLimit(2)
                }
                Spacer(minLength: 0)
            }
            .padding(10)
            .background(ApixColors.surface)
            .clipShape(RoundedRectangle(cornerRadius: 18))
            .contentShape(Rectangle())
            .opacity(episode.isLocked ? 0.6 : 1)
        }
        .apixPlainButton()
    }

    private func playFirst() {
        guard !isUnreleased else { return }
        if isEpisodic {
            let first = seasons.first?.episodes.first(where: { !$0.isLocked })
            actions.play(MediaPlaybackRequest(item: current, season: first?.seasonNumber ?? 1, episode: first))
        } else {
            actions.play(MediaPlaybackRequest(item: current, season: nil, episode: nil))
        }
    }

    private func refreshBlock(_ text: String) -> some View {
        VStack(spacing: 12) {
            ApixEmptyState(text: text)
            ApixActionButton(text: "تحديث", icon: "arrow.clockwise") { Task { await load(force: true) } }
        }
        .frame(maxWidth: .infinity)
    }

    /// «محتوى مشابه» after the details and episodes (Android DetailScreen).
    @ViewBuilder
    private var similarBlock: some View {
        let similar = store.similarItems[item.id] ?? []
        if !similar.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                ApixSectionHeader(title: "محتوى مشابه").padding(.horizontal, 18)
                ApixPosterRail(items: similar) { actions.open($0) }
            }
            .padding(.top, 8)
        }
    }

    private func load(force: Bool = false) async {
        loading = true
        error = nil
        do {
            let result = try await store.details(item, forceRefresh: force)
            detailed = result.0
            seasons = result.1
            if selectedSeason >= seasons.count { selectedSeason = 0 }
        } catch {
            self.error = error.localizedDescription
        }
        loading = false
        await store.loadSimilar(current, key: item.id)
    }
}

// MARK: - Search (SearchScreen.kt)

struct MoviesSearchScreen: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    @State private var query = ""
    @State private var filter: MediaKind?
    @FocusState private var focused: Bool

    var body: some View {
        let results = store.searchResults.filter { filter == nil || $0.kind == filter }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 12) {
                    Button(action: actions.back) {
                        Image(systemName: "arrow.backward")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 44, height: 44)
                            .background(ApixColors.surface2)
                            .clipShape(Circle())
                    }
                    .apixPlainButton()
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass").foregroundStyle(ApixColors.gold)
                        TextField("", text: $query, prompt: Text("ابحث عن فيلم، مسلسل أو أنمي").foregroundColor(ApixColors.gray))
                            .foregroundStyle(.white)
                            .focused($focused)
                            .submitLabel(.search)
                            .onSubmit { Task { await store.search(query) } }
                        if !query.isEmpty {
                            Button { query = ""; store.searchResults = [] } label: {
                                Image(systemName: "xmark.circle.fill").foregroundStyle(ApixColors.gray)
                            }
                        }
                    }
                    .padding(.horizontal, 14)
                    .frame(height: 50)
                    .background(ApixColors.surface2)
                    .clipShape(Capsule())
                }
                .padding(.horizontal, 18)
                .padding(.top, 12)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ApixCategoryPill(text: "الكل", selected: filter == nil) { filter = nil }
                        ApixCategoryPill(text: "أفلام", selected: filter == .movie) { filter = .movie }
                        ApixCategoryPill(text: "مسلسلات", selected: filter == .series) { filter = .series }
                        ApixCategoryPill(text: "أنمي", selected: filter == .anime) { filter = .anime }
                    }
                    .padding(.horizontal, 18)
                }
                if store.searchLoading {
                    ApixLoadingView().frame(height: 300)
                } else if query.trimmingCharacters(in: .whitespaces).count < 2 {
                    ApixEmptyState(text: "اكتب حرفين على الأقل للبحث")
                } else if results.isEmpty {
                    ApixEmptyState(text: "لا توجد نتائج")
                } else {
                    LazyVGrid(columns: posterGrid, spacing: 18) {
                        ForEach(results) { item in ApixPosterCard(item: item) { actions.open(item) } }
                    }
                    .padding(.horizontal, 18)
                }
            }
            .padding(.bottom, 28)
        }
        .onAppear { query = store.searchQuery; focused = query.isEmpty }
        .task(id: query) {
            try? await Task.sleep(nanoseconds: 450_000_000)
            guard !Task.isCancelled else { return }
            await store.search(query)
        }
    }
}

// MARK: - Favorites (FavoritesScreen.kt)

struct MoviesFavoritesScreen: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 22) {
                ApixTopBar(title: "المفضلة", subtitle: "\(store.favorites.count) عنوان", onBack: actions.back)
                if store.favorites.isEmpty {
                    ApixEmptyState(text: "لم تضف أي عنوان إلى المفضلة بعد")
                } else {
                    ForEach(MoviesFavoriteGroup.allCases, id: \.self) { group in
                        let items = store.favorites.filter(group.matches)
                        if !items.isEmpty {
                            VStack(alignment: .leading, spacing: 22) {
                                ApixSectionHeader(title: group.title).padding(.horizontal, 18)
                                ApixPosterRail(items: items) { openItem($0, actions) }
                            }
                        }
                    }
                }
            }
            .padding(.bottom, 28)
        }
        // VIP code favourites come from the server every time the list opens (Android parity).
        .task { await store.syncFavorites() }
        .refreshable { await store.syncFavorites() }
    }
}

// MARK: - Settings (SettingsScreen.kt)

struct MoviesSettingsScreen: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                ApixTopBar(title: "الإعدادات", subtitle: "APiX TV", onBack: actions.back)
                row(icon: "heart.fill", title: "المفضلة", subtitle: "\(store.favorites.count) عنوان محفوظ") { actions.push(.favorites) }
                row(icon: "magnifyingglass", title: "البحث", subtitle: "ابحث في الأفلام والمسلسلات والأنمي") { actions.push(.search) }
                #if !os(tvOS)
                row(icon: "arrow.down.circle.fill", title: "التحميلات", subtitle: "\(OfflineDownloadManager.shared.downloads.count) عنصر يعمل بدون إنترنت") { actions.push(.downloads) }
                #endif
                row(icon: "arrow.clockwise", title: "إعادة تحميل المحتوى", subtitle: "تحديث جميع الأقسام") {
                    Task { await store.load(force: true) }
                }
                row(icon: "house.fill", title: "القائمة الرئيسية", subtitle: "العودة إلى البث المباشر والأقسام", action: actions.exit)
            }
            .padding(.bottom, 28)
        }
    }

    private func row(icon: String, title: String, subtitle: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.black)
                    .frame(width: 46, height: 46)
                    .background(ApixColors.gold)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.system(size: 16, weight: .black)).foregroundStyle(.white)
                    Text(subtitle).font(.system(size: 12)).foregroundStyle(ApixColors.gray)
                }
                Spacer()
                Image(systemName: "chevron.forward").foregroundStyle(ApixColors.gray)
            }
            .padding(14)
            .background(ApixColors.surface)
            .clipShape(RoundedRectangle(cornerRadius: 22))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
        .padding(.horizontal, 18)
    }
}
