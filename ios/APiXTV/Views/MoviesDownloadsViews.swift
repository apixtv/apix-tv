import SwiftUI

// iOS port of Android `downloads/DownloadUi.kt` (download screen with the quality list and
// subtitles, the «التحميلات» library and the offline player), plus the new home pieces:
// app-drawn studio logos (Pixar / IMDb Top / Oscars) and the occasion rail.

// MARK: - Built-in studio logos (Android BuiltinStudioLogo)

struct ApixBuiltinStudioLogo: View {
    let key: String
    var body: some View {
        Group {
            switch key {
            case "pixar":
                HStack(alignment: .bottom, spacing: 1) {
                    Text("P").font(.system(size: 30, weight: .black)).foregroundStyle(.white)
                    // The famous lamp standing in for the "I".
                    VStack(spacing: 1) {
                        Image(systemName: "lightbulb.fill").font(.system(size: 12, weight: .bold))
                            .foregroundStyle(Color(red: 1, green: 0.88, blue: 0.51))
                        RoundedRectangle(cornerRadius: 2).fill(Color.white).frame(width: 5, height: 18)
                    }
                    .padding(.bottom, 5)
                    Text("XAR").font(.system(size: 30, weight: .black)).kerning(1).foregroundStyle(.white)
                }
            case "imdb_top":
                HStack(spacing: 6) {
                    Text("IMDb").font(.system(size: 22, weight: .black)).foregroundStyle(.black)
                        .padding(.horizontal, 8).padding(.vertical, 2)
                        .background(Color(red: 0.96, green: 0.77, blue: 0.09))
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                    Text("TOP").font(.system(size: 18, weight: .black)).foregroundStyle(Color(red: 0.96, green: 0.77, blue: 0.09))
                }
            case "oscar":
                HStack(spacing: 4) {
                    Image(systemName: "trophy.fill").font(.system(size: 24, weight: .bold))
                    Text("OSCARS").font(.system(size: 22, weight: .black)).kerning(2)
                }
                .foregroundStyle(Color(red: 0.83, green: 0.69, blue: 0.22))
            default:
                Text(key.uppercased()).font(.system(size: 20, weight: .black)).foregroundStyle(.white)
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .environment(\.layoutDirection, .leftToRight)
    }
}

// MARK: - Occasion rail (Android SeasonalRail)

/// «أفلام رأس السنة» / «أفلام الهالوين»…: shown only from 5 days before to 5 days after.
struct MoviesSeasonalRail: View {
    let actions: MoviesActions
    @EnvironmentObject private var store: MoviesStore
    private let event = SeasonalEvents.active()

    var body: some View {
        if let event {
            let key = SeasonalEvents.browseKey(event)
            let items = (store.browsePages[key]?.items ?? []).filter { !$0.posterURL.isEmpty }
            VStack(alignment: .leading, spacing: 14) {
                if !items.isEmpty {
                    ApixSectionHeader(title: event.title, action: "المزيد") { actions.push(.browse(key, event.title)) }
                        .padding(.horizontal, 18)
                    ApixPosterRail(items: Array(items.prefix(12))) { actions.open($0) }
                } else {
                    Color.clear.frame(height: 1)
                }
            }
            .task(id: key) { await store.ensureBrowse(key, sort: .popular) }
        }
    }
}

// MARK: - Episode picker (Android DownloadEpisodePicker)

struct MoviesDownloadEpisodePicker: View {
    let item: MediaItem
    let seasons: [MediaSeason]
    let onPick: (MediaEpisode) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var selected = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("اختر الحلقة للتحميل").font(.system(size: 19, weight: .black)).foregroundStyle(.white)
                Spacer()
                Button { dismiss() } label: {
                    Image(systemName: "xmark").font(.system(size: 15, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 38, height: 38).background(ApixColors.surface2).clipShape(Circle())
                }
                .apixPlainButton()
            }
            .padding(.horizontal, 18).padding(.top, 18)
            if seasons.isEmpty {
                ApixEmptyState(text: "لا توجد حلقات متاحة في هذا الموسم بعد")
                Spacer()
            } else {
                if seasons.count > 1 {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 10) {
                            ForEach(Array(seasons.enumerated()), id: \.offset) { index, season in
                                ApixCategoryPill(text: season.title, selected: index == selected) { selected = index }
                            }
                        }
                        .padding(.horizontal, 18)
                    }
                }
                let season = seasons[min(selected, seasons.count - 1)]
                ScrollView {
                    LazyVStack(spacing: 10) {
                        ForEach(season.episodes.filter { !$0.isLocked }) { episode in
                            Button { dismiss(); onPick(episode) } label: {
                                HStack(spacing: 12) {
                                    ApixRemoteImage(url: episode.stillURL.isEmpty ? item.backdropURL : episode.stillURL)
                                        .frame(width: 112, height: 63).clipped()
                                        .clipShape(RoundedRectangle(cornerRadius: 12))
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text("الحلقة \(episode.number)").font(.system(size: 12, weight: .bold)).foregroundStyle(ApixColors.gold)
                                        Text(episode.title).font(.system(size: 14, weight: .bold)).foregroundStyle(.white).lineLimit(1)
                                    }
                                    Spacer(minLength: 0)
                                    Image(systemName: "arrow.down.to.line").font(.system(size: 17, weight: .bold))
                                        .foregroundStyle(ApixColors.gold)
                                        .frame(width: 40, height: 40).background(Color.white.opacity(0.08)).clipShape(Circle())
                                }
                                .padding(10)
                                .background(ApixColors.surface)
                                .clipShape(RoundedRectangle(cornerRadius: 18))
                                .contentShape(Rectangle())
                            }
                            .apixPlainButton()
                        }
                    }
                    .padding(.horizontal, 18).padding(.bottom, 24)
                }
            }
        }
        .background(ApixColors.black.ignoresSafeArea())
        .environment(\.layoutDirection, .rightToLeft)
        .preferredColorScheme(.dark)
    }
}

// MARK: - Download screen (Android DownloadSourceScreen)

private final class ProbeBag {
    var tasks: [Task<Void, Never>] = []
    func cancelAll() { tasks.forEach { $0.cancel() }; tasks.removeAll() }
}

struct MoviesDownloadSourceScreen: View {
    let item: MediaItem
    let episode: MediaEpisode?
    let actions: MoviesActions
    @ObservedObject private var manager = OfflineDownloadManager.shared
    @State private var options: [OfflineDownloadOption] = []
    /// Every source found, before options keeps one per quality: the fallbacks of a download.
    @State private var allOptions: [OfflineDownloadOption] = []
    @State private var subtitles: [PlayerSubtitleTrack] = []
    @State private var resolving = true
    @State private var startedID: String?
    @State private var toast: String?
    @State private var bag = ProbeBag()
    @State private var offline: OfflineDownloadIOS?

    private var season: Int? { episode.map { $0.seasonNumber } }
    private var downloadID: String { OfflineDownloadManager.idFor(item.id, season: season, episode: episode?.number) }
    private var existing: OfflineDownloadIOS? { manager.downloads.first { $0.id == downloadID } }
    private var arabic: [PlayerSubtitleTrack] { subtitles.filter { $0.languageCode.lowercased().hasPrefix("ar") } }
    private var english: [PlayerSubtitleTrack] { subtitles.filter { $0.languageCode.lowercased().hasPrefix("en") } }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                header
                summaryCard
                if let existing, existing.status == .completed {
                    statusRow(color: Color(red: 0.08, green: 0.15, blue: 0.10)) {
                        Text("تم تحميله مسبقاً (\(existing.qualityLabel))").font(.system(size: 14, weight: .bold))
                            .foregroundStyle(Color(red: 0.49, green: 0.89, blue: 0.55))
                        Spacer()
                        ApixActionButton(text: "تشغيل") { offline = existing }.fixedSize()
                    }
                }
                if let existing, existing.status == .downloading || existing.status == .queued {
                    statusRow(color: Color(red: 0.12, green: 0.10, blue: 0.06)) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("جاري التحميل (\(existing.qualityLabel)) • \(Int(existing.progress * 100))%")
                                .font(.system(size: 14, weight: .bold)).foregroundStyle(ApixColors.gold)
                            Text("يمكنك البقاء هنا أو الخروج، التحميل يستمر في الخلفية")
                                .font(.system(size: 11)).foregroundStyle(ApixColors.gray)
                        }
                        Spacer()
                        ApixActionButton(text: "التحميلات", icon: "arrow.down.circle", primary: false) { actions.push(.downloads) }.fixedSize()
                    }
                }
                sectionTitle("الدقة", resolving ? "جاري جلب الدقات من المصادر…" : "\(options.count) دقة متاحة")
                if options.isEmpty {
                    Group {
                        if resolving { ProgressView().tint(ApixColors.gold) }
                        else { Text("لم يتم العثور على مصدر قابل للتحميل لهذا العمل").foregroundStyle(ApixColors.gray) }
                    }
                    .frame(maxWidth: .infinity, minHeight: 90)
                }
                ForEach(options) { option in
                    qualityRow(option)
                }
                sectionTitle("الترجمات", resolving ? "جاري البحث عن الترجمة العربية…" : "تُحمّل تلقائياً مع الملف (حتى 3 ترجمات)")
                HStack(spacing: 10) {
                    subChip("العربية", arabic.count)
                    subChip("English", english.count)
                }
                if !resolving && arabic.isEmpty {
                    Text("لم تتوفر ترجمة عربية لهذا العمل حالياً؛ سيتم تحميل المتاح.")
                        .font(.system(size: 12)).foregroundStyle(ApixColors.gray)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .background(ApixColors.black.ignoresSafeArea())
        .overlay(alignment: .bottom) {
            if let toast {
                Text(toast).font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                    .padding(.horizontal, 18).padding(.vertical, 12)
                    .background(Color.black.opacity(0.85)).clipShape(Capsule())
                    .overlay(Capsule().stroke(ApixColors.gold.opacity(0.4), lineWidth: 1))
                    .padding(.bottom, 30)
                    .transition(.opacity)
            }
        }
        .task { await resolve() }
        .onDisappear { bag.cancelAll() }
        .onChange(of: subtitles.count) { _ in
            if let id = startedID { manager.setSubtitles(id, pickSubtitles()) }
        }
        .fullScreenCover(item: $offline) { entry in OfflinePlaybackView(entry: entry) }
    }

    private var header: some View {
        HStack(spacing: 12) {
            Button(action: actions.back) {
                Image(systemName: "arrow.backward").font(.system(size: 18, weight: .semibold)).foregroundStyle(.white)
                    .frame(width: 44, height: 44).background(ApixColors.surface2).clipShape(Circle())
            }
            .apixPlainButton()
            Text("تحميل").font(.system(size: 20, weight: .black)).foregroundStyle(.white)
            Spacer()
            Button { actions.push(.downloads) } label: {
                Image(systemName: "arrow.down.circle").font(.system(size: 20, weight: .semibold)).foregroundStyle(.white)
                    .frame(width: 44, height: 44).background(ApixColors.surface2).clipShape(Circle())
            }
            .apixPlainButton()
            .accessibilityLabel("التحميلات")
        }
        .padding(.top, 12)
    }

    private var summaryCard: some View {
        HStack(spacing: 12) {
            ApixRemoteImage(url: item.posterURL.isEmpty ? item.backdropURL : item.posterURL)
                .frame(width: 64, height: 92).clipped()
                .clipShape(RoundedRectangle(cornerRadius: 14))
            VStack(alignment: .leading, spacing: 4) {
                Text(item.title).font(.system(size: 17, weight: .bold)).foregroundStyle(.white).lineLimit(2)
                Text(episode == nil ? "فيلم" : "الموسم \(season ?? 1) • الحلقة \(episode?.number ?? 1)")
                    .font(.system(size: 13, weight: .semibold)).foregroundStyle(ApixColors.gold)
                Text("يُحفظ داخل التطبيق ويعمل بدون إنترنت").font(.system(size: 12)).foregroundStyle(ApixColors.gray)
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(LinearGradient(colors: [Color.white.opacity(0.10), Color.white.opacity(0.03)], startPoint: .topLeading, endPoint: .bottomTrailing))
        .clipShape(RoundedRectangle(cornerRadius: 22))
        .overlay(RoundedRectangle(cornerRadius: 22).stroke(Color.white.opacity(0.10), lineWidth: 1))
    }

    private func statusRow<Content: View>(color: Color, @ViewBuilder _ content: () -> Content) -> some View {
        HStack(spacing: 10) { content() }
            .padding(12)
            .background(color)
            .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func sectionTitle(_ title: String, _ sub: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.system(size: 18, weight: .black)).foregroundStyle(.white)
            Text(sub).font(.system(size: 12)).foregroundStyle(ApixColors.gray)
        }
        .padding(.top, 6)
    }

    private func subChip(_ label: String, _ count: Int) -> some View {
        HStack {
            Text(label).font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
            Spacer()
            Text(count > 0 ? "\(count) متاحة" : "—").font(.system(size: 12)).foregroundStyle(count > 0 ? ApixColors.gold : ApixColors.gray)
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .background(Color(white: 0.10))
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(count > 0 ? ApixColors.gold.opacity(0.6) : Color(white: 0.2), lineWidth: 1))
        .frame(maxWidth: .infinity)
    }

    private func qualityRow(_ option: OfflineDownloadOption) -> some View {
        let premium = option.height >= 2000
        return Button { start(option) } label: {
            HStack(spacing: 12) {
                Text(option.label).font(.system(size: 14, weight: .black))
                    .foregroundStyle(premium ? .black : .white)
                    .frame(width: 64, height: 40)
                    .background(premium
                                ? LinearGradient(colors: [Color(red: 0.72, green: 0.53, blue: 0.04), ApixColors.gold], startPoint: .leading, endPoint: .trailing)
                                : LinearGradient(colors: [Color(white: 0.16), Color(white: 0.12)], startPoint: .leading, endPoint: .trailing))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 2) {
                    let fps = option.fps.map { $0 > 0 ? "\(Int($0.rounded()))fps" : nil } ?? nil
                    let main = [option.height > 0 ? "\(option.height)p" : nil, fps].compactMap { $0 }.joined(separator: " • ")
                    Text(main.isEmpty ? "الدقة الأصلية للمصدر" : main).font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                    Text(option.server).font(.system(size: 11)).foregroundStyle(ApixColors.gray).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: "arrow.down.to.line").font(.system(size: 17, weight: .bold))
                    .foregroundStyle(ApixColors.gold)
                    .frame(width: 40, height: 40).background(Color.white.opacity(0.08)).clipShape(Circle())
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .background(Color(white: 0.08))
            .clipShape(RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color.white.opacity(0.10), lineWidth: 1))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }

    // MARK: Logic

    private func addOption(_ option: OfflineDownloadOption) {
        if !allOptions.contains(where: { $0.id == option.id }) { allOptions.append(option) }
        if let index = options.firstIndex(where: { $0.height == option.height }) {
            if options[index].fps == nil, option.fps != nil {
                let o = options[index]
                options[index] = OfflineDownloadOption(height: o.height, fps: option.fps, bitrate: o.bitrate, url: o.url, type: o.type, headers: o.headers, server: o.server)
            }
            return
        }
        // Insert in place (highest first) so rows already on screen stay put.
        let rank = { (o: OfflineDownloadOption) in o.height <= 0 ? -1 : o.height }
        let at = options.firstIndex(where: { rank($0) < rank(option) }) ?? options.count
        options.insert(option, at: at)
    }

    private func probe(_ server: PlayerServer) async {
        guard server.clearKey == nil else { return }
        var targets: [(String, Int)] = [(server.url, 0)]
        for quality in server.qualities {
            if let url = quality.url, !url.isEmpty { targets.append((url, quality.height)) }
        }
        var seen = Set<String>()
        for (url, height) in targets where seen.insert(url).inserted {
            guard !Task.isCancelled, let kind = await OfflineDownloadProbe.kind(of: url, headers: server.headers) else { continue }
            if kind == "hls" {
                guard let variants = await OfflineDownloadProbe.probeHLS(url, headers: server.headers) else { continue }
                await MainActor.run {
                    if variants.isEmpty {
                        addOption(OfflineDownloadOption(height: height, fps: nil, bitrate: 0, url: url, type: "hls", headers: server.headers, server: server.name))
                    } else {
                        for v in variants {
                            addOption(OfflineDownloadOption(height: v.height > 0 ? v.height : height, fps: v.fps > 0 ? v.fps : nil,
                                                            bitrate: v.bandwidth, url: url, type: "hls", headers: server.headers, server: server.name))
                        }
                    }
                }
            } else {
                await MainActor.run {
                    addOption(OfflineDownloadOption(height: height, fps: nil, bitrate: 0, url: url, type: "file", headers: server.headers, server: server.name))
                }
            }
        }
    }

    private func resolve() async {
        resolving = true
        let bag = self.bag
        _ = await MediaPlaybackService().resolveStreaming(item: item, season: season, episode: episode) { update in
            switch update {
            case .servers(let servers):
                for server in servers {
                    bag.tasks.append(Task { await probe(server) })
                }
            case .subtitles(let tracks):
                for track in tracks where !subtitles.contains(where: { $0.url == track.url }) { subtitles.append(track) }
            }
        }
        for task in bag.tasks { await task.value }
        guard !Task.isCancelled else { return }
        resolving = false
    }

    private func pickSubtitles() -> [OfflineSubtitleIOS] {
        var seen = Set<String>()
        let ar = Array(arabic.filter { seen.insert($0.url).inserted }.prefix(3))
        let en = Array(english.filter { seen.insert($0.url).inserted }.prefix(max(0, 3 - ar.count)))
        return ar.enumerated().map { i, s in
            OfflineSubtitleIOS(name: "عربي \(i + 1)", language: "ar", url: s.url, headers: s.headers, mimeType: s.mimeType)
        } + en.enumerated().map { i, s in
            OfflineSubtitleIOS(name: "English \(i + 1)", language: "en", url: s.url, headers: s.headers, mimeType: s.mimeType)
        }
    }

    /// Other servers/qualities to try automatically if this one refuses: closest quality first.
    private func fallbacks(for option: OfflineDownloadOption) -> [OfflineDownloadAlternateIOS] {
        allOptions
            .filter { $0.id != option.id }
            .sorted { a, b in
                let da = abs(a.height - option.height), db = abs(b.height - option.height)
                return da != db ? da < db : a.height > b.height
            }
            .prefix(6)
            .map { o in
                let fps = o.fps.map { $0 > 0 ? " • \(Int($0.rounded()))fps" : "" } ?? ""
                return OfflineDownloadAlternateIOS(url: o.url, type: o.type, bitrate: o.bitrate, headers: o.headers,
                                                   label: o.label + fps, height: o.height)
            }
    }

    private func start(_ option: OfflineDownloadOption) {
        if let existing, existing.status == .downloading || existing.status == .queued {
            show("جاري تحميل هذا العمل بالفعل (\(existing.qualityLabel))")
            return
        }
        let picked = pickSubtitles()
        let fps = option.fps.map { $0 > 0 ? " • \(Int($0.rounded()))fps" : "" } ?? ""
        let entry = OfflineDownloadIOS(
            id: downloadID, item: item, season: season, episode: episode?.number,
            episodeTitle: episode?.title ?? "", qualityLabel: option.label + fps, qualityHeight: option.height,
            sourceURL: option.url, bitrate: option.bitrate, sourceType: option.type, headers: option.headers,
            subtitles: picked, status: .queued, progress: 0, downloadedBytes: 0, totalBytes: 0,
            localPath: nil, error: nil, createdAt: Date(),
            alternates: fallbacks(for: option)
        )
        manager.start(entry)
        startedID = downloadID
        let note = picked.contains(where: { $0.language == "ar" }) || !resolving
            ? " • \(picked.count) ترجمة" : " • ستُضاف الترجمة العربية فور العثور عليها"
        show("بدأ التحميل • \(option.label)\(note)")
    }

    private func show(_ text: String) {
        withAnimation { toast = text }
        Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            await MainActor.run { withAnimation { if toast == text { toast = nil } } }
        }
    }
}

// MARK: - Downloads library (Android DownloadsScreen)

struct MoviesDownloadsScreen: View {
    let actions: MoviesActions
    @ObservedObject private var manager = OfflineDownloadManager.shared
    @State private var tab = 0
    @State private var options: OfflineDownloadIOS?
    @State private var offline: OfflineDownloadIOS?

    private var shown: [OfflineDownloadIOS] {
        let all = manager.downloads.filter { tab == 0 ? $0.isMovie : !$0.isMovie }
        if tab == 0 { return all.sorted { $0.createdAt > $1.createdAt } }
        return all.sorted { ($0.item.title, $0.season ?? 0, $0.episode ?? 0) < ($1.item.title, $1.season ?? 0, $1.episode ?? 0) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ApixTopBar(title: "التحميلات", subtitle: "تعمل بدون إنترنت", onBack: actions.back)
            HStack(spacing: 10) {
                ApixCategoryPill(text: "أفلام (\(manager.downloads.filter(\.isMovie).count))", selected: tab == 0) { tab = 0 }
                ApixCategoryPill(text: "مسلسلات (\(manager.downloads.filter { !$0.isMovie }.count))", selected: tab == 1) { tab = 1 }
                Spacer()
            }
            .padding(.horizontal, 16)
            if shown.isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: "arrow.down.circle").font(.system(size: 46)).foregroundStyle(ApixColors.gold)
                    Text(tab == 0 ? "لا توجد أفلام محمّلة" : "لا توجد حلقات محمّلة").font(.system(size: 16, weight: .bold)).foregroundStyle(.white)
                    Text("اضغط زر «تحميل» في صفحة أي عمل").font(.system(size: 12)).foregroundStyle(ApixColors.gray)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 330), spacing: 16)], spacing: 12) {
                        ForEach(shown) { entry in
                            OfflineDownloadCard(entry: entry,
                                                onClick: { if entry.status == .completed { offline = entry } else { options = entry } },
                                                onLongPress: { options = entry })
                        }
                    }
                    .padding(16)
                }
            }
        }
        .background(ApixColors.black.ignoresSafeArea())
        .confirmationDialog(options?.item.title ?? "", isPresented: Binding(get: { options != nil }, set: { if !$0 { options = nil } }),
                            titleVisibility: .visible, presenting: options) { entry in
            if entry.status == .completed { Button("تشغيل") { offline = entry } }
            if entry.status == .failed { Button("إعادة المحاولة") { manager.retry(entry.id) } }
            if entry.status == .downloading || entry.status == .queued {
                Button("إلغاء التحميل", role: .destructive) { manager.cancel(entry.id) }
            } else {
                Button("حذف التحميل مع الترجمة", role: .destructive) { manager.remove(entry.id) }
            }
            Button("إغلاق", role: .cancel) {}
        } message: { entry in
            let place = entry.isSeriesEpisode ? "الموسم \(entry.season ?? 1) • الحلقة \(entry.episode ?? 1)" : ""
            if let error = entry.error, entry.status == .failed {
                Text(place.isEmpty ? "سبب الفشل: \(error)" : "\(place)\nسبب الفشل: \(error)")
            } else if !place.isEmpty { Text(place) }
        }
        .fullScreenCover(item: $offline) { entry in OfflinePlaybackView(entry: entry) }
    }
}

/// Same glass card as «آخر ما تم مشاهدته»: poster left, title/info/progress, round button right.
struct OfflineDownloadCard: View {
    let entry: OfflineDownloadIOS
    let onClick: () -> Void
    let onLongPress: () -> Void

    var body: some View {
        let sub = (entry.isSeriesEpisode ? "S\(entry.season ?? 1) • E\(entry.episode ?? 1)" : "فيلم")
            + (entry.qualityLabel.isEmpty ? "" : " • \(entry.qualityLabel)")
        let status: String = {
            switch entry.status {
            case .completed: return "\(OfflineDownloadManager.formatBytes(max(entry.totalBytes, entry.downloadedBytes))) • \(entry.subtitles.filter { $0.localFile != nil }.count) ترجمة"
            case .downloading:
                var text = "جاري التحميل \(Int(entry.progress * 100))%"
                if entry.totalBytes > 0 { text += " • \(OfflineDownloadManager.formatBytes(entry.downloadedBytes)) / \(OfflineDownloadManager.formatBytes(entry.totalBytes))" }
                return text
            case .queued: return "في قائمة الانتظار"
            case .failed:
                if let error = entry.error, !error.isEmpty { return "فشل: \(error)" }
                return "فشل التحميل • اضغط مطولاً"
            }
        }()
        let bar = min(1, max(0, entry.status == .completed ? (MediaProgressStoreIOS.progress(for: entry.progressKey) ?? 0) : entry.progress))
        HStack(spacing: 14) {
            ApixRemoteImage(url: entry.item.posterURL.isEmpty ? entry.item.backdropURL : entry.item.posterURL)
                .frame(width: 115, height: 92).clipped()
                .clipShape(RoundedRectangle(cornerRadius: 16))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.white.opacity(0.12), lineWidth: 1))
            VStack(alignment: .leading, spacing: 2) {
                Text(entry.item.title).font(.system(size: 16, weight: .bold)).foregroundStyle(.white).lineLimit(1)
                Text(sub).font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.6)).lineLimit(1)
                Text(status).font(.system(size: 11)).lineLimit(1)
                    .foregroundStyle(entry.status == .failed ? Color(red: 1, green: 0.54, blue: 0.5) : ApixColors.gold.opacity(0.9))
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.white.opacity(0.12))
                        if bar > 0 {
                            Capsule().fill(LinearGradient(colors: [Color(red: 0.72, green: 0.53, blue: 0.04), ApixColors.gold], startPoint: .leading, endPoint: .trailing))
                                .frame(width: geo.size.width * max(0.03, bar))
                        }
                    }
                }
                .frame(height: 4)
                .padding(.top, 6)
            }
            Spacer(minLength: 0)
            ZStack {
                Circle().fill(Color.white.opacity(0.10))
                Circle().stroke(Color.white.opacity(0.22), lineWidth: 1)
                switch entry.status {
                case .completed: Image(systemName: "play.fill").font(.system(size: 18, weight: .bold)).foregroundStyle(.white)
                case .failed: Image(systemName: "arrow.clockwise").font(.system(size: 17, weight: .bold)).foregroundStyle(.white)
                default:
                    Circle().trim(from: 0, to: max(0.02, entry.progress)).stroke(ApixColors.gold, lineWidth: 2.5)
                        .rotationEffect(.degrees(-90)).padding(5)
                    Text("\(Int(entry.progress * 100))").font(.system(size: 10, weight: .bold)).foregroundStyle(.white)
                }
            }
            .frame(width: 44, height: 44)
            .padding(.trailing, 8)
        }
        .padding(6)
        .frame(height: 104)
        .background(LinearGradient(colors: [Color.white.opacity(0.10), Color.white.opacity(0.03), Color.white.opacity(0.06)],
                                   startPoint: .topLeading, endPoint: .bottomTrailing))
        .clipShape(RoundedRectangle(cornerRadius: 22))
        .overlay(RoundedRectangle(cornerRadius: 22).stroke(Color.white.opacity(0.10), lineWidth: 1))
        .contentShape(Rectangle())
        .environment(\.layoutDirection, .leftToRight)
        .onTapGesture(perform: onClick)
        .onLongPressGesture(perform: onLongPress)
        .apixFocusEffect(cornerRadius: 22)
    }
}

// MARK: - Offline player (Android OfflinePlayerActivity)

struct OfflinePlaybackView: View {
    let entry: OfflineDownloadIOS
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let manager = OfflineDownloadManager.shared
        ZStack {
            Color.black.ignoresSafeArea()
            if let url = manager.localVideoURL(entry) {
                let subs = manager.localSubtitleTracks(entry)
                let server = PlayerServer(name: "محمّل • \(entry.qualityLabel)", url: url.absoluteString, subtitles: subs)
                NativePlayerView(channel: Self.channel(entry, url: url.absoluteString),
                                 preloadedServers: [server],
                                 preloadedSubtitles: subs,
                                 progressKey: entry.progressKey)
            } else {
                VStack(spacing: 14) {
                    Image(systemName: "exclamationmark.triangle").font(.system(size: 38)).foregroundStyle(ApixColors.gold)
                    Text("ملف التحميل غير موجود، احذفه وحمّله من جديد").foregroundStyle(.white)
                    Button("إغلاق") { dismiss() }.foregroundStyle(ApixColors.gold)
                }
            }
        }
        .environment(\.layoutDirection, .leftToRight)
        .preferredColorScheme(.dark)
    }

    static func channel(_ entry: OfflineDownloadIOS, url: String) -> Channel {
        let drm = DRMConfig(clearKeyId: nil, clearKeyKey: nil, clearKeyCombined: nil, clearKeyUrl: nil, clearKeyMode: "combined")
        let ios = IosStreamConfig(
            url: url, userAgent: nil, referrer: nil, origin: nil,
            cookies: nil, backupUrl: nil, subtitleUrl: nil, headers: [:],
            customHeaders: nil, drmScheme: nil, drmKeyId: nil, drmKey: nil,
            drmClearKey: nil, drmLicenseUrl: nil
        )
        return Channel(
            id: "offline_\(entry.id)", name: entry.item.title, imageUrl: entry.item.posterURL,
            sortOrder: 0, actionType: "direct_play", hidden: false, sideMenuId: nil,
            externalUrl: nil, preferredPlayer: "native", iosActionType: "native",
            webStream: StreamConfig(url: url, userAgent: nil, referrer: nil, cookies: nil, origin: nil, drm: drm),
            androidStream: nil, iosStream: ios, androidActionType: nil, categoryId: nil,
            pinCode: nil, offlineCacheEnabled: false, cacheVersion: nil, forcedAspectRatio: nil,
            lockAspectRatio: nil
        )
    }
}
