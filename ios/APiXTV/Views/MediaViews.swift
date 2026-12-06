import SwiftUI
import AVKit

struct MediaCatalogScreen: View {
    let kind: MediaKind
    @EnvironmentObject private var catalog: MediaCatalogViewModel
    @State private var query = ""
    @State private var selectedItem: MediaItem?
    @State private var searchTask: Task<Void, Never>?

    private var searchResults: [MediaItem] {
        catalog.searchResults.filter { $0.kind == kind }
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(kind.title)
                    .font(.system(size: 23, weight: .heavy))
                    .foregroundStyle(.white)
                Spacer()
                if catalog.loadingKinds.contains(kind) {
                    ProgressView().tint(AppTheme.gold)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 14)

            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass")
                    .foregroundStyle(AppTheme.muted)
                TextField("ابحث عن \(kind.title)...", text: $query)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .foregroundStyle(.white)
                    .onChange(of: query) { value in
                        searchTask?.cancel()
                        let cleaned = value.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard cleaned.count >= 2 else {
                            catalog.searchResults = []
                            return
                        }
                        searchTask = Task {
                            try? await Task.sleep(nanoseconds: 350_000_000)
                            guard !Task.isCancelled else { return }
                            await catalog.search(cleaned, kind: kind)
                        }
                    }
                if !query.isEmpty {
                    Button { query = ""; catalog.searchResults = [] } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(AppTheme.muted)
                    }
                }
            }
            .padding(13)
            .background(AppTheme.surface)
            .clipShape(RoundedRectangle(cornerRadius: 13))
            .padding(.horizontal, 16)
            .padding(.top, 12)

            if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                searchContent
            } else {
                browseContent
            }
        }
        .background(AppTheme.background)
        .task { await catalog.load(kind) }
        .sheet(item: $selectedItem) { item in
            MediaDetailView(item: item)
                .preferredColorScheme(.dark)
        }
    }

    @ViewBuilder
    private var searchContent: some View {
        if catalog.isSearching {
            ProgressView("جارٍ البحث...")
                .tint(AppTheme.gold)
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if let message = catalog.searchError {
            MediaEmptyState(title: message, symbol: "wifi.exclamationmark")
        } else if searchResults.isEmpty {
            MediaEmptyState(title: "لا توجد نتائج", symbol: "film")
        } else {
            ScrollView {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 14) {
                    ForEach(searchResults) { item in
                        MediaPosterCard(item: item) { selectedItem = item }
                    }
                }
                .padding(14)
            }
        }
    }

    @ViewBuilder
    private var browseContent: some View {
        let sections = catalog.sections(for: kind)
        if catalog.loadingKinds.contains(kind) && sections.isEmpty {
            VStack(spacing: 12) {
                ProgressView().tint(AppTheme.gold)
                Text("تحميل المحتوى...")
                    .foregroundStyle(AppTheme.muted)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if sections.isEmpty {
            VStack(spacing: 12) {
                Image(systemName: "film")
                    .font(.system(size: 34))
                    .foregroundStyle(AppTheme.gold)
                Text(catalog.errors[kind] ?? "لا يوجد محتوى متاح حالياً")
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                Button("إعادة المحاولة") { Task { await catalog.load(kind, forceRefresh: true) } }
                    .foregroundStyle(AppTheme.gold)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    ForEach(sections) { section in
                        VStack(alignment: .leading, spacing: 10) {
                            HStack {
                                Text(section.title)
                                    .font(.system(size: 17, weight: .bold))
                                    .foregroundStyle(.white)
                                Spacer()
                                Text("\(section.items.count)")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AppTheme.muted)
                            }
                            .padding(.horizontal, 16)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(alignment: .top, spacing: 12) {
                                    ForEach(section.items) { item in
                                        MediaPosterCard(item: item, compact: true) { selectedItem = item }
                                            .frame(width: 128)
                                    }
                                }
                                .padding(.horizontal, 16)
                            }
                        }
                    }
                }
                .padding(.top, 16)
                .padding(.bottom, 24)
            }
            .refreshable { await catalog.load(kind, forceRefresh: true) }
        }
    }
}

private struct MediaEmptyState: View {
    let title: String
    let symbol: String
    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: symbol).font(.system(size: 32)).foregroundStyle(AppTheme.gold)
            Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(AppTheme.muted)
                .multilineTextAlignment(.center).padding(.horizontal, 24)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private struct MediaPosterCard: View {
    let item: MediaItem
    var compact = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 7) {
                ZStack(alignment: .bottomLeading) {
                    AsyncImage(url: URL(string: item.posterURL)) { image in
                        image.resizable().scaledToFill()
                    } placeholder: {
                        Rectangle().fill(AppTheme.card)
                            .overlay(Image(systemName: "film").foregroundStyle(AppTheme.muted))
                    }
                    .frame(width: compact ? 128 : nil, height: compact ? 184 : 210)
                    .frame(maxWidth: compact ? nil : .infinity)
                    .clipped()
                    LinearGradient(colors: [.clear, .black.opacity(0.65)], startPoint: .center, endPoint: .bottom)
                    if !item.rating.isEmpty && item.rating != "0.0" {
                        Label(item.rating, systemImage: "star.fill")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(AppTheme.gold)
                            .padding(7)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 12))
                Text(item.title)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(2)
                    HStack(spacing: 5) {
                        if !item.year.isEmpty { Text(item.year) }
                        Text(item.kind == .movie ? "فيلم" : item.kind == .series ? "مسلسل" : "أنمي")
                    }
                    .font(.system(size: 10))
                    .foregroundStyle(AppTheme.muted)
            }
            .frame(maxWidth: compact ? nil : .infinity, alignment: .leading)
        }
        .apixPlainButton()
    }
}

@MainActor
private final class MediaDetailModel: ObservableObject {
    @Published var item: MediaItem
    @Published var seasons: [MediaSeason] = []
    @Published var isLoading = true
    @Published var error: String?

    private let api = MediaAPI()

    init(item: MediaItem) { self.item = item }

    func load() async {
        isLoading = true
        error = nil
        do {
            item = try await api.fetchDetails(for: item)
            if item.kind != .movie {
                seasons = try await api.fetchSeasons(for: item)
            }
        } catch {
            self.error = error.localizedDescription
        }
        isLoading = false
    }
}

struct MediaDetailView: View {
    let item: MediaItem
    @StateObject private var model: MediaDetailModel
    @State private var selectedSeason = 1
    @State private var playbackRequest: MediaPlaybackRequest?
    @Environment(\.dismiss) private var dismiss

    init(item: MediaItem) {
        self.item = item
        _model = StateObject(wrappedValue: MediaDetailModel(item: item))
    }

    private var currentSeason: MediaSeason? {
        model.seasons.first(where: { $0.number == selectedSeason }) ?? model.seasons.first
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AppTheme.background.ignoresSafeArea()
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        ZStack(alignment: .bottomLeading) {
                            AsyncImage(url: URL(string: model.item.backdropURL.isEmpty ? model.item.posterURL : model.item.backdropURL)) { image in
                                image.resizable().scaledToFill()
                            } placeholder: {
                                Rectangle().fill(AppTheme.card)
                            }
                            .frame(height: 230)
                            .frame(maxWidth: .infinity)
                            .clipped()
                            LinearGradient(colors: [.clear, AppTheme.background], startPoint: .center, endPoint: .bottom)
                            VStack(alignment: .leading, spacing: 6) {
                                Text(model.item.title)
                                    .font(.system(size: 25, weight: .heavy))
                                    .foregroundStyle(.white)
                                HStack(spacing: 9) {
                                    Text(model.item.year)
                                    if !model.item.rating.isEmpty { Label(model.item.rating, systemImage: "star.fill").foregroundStyle(AppTheme.gold) }
                                }
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AppTheme.muted)
                            }
                            .padding(16)
                        }

                        Text(model.item.overview.isEmpty ? "لا يتوفر وصف لهذا المحتوى." : model.item.overview)
                            .font(.system(size: 14))
                            .foregroundStyle(AppTheme.muted)
                            .lineSpacing(5)
                            .padding(.horizontal, 16)

                        if model.item.kind == .movie || model.item.isMovieFormat {
                            Button {
                                playbackRequest = MediaPlaybackRequest(item: model.item, season: nil, episode: nil)
                            } label: {
                                Label("تشغيل الفيلم", systemImage: "play.fill")
                                    .font(.system(size: 16, weight: .bold))
                                    .foregroundStyle(.black)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 14)
                                    .background(AppTheme.gold)
                                    .clipShape(RoundedRectangle(cornerRadius: 13))
                            }
                            .padding(.horizontal, 16)
                        } else {
                            if model.isLoading {
                                ProgressView("تحميل الحلقات...")
                                    .tint(AppTheme.gold)
                                    .foregroundStyle(.white)
                                    .frame(maxWidth: .infinity)
                            } else if !model.seasons.isEmpty {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        ForEach(model.seasons) { season in
                                            Button {
                                                selectedSeason = season.number
                                            } label: {
                                                Text(season.title)
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundStyle(selectedSeason == season.number ? .black : .white)
                                                    .padding(.horizontal, 14)
                                                    .padding(.vertical, 9)
                                                    .background(selectedSeason == season.number ? AppTheme.gold : AppTheme.card)
                                                    .clipShape(Capsule())
                                            }
                                        }
                                    }
                                    .padding(.horizontal, 16)
                                }

                                ForEach(currentSeason?.episodes ?? []) { episode in
                                    Button {
                                        guard !episode.isLocked else { return }
                                        playbackRequest = MediaPlaybackRequest(item: model.item,
                                                                               season: episode.seasonNumber,
                                                                               episode: episode)
                                    } label: {
                                        HStack(spacing: 12) {
                                            AsyncImage(url: URL(string: episode.stillURL)) { image in
                                                image.resizable().scaledToFill()
                                            } placeholder: {
                                                Rectangle().fill(AppTheme.card)
                                                    .overlay(Image(systemName: "play.rectangle").foregroundStyle(AppTheme.muted))
                                            }
                                            .frame(width: 112, height: 68)
                                            .clipShape(RoundedRectangle(cornerRadius: 8))
                                            VStack(alignment: .leading, spacing: 5) {
                                                Text("الحلقة \(episode.number) · \(episode.title)")
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundStyle(.white)
                                                    .lineLimit(1)
                                                Text(episode.overview.isEmpty ? episode.airDate : episode.overview)
                                                    .font(.system(size: 10))
                                                    .foregroundStyle(AppTheme.muted)
                                                    .lineLimit(2)
                                            }
                                            Spacer()
                                            Image(systemName: episode.isLocked ? "lock.fill" : "play.fill")
                                                .foregroundStyle(episode.isLocked ? AppTheme.muted : AppTheme.gold)
                                        }
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 5)
                                    }
                                    .apixPlainButton()
                                    .disabled(episode.isLocked)
                                }
                            } else if let error = model.error {
                                Text(error).foregroundStyle(.red).padding(16)
                            } else {
                                Text("لا توجد حلقات متاحة حالياً").foregroundStyle(AppTheme.muted).padding(16)
                            }
                        }
                    }
                    .padding(.bottom, 24)
                }
                if model.isLoading && (model.item.kind == .movie || model.item.isMovieFormat) {
                    ProgressView().tint(AppTheme.gold)
                }
            }
            .apixInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("إغلاق") { dismiss() }.foregroundStyle(AppTheme.gold)
                }
            }
            .task { await model.load() }
            .fullScreenCover(item: $playbackRequest) { request in
                MediaPlaybackView(request: request)
                    .preferredColorScheme(.dark)
            }
        }
    }
}

struct MediaPlaybackView: View {
    let request: MediaPlaybackRequest
    @Environment(\.dismiss) private var dismiss
    @StateObject private var feed = MediaPlaybackFeed()
    /// The first server any engine returned; frozen so the player is created once and later
    /// servers are appended to it instead of rebuilding it.
    @State private var startServer: PlayerServer?
    @State private var finished = false
    @State private var error: String?
    @State private var retry = 0

    var body: some View {
        ZStack {
            AppTheme.background.ignoresSafeArea()
            if let first = startServer {
                let channel = makeChannel(server: first)
                Group {
                    if channel.usesWebView {
                        WebPlayerView(channel: channel)
                    } else {
                        NativePlayerView(channel: channel,
                                         preloadedServers: feed.servers,
                                         preloadedSubtitles: feed.subtitles,
                                         feed: feed,
                                         progressKey: MediaProgressStoreIOS.progressKey(
                                            itemID: request.item.id,
                                            season: request.episode == nil ? nil : (request.episode?.seasonNumber ?? request.season),
                                            episode: request.episode?.number
                                         ))
                    }
                }
            } else if !finished {
                VStack(spacing: 14) {
                    ProgressView().tint(AppTheme.gold).scaleEffect(1.3)
                    Text("البحث عن سيرفرات التشغيل...")
                        .foregroundStyle(.white)
                    Text(request.item.title)
                        .foregroundStyle(AppTheme.muted)
                        .font(.system(size: 12))
                    Button {
                        dismiss()
                    } label: {
                        Label("إلغاء", systemImage: "xmark")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 28)
                            .padding(.vertical, 11)
                            .background(Color.white.opacity(0.12))
                            .overlay(Capsule().stroke(Color.white.opacity(0.25), lineWidth: 1))
                            .clipShape(Capsule())
                    }
                    .apixPlainButton()
                    .padding(.top, 10)
                }
            } else {
                VStack(spacing: 14) {
                    Image(systemName: "video.slash").font(.system(size: 38)).foregroundStyle(AppTheme.gold)
                    Text(error ?? "لم يتم العثور على رابط تشغيل").foregroundStyle(.white)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    Button("إعادة المحاولة") { retry += 1 }
                        .foregroundStyle(.black)
                        .padding(.horizontal, 24)
                        .padding(.vertical, 11)
                        .background(AppTheme.gold)
                        .clipShape(Capsule())
                    Button("إغلاق") { dismiss() }.foregroundStyle(AppTheme.muted)
                }
            }
        }
        // Leaving this screen (إلغاء / closing the player) cancels the task, which stops every
        // engine and tears down the hidden extractor pages.
        .task(id: retry) { await resolve() }
    }

    private func resolve() async {
        feed.reset()
        startServer = nil
        finished = false
        error = nil
        let feed = self.feed
        let resolved = await MediaPlaybackService().resolveStreaming(
            item: request.item, season: request.season, episode: request.episode
        ) { update in
            switch update {
            case .servers(let servers):
                feed.servers.append(contentsOf: servers)
                if startServer == nil, let first = servers.first { startServer = first }
            case .subtitles(let tracks):
                feed.subtitles.append(contentsOf: tracks)
            }
        }
        guard !Task.isCancelled else { return }
        finished = true
        if resolved.servers.isEmpty && startServer == nil {
            error = "لم يُرجع أي محرك سيرفر تشغيل لهذا المحتوى. تحقق من تفعيل المحركات وروابط Workers في لوحة التحكم."
        }
    }

    private func makeChannel(server: PlayerServer) -> Channel {
        let player = server.url.lowercased().contains(".mpd") || server.clearKey != nil ? "webview" : "native"
        let referer = server.headers.first(where: { $0.key.lowercased() == "referer" })?.value
        let agent = server.headers.first(where: { $0.key.lowercased() == "user-agent" })?.value
        let drmParts = server.clearKey?.split(separator: ":", maxSplits: 1).map(String.init) ?? []
        let drm = DRMConfig(clearKeyId: drmParts.first, clearKeyKey: drmParts.count > 1 ? drmParts[1] : nil,
                            clearKeyCombined: server.clearKey, clearKeyUrl: nil, clearKeyMode: "combined")
        let ios = IosStreamConfig(
            url: server.url, userAgent: agent, referrer: referer, origin: nil,
            cookies: nil, backupUrl: nil, subtitleUrl: server.subtitles.first?.url, headers: server.headers,
            customHeaders: nil, drmScheme: server.clearKey == nil ? nil : "clearkey",
            drmKeyId: drmParts.first, drmKey: drmParts.count > 1 ? drmParts[1] : nil,
            drmClearKey: server.clearKey, drmLicenseUrl: nil
        )
        return Channel(
            id: "media_\(request.item.id)", name: request.item.title, imageUrl: request.item.posterURL,
            sortOrder: 0, actionType: "direct_play", hidden: false, sideMenuId: nil,
            externalUrl: nil, preferredPlayer: player, iosActionType: player,
            webStream: StreamConfig(url: server.url, userAgent: agent, referrer: referer, cookies: nil, origin: nil, drm: drm),
            androidStream: nil, iosStream: ios, androidActionType: nil, categoryId: nil,
            pinCode: nil, offlineCacheEnabled: false, cacheVersion: nil, forcedAspectRatio: nil,
            lockAspectRatio: nil
        )
    }
}
