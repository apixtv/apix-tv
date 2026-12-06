import SwiftUI
import AVKit
#if !os(tvOS)
import WebKit
#endif

struct RootView: View {
    @EnvironmentObject private var viewModel: AppViewModel
    @StateObject private var mediaCatalog = MediaCatalogViewModel()
    @State private var navigationPath: [Route] = []
    @State private var playerChannel: Channel?
    @State private var showingSearch = false
    @State private var pinPrompt: PinPromptContext?
    @State private var showingCodeEntry = false

    var body: some View {
        Group {
            switch viewModel.launchState {
            case .loading:
                // Branded splash so the launch experience matches Android & Windows.
                SplashView()
            case .gate:
                GateView { code in
                    await viewModel.verifyAccessCode(code)
                }
            case .blocked(let verdict):
                BlockedView(verdict: verdict)
            case .ready:
                NavigationStack(path: $navigationPath) {
                    // Same entry screen as Android (Home.kt): Live / Movies & Series / Settings.
                    HomeHubView(
                        onLive: {
                            viewModel.resetLiveCategory()
                            navigationPath.append(.live)
                        },
                        onMovies: { navigationPath.append(.media) },
                        onSettings: { navigationPath.append(.settings) }
                    )
                    .toolbar(.hidden, for: .navigationBar)
                    .navigationDestination(for: Route.self) { route in
                        switch route {
                        case .live:
                            mainHome(mode: .live)
                                .toolbar(.hidden, for: .navigationBar)
                        case .media:
                            // Full port of the Android movies app (Dashboard / sections / details / favourites / search / settings).
                            MoviesAppView(onExit: { if !navigationPath.isEmpty { navigationPath.removeLast() } })
                                .toolbar(.hidden, for: .navigationBar)
                        case .submenu(let title, let menuID):
                            SubChannelsView(title: title, channels: viewModel.subChannels(for: menuID), onSelectChannel: handleChannelTap)
                        case .settings:
                            SettingsView(telegramURL: viewModel.gateConfig.telegramURL)
                        }
                    }
                    .sheet(isPresented: $showingSearch) {
                        SearchView(query: $viewModel.searchQuery, channels: viewModel.allSearchResults(), onSelectChannel: { ch in
                            showingSearch = false
                            handleChannelTap(ch)
                        })
                    }
                    .fullScreenCover(item: $playerChannel) { channel in
                        let externalURL = channel.playbackURL ?? channel.externalUrl ?? ""
                        if channel.usesWebView && !OkRuStreamResolverIOS.isLiveURL(externalURL) {
                            WebPlayerView(channel: channel)
                        } else {
                            NativePlayerView(channel: channel, packageChannels: viewModel.subChannels(for: channel.sideMenuId ?? ""))
                        }
                    }
                    .sheet(item: $pinPrompt) { ctx in
                        PinPromptView(
                            title: ctx.title,
                            expected: ctx.expectedPin,
                            onSuccess: {
                                pinPrompt = nil
                                ctx.onUnlock()
                            },
                            onCancel: { pinPrompt = nil }
                        )
                    }
                }
            }
        }
        .overlay {
            // Update from the admin panel: forced updates block the whole app.
            if let update = viewModel.iosUpdate, update.mustForce || !viewModel.iosUpdateDismissed {
                IosUpdateView(update: update) { viewModel.iosUpdateDismissed = true }
            }
        }
        .task { await viewModel.bootstrap() }
        .environmentObject(mediaCatalog)
    }

    private func mainHome(mode: MainHomeMode) -> some View {
        MainHomeView(
            categories: viewModel.categories,
            selectedCategoryID: viewModel.selectedCategoryID,
            channels: viewModel.channelsForSelectedCategory(),
            showSettingsSection: viewModel.appSettings.showSettingsSection,
            onSelectCategory: { viewModel.selectCategory($0) },
            onSelectChannel: handleChannelTap,
            onOpenSearch: { showingSearch = true },
            onOpenSettings: { navigationPath.append(.settings) },
            onExit: { if !navigationPath.isEmpty { navigationPath.removeLast() } },
            mode: mode
        )
    }

    private func handleChannelTap(_ channel: Channel) {
        // PIN protection on the channel itself
        if let pin = channel.pinCode, !pin.isEmpty {
            pinPrompt = PinPromptContext(title: channel.name, expectedPin: pin) { [channel] in
                openChannel(channel)
            }
            return
        }
        openChannel(channel)
    }

    private func openChannel(_ channel: Channel) {
        // iOS-specific action type wins over the generic actionType.
        let action = (channel.iosActionType?.lowercased()).flatMap { $0.isEmpty ? nil : $0 }
            ?? channel.actionType
            ?? "direct_play"

        switch action {
        case "external", "external_link":
            let target = channel.externalUrl ?? channel.playbackURL
            if let value = target, let url = URL(string: value) {
                UIApplication.shared.open(url)
            }
        case "open_submenu":
            if let menuID = channel.sideMenuId {
                openSubmenu(title: channel.name, menuID: menuID)
            }
        default:    // direct_play / native / webview — picks player via Channel.usesWebView
            playerChannel = channel
        }
    }

    private func openSubmenu(title: String, menuID: String) {
        if let pin = viewModel.sideMenuPin(menuID),
           !pin.isEmpty,
           !viewModel.isMenuUnlocked(menuID) {
            pinPrompt = PinPromptContext(title: title, expectedPin: pin) { [menuID, title] in
                viewModel.unlockMenu(menuID)
                navigationPath.append(.submenu(title: title, menuID: menuID))
            }
            return
        }
        navigationPath.append(.submenu(title: title, menuID: menuID))
    }
}

enum Route: Hashable {
    case submenu(title: String, menuID: String)
    case settings
    case live
    case media
}

struct PinPromptContext: Identifiable {
    let id = UUID()
    let title: String
    let expectedPin: String
    let onUnlock: () -> Void
}

struct PinPromptView: View {
    let title: String
    let expected: String
    let onSuccess: () -> Void
    let onCancel: () -> Void
    @State private var entry = ""
    @State private var error: String?

    var body: some View {
        VStack(spacing: 16) {
            Text("هذه القناة محمية برمز")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(.white)
            Text(title)
                .font(.system(size: 22, weight: .heavy))
                .foregroundStyle(AppTheme.gold)
                .multilineTextAlignment(.center)
            SecureField("أدخل الرمز", text: $entry)
                .keyboardType(.numberPad)
                .multilineTextAlignment(.center)
                .padding(14)
                .background(AppTheme.surface)
                .foregroundStyle(.white)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .padding(.horizontal, 20)
            if let error {
                Text(error).foregroundStyle(.red).font(.caption)
            }
            HStack(spacing: 12) {
                Button("إلغاء", action: onCancel)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(AppTheme.card)
                    .foregroundStyle(.white)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                Button("فتح") {
                    if entry == expected {
                        onSuccess()
                    } else {
                        error = "رمز غير صحيح"
                        entry = ""
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(AppTheme.gold)
                .foregroundStyle(.black)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            .padding(.horizontal, 20)
        }
        .padding(.vertical, 28)
        .background(AppTheme.background.ignoresSafeArea())
        .presentationDetents([.medium])
    }
}

private enum HomeSection: String, CaseIterable, Hashable {
    case live, movies, series, anime

    var title: String {
        switch self {
        case .live: return "البث المباشر"
        case .movies: return "الأفلام"
        case .series: return "المسلسلات"
        case .anime: return "الأنمي"
        }
    }

    var icon: String {
        switch self {
        case .live: return "dot.radiowaves.left.and.right"
        case .movies: return "film"
        case .series: return "tv"
        case .anime: return "sparkles.tv"
        }
    }

    var mediaKind: MediaKind? {
        switch self {
        case .live: return nil
        case .movies: return .movie
        case .series: return .series
        case .anime: return .anime
        }
    }
}

enum MainHomeMode: Hashable { case live, media }

struct MainHomeView: View {
    let categories: [CategorySection]
    let selectedCategoryID: String?
    let channels: [Channel]
    let showSettingsSection: Bool
    let onSelectCategory: (String) -> Void
    let onSelectChannel: (Channel) -> Void
    let onOpenSearch: () -> Void
    let onOpenSettings: () -> Void
    /// Back to the home hub (house button, top right).
    var onExit: () -> Void = {}
    /// Which part of the app this screen shows, opened from the Android-style home hub.
    var mode: MainHomeMode = .live

    @Environment(\.horizontalSizeClass) private var hSize
    @EnvironmentObject private var mediaCatalog: MediaCatalogViewModel
    @State private var selectedSection: HomeSection = .live

    private var visibleSections: [HomeSection] {
        switch mode {
        case .live: return [.live]
        case .media: return [.movies, .series, .anime]
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            if visibleSections.count > 1 { homeSectionPicker }
            Group {
                switch selectedSection {
                case .live:
                    // Portrait (iPhone and iPad) = phone layout with the bottom bar;
                    // landscape = the screens layout with the sections rail on the right.
                    GeometryReader { geo in
                        if geo.size.width > geo.size.height {
                            iPadLayout(isLandscape: true)
                        } else {
                            phoneLayout
                        }
                    }
                case .movies:
                    MediaCatalogScreen(kind: .movie)
                case .series:
                    MediaCatalogScreen(kind: .series)
                case .anime:
                    MediaCatalogScreen(kind: .anime)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(AppTheme.background.ignoresSafeArea())
        .onAppear {
            if !visibleSections.contains(selectedSection), let first = visibleSections.first {
                selectedSection = first
            }
        }
    }

    private var homeSectionPicker: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(visibleSections, id: \.self) { section in
                    let selected = selectedSection == section
                    Button {
                        withAnimation(.easeInOut(duration: 0.18)) { selectedSection = section }
                    } label: {
                        Label(section.title, systemImage: section.icon)
                            .font(.system(size: 13, weight: .bold))
                            .foregroundStyle(selected ? .black : .white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(selected ? AppTheme.gold : AppTheme.card)
                            .clipShape(Capsule())
                    }
                    .apixPlainButton()
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
        }
        .background(AppTheme.surface)
    }

    // ── iPad / Landscape layout (مطابق للأندرويد Landscape) ──────────
    private func iPadLayout(isLandscape: Bool) -> some View {
        HStack(spacing: 0) {
            // Content first and the category rail LAST, in a fixed left-to-right order, so the
            // Live sidebar sits on the RIGHT like the Android landscape/TV layout.
            // المحتوى الرئيسي
            VStack(spacing: 0) {
                HStack {
                    if let name = categories.first(where: { $0.id == selectedCategoryID })?.name {
                        Text(name.uppercased())
                            .font(.system(size: 20, weight: .heavy))
                            .foregroundStyle(.white)
                    }
                    Spacer()
                    Button(action: onOpenSearch) {
                        Image(systemName: "magnifyingglass")
                            .foregroundStyle(.white)
                            .font(.system(size: 20, weight: .bold))
                    }
                    .apixPlainButton()
                    LiveHomeButton(action: onExit)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 14)

                ScrollView {
                    // Adaptive columns: 3 in iPad portrait, 4-5 in landscape, never squeezed.
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 170, maximum: 240), spacing: 12)], spacing: 12) {
                        ForEach(channels) { ch in
                            ChannelCardView(channel: ch, onTap: { onSelectChannel(ch) })
                        }
                    }
                    .padding(16)
                }
            }
            .background(AppTheme.background)
            // Android LandscapeLayout right sidebar: 220pt, #111111, gold bar + APiX logo,
            // SidebarCategoryItem rows (icon + bold uppercase name, gold fill when selected).
            VStack(alignment: .center, spacing: 0) {
                if isLandscape {
                    // Landscape only: APi + gold X with a thin golden light arc (same 72pt block).
                    LandscapeSidebarLogo()
                } else {
                    RoundedRectangle(cornerRadius: 2)
                        .fill(AppTheme.gold)
                        .frame(width: 4, height: 40)
                    Spacer().frame(height: 4)
                    HStack(spacing: 0) {
                        Text("AP").foregroundStyle(.white)
                        Text("i").foregroundStyle(AppTheme.gold)
                        Text("X").foregroundStyle(.white)
                    }
                    .font(.system(size: 24, weight: .black))
                    .environment(\.layoutDirection, .leftToRight)
                }
                Spacer().frame(height: 24)
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 6) {
                        ForEach(categories) { cat in
                            LiveSidebarCategoryItem(title: cat.name, isSelected: cat.id == selectedCategoryID) {
                                onSelectCategory(cat.id)
                            }
                        }
                        if showSettingsSection {
                            LiveSidebarCategoryItem(title: "الإعدادات", isSelected: false, action: onOpenSettings)
                        }
                    }
                }
            }
            .padding(.vertical, 16)
            .padding(.horizontal, 12)
            .frame(width: 220)
            .frame(maxHeight: .infinity)
            .background(Color(red: 0x11 / 255.0, green: 0x11 / 255.0, blue: 0x11 / 255.0).ignoresSafeArea())
            // Arabic category names read right-to-left inside the rail.
            .environment(\.layoutDirection, .rightToLeft)

        }
        .environment(\.layoutDirection, .leftToRight)
        .background(AppTheme.background.ignoresSafeArea())
    }

    private func iPadCatRow(_ cat: CategorySection) -> some View {
        let isSelected = cat.id == selectedCategoryID
        return Button { onSelectCategory(cat.id) } label: {
            HStack {
                if isSelected {
                    Rectangle()
                        .fill(AppTheme.gold)
                        .frame(width: 3, height: 20)
                        .clipShape(RoundedRectangle(cornerRadius: 2))
                }
                Text(cat.name)
                    .font(.system(size: 14, weight: isSelected ? .bold : .regular))
                    .foregroundStyle(isSelected ? AppTheme.gold : .white)
                Spacer()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(isSelected ? AppTheme.gold.opacity(0.12) : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: 8))
        }
        .apixPlainButton()
    }

    private func gridColumns(hSize: UserInterfaceSizeClass?) -> [GridItem] {
        let count = hSize == .regular ? 4 : 2
        return Array(repeating: GridItem(.flexible(), spacing: 10), count: count)
    }

    // ── iPhone layout (نفس التصميم الحالي) ──────────────────────────
    private var phoneLayout: some View {
        VStack(spacing: 0) {
            HStack {
                Text("APiX TV")
                    .font(.system(size: 28, weight: .heavy))
                    .foregroundStyle(.white)
                Spacer()
                Button(action: onOpenSearch) {
                    Image(systemName: "magnifyingglass")
                        .foregroundStyle(.white)
                        .font(.system(size: 20, weight: .bold))
                }
                .apixPlainButton()
                LiveHomeButton(action: onExit)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            // Fixed direction so the home button always sits top-right, whatever the device language.
            .environment(\.layoutDirection, .leftToRight)

            if let title = categories.first(where: { $0.id == selectedCategoryID })?.name {
                HStack {
                    Text(title.uppercased())
                        .font(.system(size: 22, weight: .heavy))
                        .foregroundStyle(.white)
                    Spacer()
                }
                .padding(.horizontal, 16)
            }

            ScrollView {
                LazyVGrid(columns: gridColumns(hSize: hSize), spacing: 10) {
                    ForEach(channels) { channel in
                        ChannelCardView(channel: channel, onTap: { onSelectChannel(channel) })
                    }
                }
                .padding(12)
            }

            // Android MainScreen bottom navigation: equal-width items, 22pt icon over a 10pt
            // label, gold when selected and #888888 otherwise, on #111111.
            HStack(spacing: 0) {
                ForEach(categories) { category in
                    LiveBottomCategoryItem(title: category.name, isSelected: category.id == selectedCategoryID) {
                        onSelectCategory(category.id)
                    }
                }
                if showSettingsSection {
                    LiveBottomCategoryItem(title: "الإعدادات", isSelected: false, action: onOpenSettings)
                }
            }
            .padding(.vertical, 4)
            .background(Color(red: 0x11 / 255.0, green: 0x11 / 255.0, blue: 0x11 / 255.0).ignoresSafeArea(edges: .bottom))
        }
        .background(AppTheme.background.ignoresSafeArea())
    }
}

/// Top-right button that leaves Live and returns to the home hub.
struct LiveHomeButton: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: "house.fill")
                .font(.system(size: 16, weight: .bold))
                .foregroundStyle(.black)
                .frame(width: 40, height: 40)
                .background(AppTheme.gold)
                .clipShape(Circle())
        }
        .apixPlainButton()
        .padding(.leading, 12)
        .accessibilityLabel("الواجهة الرئيسية")
    }
}

/// Android CategoryItems.getCategoryIcon, mapped to SF Symbols.
func liveCategoryIcon(_ name: String) -> String {
    let lower = name.lowercased()
    if lower.contains("sport") || lower.contains("رياض") { return "sportscourt.fill" }
    if lower.contains("movie") || lower.contains("film") || lower.contains("أفلام") { return "film.fill" }
    if lower.contains("net") || lower.contains("شبك") { return "globe" }
    if lower.contains("relig") || lower.contains("دين") || lower.contains("إسلام") { return "moon.stars.fill" }
    if lower.contains("setting") || lower.contains("إعدادات") { return "gearshape.fill" }
    return "play.tv.fill"
}

/// Android BottomNavCategoryItem.
struct LiveBottomCategoryItem: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: liveCategoryIcon(title))
                    .font(.system(size: 19))
                    .frame(width: 22, height: 22)
                Text(title)
                    .font(.system(size: 10, weight: isSelected ? .bold : .regular))
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .foregroundStyle(isSelected ? AppTheme.gold : Color(red: 0x88 / 255.0, green: 0x88 / 255.0, blue: 0x88 / 255.0))
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
            .contentShape(Rectangle())
            .animation(.easeInOut(duration: 0.2), value: isSelected)
        }
        .apixPlainButton()
    }
}

/// Android SidebarCategoryItem.
struct LiveSidebarCategoryItem: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: liveCategoryIcon(title))
                    .font(.system(size: 19))
                    .frame(width: 22, height: 22)
                Text(title.uppercased())
                    .font(.system(size: 14, weight: .bold))
                    .lineLimit(1)
                    .truncationMode(.tail)
                Spacer(minLength: 0)
            }
            .foregroundStyle(isSelected ? Color.black : Color(red: 0xCC / 255.0, green: 0xCC / 255.0, blue: 0xCC / 255.0))
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity)
            .background(isSelected ? AppTheme.gold : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .contentShape(Rectangle())
            .animation(.easeInOut(duration: 0.2), value: isSelected)
        }
        .apixPlainButton()
    }
}

struct CategoryChip: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(isSelected ? .black : .white)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(isSelected ? AppTheme.gold : AppTheme.card)
                .clipShape(Capsule())
        }
    }
}

struct ChannelCardView: View {
    let channel: Channel
    let onTap: () -> Void

    // Android ChannelCard.kt: 16:9, 12pt corners, #333333 1pt border, #1A1A1A fill,
    // cropped logo, bottom gradient with 13pt bold name.
    var body: some View {
        Button(action: onTap) {
            Color(red: 0.10, green: 0.10, blue: 0.10)
                .aspectRatio(16.0 / 9.0, contentMode: .fit)
                .frame(maxWidth: .infinity)
                .overlay(
                    AsyncImage(url: URL(string: channel.imageUrl ?? "")) { image in
                        image.resizable().scaledToFill()
                    } placeholder: { Color.clear }
                    .allowsHitTesting(false)
                )
                .overlay(alignment: .bottom) {
                    Text(channel.name)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                        .truncationMode(.tail)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(LinearGradient(colors: [.clear, .black.opacity(0.85)], startPoint: .top, endPoint: .bottom))
                }
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(red: 0.2, green: 0.2, blue: 0.2), lineWidth: 1))
                .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .apixPlainButton()
    }
}

struct SubChannelsView: View {
    let title: String
    let channels: [Channel]
    let onSelectChannel: (Channel) -> Void

    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                ForEach(channels) { channel in
                    ChannelCardView(channel: channel, onTap: { onSelectChannel(channel) })
                }
            }
            .padding(12)
        }
        .navigationTitle(title)
        .apixInlineNavigationTitle()
        .background(AppTheme.background.ignoresSafeArea())
    }
}

struct SearchView: View {
    @Binding var query: String
    let channels: [Channel]
    let onSelectChannel: (Channel) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                TextField("ابحث عن قناة...", text: $query)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(14)
                    .background(AppTheme.surface)
                    .foregroundStyle(.white)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal, 16)
                    .padding(.top, 16)

                ScrollView {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                        ForEach(channels) { channel in
                            ChannelCardView(channel: channel) {
                                dismiss()
                                onSelectChannel(channel)
                            }
                        }
                    }
                    .padding(12)
                }
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("إغلاق") { dismiss() }
                        .foregroundStyle(AppTheme.gold)
                }
            }
            .background(AppTheme.background.ignoresSafeArea())
        }
    }
}

struct SettingsView: View {
    let telegramURL: String

    var body: some View {
        VStack(spacing: 16) {
            SettingsRow(title: "Telegram Channel", url: telegramURL)
            SettingsRow(title: "Contact Support", url: telegramURL)
            Spacer()
        }
        .padding(20)
        .background(AppTheme.background.ignoresSafeArea())
        .navigationTitle("SETTINGS")
        .apixInlineNavigationTitle()
    }
}

struct SettingsRow: View {
    let title: String
    let url: String

    var body: some View {
        Button {
            if let link = URL(string: url) { UIApplication.shared.open(link) }
        } label: {
            HStack {
                Text(title)
                    .foregroundStyle(.white)
                Spacer()
                Image(systemName: "chevron.forward")
                    .foregroundStyle(AppTheme.gold)
            }
            .padding(16)
            .background(AppTheme.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .apixPlainButton()
    }
}

struct GateView: View {
    /// Returns nil on success, otherwise the message to show (same flow as Android GateActivity).
    let onSubmitCode: (String) async -> String?
    /// Set when shown as a sheet from the hub (adds a close button).
    var onClose: (() -> Void)? = nil
    @EnvironmentObject private var viewModel: AppViewModel
    @State private var origin = ""
    @State private var name = ""
    @State private var link = ""
    @State private var userAgent = ""
    @State private var referer = ""
    @State private var clearKey = ""
    @State private var errorMessage: String?
    @State private var verifying = false
    @State private var previewChannel: Channel?

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                Text(viewModel.gateConfig.title.isEmpty ? "تشغيل يدوي" : viewModel.gateConfig.title)
                    .font(.system(size: 28, weight: .bold))
                    .foregroundStyle(Color(red: 1, green: 0.84, blue: 0))
                    .padding(.top, 16)
                Text(viewModel.gateConfig.subtitle.isEmpty ? "أدخل بيانات البث أو كود الدخول" : viewModel.gateConfig.subtitle)
                    .font(.system(size: 16))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .padding(.top, 8)
                    .padding(.bottom, 24)

                VStack(spacing: 6) {
                    GateField(title: "اسم القناة", text: $name)
                    GateField(title: "رابط القناة", text: $link, keyboard: .URL)
                    GateField(title: "يوزر ايجنت", text: $userAgent)
                    GateField(title: "ريفرر", text: $referer, keyboard: .URL)
                    GateField(title: "Origin", text: $origin, keyboard: .URL)
                    GateField(title: "ClearKey", text: $clearKey)
                }

                HStack(spacing: 8) {
                    Button { Task { await handlePrimaryAction() } } label: {
                        Group {
                            if verifying { ProgressView().tint(.black) }
                            else { Text("تشغيل").font(.system(size: 16, weight: .bold)) }
                        }
                        .foregroundStyle(.black)
                        .frame(maxWidth: .infinity, minHeight: 56)
                        .background(Color(red: 1, green: 0.84, blue: 0))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(.white, lineWidth: 2))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .disabled(verifying)
                    .layoutPriority(2)

                    Button {
                        if let url = URL(string: viewModel.gateConfig.telegramURL) { UIApplication.shared.open(url) }
                    } label: {
                        Text("تلجرام")
                            .font(.system(size: 16))
                            .foregroundStyle(Color(red: 1, green: 0.84, blue: 0))
                            .frame(maxWidth: .infinity, minHeight: 56)
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(red: 1, green: 0.84, blue: 0), lineWidth: 2))
                    }
                    .frame(maxWidth: 140)
                }
                .padding(.top, 20)

                if let errorMessage {
                    Text(errorMessage)
                        .font(.system(size: 14))
                        .foregroundStyle(Color(red: 1, green: 0.32, blue: 0.32))
                        .multilineTextAlignment(.center)
                        .padding(.top, 14)
                }
            }
            .padding(24)
            .frame(maxWidth: 560)
            .frame(maxWidth: .infinity)
        }
        .background(Color.black.ignoresSafeArea())
        .overlay(alignment: .topLeading) {
            if let onClose {
                Button(action: onClose) {
                    Image(systemName: "xmark")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 40, height: 40)
                        .background(Circle().fill(Color.white.opacity(0.12)))
                }
                .apixPlainButton()
                .padding(16)
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
        .fullScreenCover(item: $previewChannel) { channel in
            let externalURL = channel.playbackURL ?? channel.externalUrl ?? ""
            if channel.usesWebView && !OkRuStreamResolverIOS.isLiveURL(externalURL) {
                WebPlayerView(channel: channel)
            } else {
                NativePlayerView(channel: channel)
            }
        }
    }

    /// Android rule: no URL scheme, no dots or slashes and at most 16 characters -> access code.
    private static func isLikelyCode(_ value: String) -> Bool {
        let lower = value.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") { return false }
        return value.count <= 16 && !value.contains(".") && !value.contains("/")
    }

    private func handlePrimaryAction() async {
        let input = link.trimmingCharacters(in: .whitespacesAndNewlines)
        let nameValue = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let code: String? = (!input.isEmpty && Self.isLikelyCode(input)) ? input
            : (input.isEmpty && !nameValue.isEmpty && Self.isLikelyCode(nameValue)) ? nameValue : nil
        if let code {
            verifying = true
            errorMessage = nil
            let failure = await onSubmitCode(code)
            verifying = false
            errorMessage = failure
            return
        }
        guard !input.isEmpty else {
            errorMessage = "أدخل رابط أو كود الدخول"
            return
        }
        guard let url = URL(string: input), let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == "https", url.host != nil else {
            errorMessage = "أدخل رابط فيديو يبدأ بـ http:// أو https:// أو كود تفعيل صحيح"
            return
        }
        errorMessage = nil
        let drm: DRMConfig?
        if clearKey.contains(":") {
            let parts = clearKey.split(separator: ":", maxSplits: 1).map(String.init)
            drm = DRMConfig(clearKeyId: parts.first, clearKeyKey: parts.count > 1 ? parts[1] : nil, clearKeyCombined: clearKey, clearKeyUrl: nil, clearKeyMode: "combined")
        } else {
            drm = nil
        }
        previewChannel = Channel(
            id: UUID().uuidString,
            name: nameValue.isEmpty ? "بث يدوي" : nameValue,
            imageUrl: nil,
            sortOrder: 0,
            actionType: "direct_play",
            hidden: false,
            sideMenuId: nil,
            externalUrl: nil,
            preferredPlayer: nil,
            iosActionType: input.lowercased().contains(".mpd") ? "webview" : "native",
            webStream: StreamConfig(url: input, userAgent: userAgent.nilIfEmpty, referrer: referer.nilIfEmpty, cookies: nil, origin: origin.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty, drm: drm),
            androidStream: nil,
            iosStream: nil,
            androidActionType: nil,
            categoryId: nil,
            pinCode: nil,
            offlineCacheEnabled: false,
            cacheVersion: nil,
            forcedAspectRatio: nil,
            lockAspectRatio: nil
        )
    }
}

/// Android Material "OutlinedBox" field: gold stroke, #1A1A1A fill, hint inside.
struct GateField: View {
    let title: String
    @Binding var text: String
    var keyboard: UIKeyboardType = .default

    var body: some View {
        TextField("", text: $text, prompt: Text(title).foregroundColor(Color(white: 0.8)))
            .keyboardType(keyboard)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .foregroundStyle(.white)
            .padding(.horizontal, 14)
            .frame(minHeight: 56)
            .background(Color(red: 0.10, green: 0.10, blue: 0.10))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Color(red: 1, green: 0.84, blue: 0), lineWidth: 2))
            .clipShape(RoundedRectangle(cornerRadius: 4))
            .padding(.top, 6)
    }
}

struct BlockedView: View {
    let verdict: BanVerdict

    var body: some View {
        VStack(spacing: 16) {
            Spacer()
            Text(verdict.message ?? "تم حظر هذا الجهاز")
                .font(.system(size: 24, weight: .heavy))
                .foregroundStyle(.white)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
            Text(KeychainDeviceID.get())
                .font(.system(size: 14, weight: .bold, design: .monospaced))
                .foregroundStyle(AppTheme.gold)
                .padding(12)
                .background(AppTheme.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            Button("نسخ ID الحظر") {
                ApixPlatform.copyToClipboard(KeychainDeviceID.get())
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .background(AppTheme.gold)
            .clipShape(RoundedRectangle(cornerRadius: 14))
            if let link = verdict.telegram_url, let url = URL(string: link) {
                Button("الدعم") { UIApplication.shared.open(url) }
                    .foregroundStyle(AppTheme.gold)
            }
            Spacer()
        }
        .background(AppTheme.background.ignoresSafeArea())
    }
}

struct WebPlayerView: View {
    let channel: Channel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .topTrailing) {
            #if os(tvOS)
            VStack(spacing: 14) {
                Image(systemName: "tv.slash").font(.system(size: 44)).foregroundStyle(AppTheme.gold)
                Text("هذا المصدر يعمل عبر متصفح ويب غير متاح على Apple TV.")
                    .foregroundStyle(.white).multilineTextAlignment(.center)
                Text("جرّب سيرفراً آخر أو شاهده على iPhone أو iPad أو Mac.")
                    .foregroundStyle(AppTheme.muted).multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            #else
            PlayerWebView(channel: channel)
                .ignoresSafeArea()
            #endif
            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.white)
                    .padding(12)
                    .background(Circle().fill(Color.black.opacity(0.55)))
                    .overlay(Circle().stroke(AppTheme.gold.opacity(0.6), lineWidth: 1))
                    .padding(16)
            }
        }
        .background(.black)
        .apixStatusBarHidden()
    }
}

#if !os(tvOS)
struct PlayerWebView: UIViewRepresentable {
    let channel: Channel

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = .black
        webView.scrollView.isScrollEnabled = false
        webView.scrollView.backgroundColor = .black
        let headers = channel.effectiveHeaders
        if let ua = headers["User-Agent"], !ua.isEmpty {
            webView.customUserAgent = ua
        }
        let baseURLString = headers["Referer"]
            ?? channel.iosStream?.referrer
            ?? channel.webStream?.referrer
            ?? "https://apix.tv/"
        webView.loadHTMLString(html, baseURL: URL(string: baseURLString))
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    private var html: String {
        let url = channel.playbackURL ?? ""
        let isMpd = url.lowercased().contains(".mpd")
        let drmCombined: String = channel.clearKeyCombined ?? ""
        let backup: String = channel.backupURL?.absoluteString ?? ""
        let subtitle: String = channel.subtitleURL?.absoluteString ?? ""
        let payload: [String: Any] = [
            "url": url,
            "ck": drmCombined,
            "isMpd": isMpd,
            "backup": backup,
            "subtitle": subtitle
        ]
        let data = try? JSONSerialization.data(withJSONObject: payload)
        let json = String(data: data ?? Data("{}".utf8), encoding: .utf8) ?? "{}"
        return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" />
          <style>
            html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
            video{width:100%;height:100%;object-fit:contain;background:#000;pointer-events:none;outline:none}
            video::-webkit-media-controls,
            video::-webkit-media-controls-start-playback-button,
            video::-webkit-media-controls-overlay-play-button,
            video::-webkit-media-controls-panel{display:none !important;-webkit-appearance:none !important;opacity:0 !important}
            #cover{position:fixed;inset:0;background:#000;z-index:9999;transition:opacity .25s ease}
            #cover.hidden{opacity:0;pointer-events:none}
          </style>
          <script src="https://cdn.jsdelivr.net/npm/shaka-player@4.9.9/dist/shaka-player.compiled.min.js"></script>
          <script src="https://cdn.dashjs.org/latest/dash.all.min.js"></script>
        </head>
        <body>
          <div id="cover"></div>
          <video id="video" autoplay playsinline muted preload="auto" disablepictureinpicture controlslist="nodownload nofullscreen"></video>
          <script>
            const config = \(json);
            const video = document.getElementById('video');
            const cover = document.getElementById('cover');
            video.addEventListener('playing', () => { video.muted = false; cover.classList.add('hidden'); }, { once: true });
            let usedBackup = false;

            function attachSubtitle() {
              if (!config.subtitle) return;
              const t = document.createElement('track');
              t.kind = 'subtitles';
              t.label = 'Default';
              t.srclang = 'ar';
              t.default = true;
              t.src = config.subtitle;
              video.appendChild(t);
            }

            function hexToB64Url(hex){let s='';for(let i=0;i<hex.length;i+=2){s+=String.fromCharCode(parseInt(hex.substr(i,2),16));}return btoa(s).replace(/\\+/g,'-').replace(/\\//g,'_').replace(/=/g,'');}

            async function startShaka(srcUrl){
              shaka.polyfill.installAll();
              const player = new shaka.Player(video);
              const drm = { clearKeys: {} };
              if (config.ck && config.ck.includes(':')) {
                const parts = config.ck.split(':');
                const kid = parts[0].replace(/[^a-fA-F0-9]/g,'');
                const key = parts[1].replace(/[^a-fA-F0-9]/g,'');
                drm.clearKeys[kid] = key;
              }
              player.configure({ drm });
              await player.load(srcUrl);
              video.play();
            }

            function startDash(srcUrl){
              const player = dashjs.MediaPlayer().create();
              if (config.ck && config.ck.includes(':')) {
                const parts = config.ck.split(':');
                const kid = parts[0].replace(/[^a-fA-F0-9]/g,'');
                const key = parts[1].replace(/[^a-fA-F0-9]/g,'');
                if (kid && key) {
                  let ck = {};
                  ck[hexToB64Url(kid)] = hexToB64Url(key);
                  player.setProtectionData({ 'org.w3.clearkey': { clearkeys: ck } });
                }
              }
              player.updateSettings({ streaming: { retryAttempts: { MPD: 5, MediaSegment: 5 } } });
              player.initialize(video, srcUrl, true);
            }

            async function start(srcUrl){
              try {
                if (config.isMpd) { startDash(srcUrl); }
                else { await startShaka(srcUrl); }
              } catch(e) {
                if (!usedBackup && config.backup) {
                  usedBackup = true;
                  return start(config.backup);
                }
                document.body.innerHTML += '<div style="position:fixed;bottom:20px;left:20px;color:#fff;background:rgba(0,0,0,.7);padding:10px;border-radius:8px;font-family:sans-serif">فشل التشغيل: '+(e.message||e)+'</div>';
              }
            }
            attachSubtitle();
            start(config.url);
          </script>
        </body>
        </html>
        """
    }
}
#endif

extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}


/// Update published for iOS from the admin panel. Forced: covers the app with no way out
/// except updating. Optional: can be dismissed for this session.
struct IosUpdateView: View {
    let update: IosUpdateConfig
    let onLater: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(update.mustForce ? 1 : 0.75).ignoresSafeArea()
            VStack(spacing: 16) {
                Image(systemName: "arrow.down.circle.fill")
                    .font(.system(size: 56))
                    .foregroundStyle(AppTheme.gold)
                Text(update.mustForce ? "تحديث إجباري" : "تحديث جديد متوفر")
                    .font(.system(size: 22, weight: .bold))
                    .foregroundStyle(.white)
                if !update.versionName.isEmpty {
                    Text("الإصدار \(update.versionName) • المثبت \(IosUpdateConfig.installedVersion)")
                        .font(.system(size: 13))
                        .foregroundStyle(AppTheme.muted)
                }
                Text(update.message.isEmpty ? "يرجى تحديث التطبيق للاستمرار." : update.message)
                    .font(.system(size: 15))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                if let url = URL(string: update.downloadUrl), !update.downloadUrl.isEmpty {
                    Button { UIApplication.shared.open(url) } label: {
                        Text("تحديث الآن")
                            .font(.system(size: 16, weight: .bold))
                            .foregroundStyle(.black)
                            .frame(maxWidth: .infinity, minHeight: 50)
                            .background(AppTheme.gold)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .apixPlainButton()
                }
                if !update.mustForce {
                    Button(action: onLater) {
                        Text("لاحقاً")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AppTheme.muted)
                            .frame(maxWidth: .infinity, minHeight: 44)
                    }
                    .apixPlainButton()
                }
            }
            .padding(24)
            .frame(maxWidth: 420)
            .background(RoundedRectangle(cornerRadius: 20).fill(Color(red: 0.08, green: 0.08, blue: 0.08)))
            .padding(24)
        }
        .environment(\.layoutDirection, .rightToLeft)
    }
}


/// Landscape sidebar header: "APi" white + "X" gold over a thin golden light arc.
/// Fills the same height as the old gold bar + wordmark so the category rail does not move.
struct LandscapeSidebarLogo: View {
    var body: some View {
        VStack(spacing: 2) {
            HStack(spacing: 0) {
                Text("APi").foregroundStyle(.white)
                Text("X").foregroundStyle(AppTheme.gold)
            }
            .font(.system(size: 30, weight: .heavy))
            .kerning(0.5)
            .lineLimit(1)
            .environment(\.layoutDirection, .leftToRight)
            ZStack {
                LandscapeLogoArc()
                    .stroke(LinearGradient(stops: [
                        .init(color: .clear, location: 0),
                        .init(color: AppTheme.gold.opacity(0.28), location: 0.5),
                        .init(color: .clear, location: 1),
                    ], startPoint: .leading, endPoint: .trailing),
                    style: StrokeStyle(lineWidth: 5, lineCap: .round))
                LandscapeLogoArc()
                    .stroke(LinearGradient(stops: [
                        .init(color: .clear, location: 0),
                        .init(color: AppTheme.gold.opacity(0.55), location: 0.25),
                        .init(color: AppTheme.gold, location: 0.5),
                        .init(color: AppTheme.gold.opacity(0.55), location: 0.75),
                        .init(color: .clear, location: 1),
                    ], startPoint: .leading, endPoint: .trailing),
                    style: StrokeStyle(lineWidth: 1.6, lineCap: .round))
            }
            .frame(height: 14)
            .padding(.horizontal, 16)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 72)
    }
}

private struct LandscapeLogoArc: Shape {
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: rect.minX, y: rect.minY + rect.height * 0.85))
        p.addQuadCurve(to: CGPoint(x: rect.maxX, y: rect.minY + rect.height * 0.85),
                       control: CGPoint(x: rect.midX, y: rect.minY - rect.height * 0.35))
        return p
    }
}
