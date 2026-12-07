import SwiftUI
import AVKit
import UIKit
import UniformTypeIdentifiers

// SwiftUI ports of the widgets and dialogs in android/.../ui/screens/PlayerScreen.kt
// and android/.../player/subtitles/SubtitleDialog.kt. Sizes and colours follow Android.

enum PlayerPalette {
    static let gold = Color(red: 212/255, green: 160/255, blue: 23/255)
    static let red = Color(red: 229/255, green: 9/255, blue: 20/255)
    static let mediumRed = Color(red: 211/255, green: 47/255, blue: 47/255)
    static let dialog = Color(red: 17/255, green: 17/255, blue: 17/255)
    static let header = Color(red: 10/255, green: 10/255, blue: 10/255)
    static let rowSelected = Color(red: 42/255, green: 42/255, blue: 42/255)
    static let divider = Color(red: 34/255, green: 34/255, blue: 34/255)
    static let muted = Color(red: 136/255, green: 136/255, blue: 136/255)
}

struct ScaleButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 1.18 : 1.0).animation(.easeOut(duration: 0.18), value: configuration.isPressed)
            .apixFocusEffect(cornerRadius: 40)
    }
}

struct PlayerIconButton: View {
    let type: PlayerIconType
    let size: CGFloat
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            ZStack {
                Circle().fill(Color.clear).frame(width: size, height: size)
                PlayerIconPath(type: type)
                    .stroke(Color.white, style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round))
                    .frame(width: size * 0.65, height: size * 0.65)
            }.contentShape(Circle())
        }.buttonStyle(ScaleButtonStyle())
    }
}

struct PlayerImageButton: View {
    let systemName: String
    let size: CGFloat
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            ZStack {
                Circle().fill(Color.clear).frame(width: size, height: size)
                Image(systemName: systemName).font(.system(size: size * 0.6, weight: .regular)).foregroundColor(.white)
            }.contentShape(Circle())
        }.buttonStyle(ScaleButtonStyle())
    }
}

/// Android `CinematicProgressBar`: 3.5pt track, buffered layer, red progress, white thumb.
struct CinematicProgressBar: View {
    let position: Double
    let buffered: Double
    let duration: Double
    let onSeek: (Double) -> Void
    @State private var dragValue: Double?

    var body: some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width)
            let progress = duration > 0 ? min(1, max(0, position / duration)) : 0
            let bufferedProgress = duration > 0 ? min(1, max(0, buffered / duration)) : 0
            let shown = dragValue ?? progress
            let thumb: CGFloat = dragValue == nil ? 12 : 16
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 2).fill(Color.white.opacity(0.2)).frame(height: 3.5)
                if bufferedProgress > 0 {
                    RoundedRectangle(cornerRadius: 2).fill(Color.white.opacity(0.35)).frame(width: width * bufferedProgress, height: 3.5)
                }
                RoundedRectangle(cornerRadius: 2).fill(PlayerPalette.red).frame(width: width * shown, height: 3.5)
                Circle().fill(Color.white).frame(width: thumb, height: thumb)
                    .shadow(color: .black.opacity(0.4), radius: 2)
                    .offset(x: min(width - thumb, max(0, width * shown - thumb / 2)))
            }
            .frame(height: geo.size.height)
            .contentShape(Rectangle())
            #if os(tvOS)
            // Siri Remote: focus the bar, then left/right seeks 10 seconds.
            .focusable()
            .onMoveCommand { direction in
                guard duration > 0 else { return }
                let step = 10 / duration
                switch direction {
                case .left: onSeek(max(0, progress - step))
                case .right: onSeek(min(1, progress + step))
                default: break
                }
            }
            #else
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { g in if duration > 0 { dragValue = min(1, max(0, g.location.x / width)) } }
                    .onEnded { g in
                        if duration > 0 { onSeek(min(1, max(0, g.location.x / width))) }
                        dragValue = nil
                    }
            )
            #endif
        }
        .frame(height: 28)
    }
}

/// Outlined subtitle text like Android's SubtitleView edge type outline.
struct OutlinedSubtitleText: View {
    let text: String
    let fontSize: CGFloat
    let color: Color
    var body: some View {
        let base = Text(text).font(.system(size: fontSize, weight: .medium))
        ZStack {
            ForEach(0..<8, id: \.self) { i in
                let angle = Double(i) * .pi / 4
                base.foregroundColor(.black).offset(x: cos(angle) * 1.5, y: sin(angle) * 1.5)
            }
            base.foregroundColor(color)
        }
        .multilineTextAlignment(.center)
        .lineSpacing(fontSize * 0.2)
    }
}

// MARK: - Dialog shell

private struct PlayerDialogShell<Content: View>: View {
    @Binding var isPresented: Bool
    var widthFraction: CGFloat = 0.45
    var heightFraction: CGFloat = 0.85
    var fitContent = false
    @ViewBuilder let content: () -> Content

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black.opacity(0.5).ignoresSafeArea().onTapGesture { isPresented = false }
                VStack(spacing: 0) { content() }
                    .frame(width: max(300, geo.size.width * widthFraction))
                    .frame(maxHeight: geo.size.height * heightFraction)
                    .fixedSize(horizontal: false, vertical: fitContent)
                    .background(PlayerPalette.dialog)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .shadow(color: .black.opacity(0.45), radius: 18, x: 0, y: 8)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .ignoresSafeArea()
        .transition(.opacity)
    }
}

private struct DialogCloseButton: View {
    var title = "إغلاق"
    let action: () -> Void
    var body: some View {
        VStack(spacing: 0) {
            Rectangle().fill(PlayerPalette.divider).frame(height: 1)
            // Whole row is tappable (with .plain only the glyphs were hit-testable).
            Button(action: action) {
                Text(title).foregroundColor(PlayerPalette.gold).font(.system(size: 14, weight: .bold))
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .contentShape(Rectangle())
            }
            .apixPlainButton()
            .contentShape(Rectangle())
        }
    }
}

private struct DialogTabs: View {
    let tabs: [String]
    @Binding var selected: Int
    var onTap: ((Int) -> Bool)? = nil
    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(Array(tabs.enumerated()), id: \.offset) { index, title in
                    Button {
                        if onTap?(index) == true { return }
                        selected = index
                    } label: {
                        VStack(spacing: 6) {
                            Text(title).font(.system(size: 14, weight: .bold)).foregroundColor(selected == index ? PlayerPalette.gold : PlayerPalette.muted).lineLimit(1)
                            RoundedRectangle(cornerRadius: 1).fill(selected == index ? PlayerPalette.gold : Color.clear).frame(width: 32, height: 2)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .contentShape(Rectangle())
                    }.apixPlainButton()
                }
            }
            .padding(.top, 8)
            .background(PlayerPalette.header)
            Rectangle().fill(PlayerPalette.divider).frame(height: 1)
        }
    }
}

struct APiXDialog<Content: View>: View {
    let title: String
    @Binding var isPresented: Bool
    var closeTitle = "إغلاق"
    @ViewBuilder let content: () -> Content

    var body: some View {
        PlayerDialogShell(isPresented: $isPresented, heightFraction: 0.85) {
            Text(title).foregroundColor(PlayerPalette.gold).font(.system(size: 16, weight: .bold))
                .frame(maxWidth: .infinity, alignment: .leading).padding(16)
            Rectangle().fill(PlayerPalette.divider).frame(height: 1)
            ScrollView { VStack(spacing: 4) { content() }.padding(8) }
            DialogCloseButton(title: closeTitle) { isPresented = false }
        }
    }
}

struct APiXDialogRow: View {
    let title: String
    let subtitle: String?
    let isSelected: Bool
    let icon: String?
    let action: () -> Void

    init(title: String, subtitle: String? = nil, isSelected: Bool, icon: String? = nil, action: @escaping () -> Void) {
        self.title = title
        self.subtitle = subtitle
        self.isSelected = isSelected
        self.icon = icon
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                if let icon {
                    Image(systemName: icon).foregroundColor(isSelected ? PlayerPalette.gold : .white.opacity(0.7)).font(.system(size: 16))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundColor(isSelected ? PlayerPalette.gold : .white).font(.system(size: 13, weight: isSelected ? .bold : .regular)).lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle).foregroundColor(.white.opacity(0.65)).font(.system(size: 11)).lineLimit(1)
                    }
                }
                Spacer()
                if isSelected {
                    Image(systemName: "checkmark.circle.fill").foregroundColor(PlayerPalette.gold).font(.system(size: 18))
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(isSelected ? PlayerPalette.rowSelected : Color.clear)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .contentShape(Rectangle())
        }
        .apixPlainButton()
    }
}

struct PlayerDialogRowModel: Identifiable {
    let id = UUID()
    let title: String
    let subtitle: String?
    let isSelected: Bool
    let action: () -> Void
}

/// Android `TrackSelectionDialog`: tabs "الجودة | الصوت".
struct PlayerTabbedDialog: View {
    let tabs: [String]
    @Binding var isPresented: Bool
    let rows: (Int) -> [PlayerDialogRowModel]
    @State private var selected = 0

    var body: some View {
        PlayerDialogShell(isPresented: $isPresented, heightFraction: 0.65) {
            DialogTabs(tabs: tabs, selected: $selected)
            ScrollView {
                VStack(spacing: 4) {
                    ForEach(rows(selected)) { row in
                        APiXDialogRow(title: row.title, subtitle: row.subtitle, isSelected: row.isSelected, action: row.action)
                    }
                }
                .padding(.horizontal, 8).padding(.vertical, 4)
            }
            DialogCloseButton { isPresented = false }
        }
    }
}

/// Android `AudioSourceDialog`: tabs "مصدر صوت | إعدادات" (the second opens speed).
struct PlayerAudioSourceDialog: View {
    let sources: [PlayerAudioSource]
    let currentIndex: Int
    @Binding var isPresented: Bool
    let onSelect: (Int) -> Void
    let onOriginal: () -> Void
    let onOpenSpeed: () -> Void
    @State private var tab = 0

    var body: some View {
        PlayerDialogShell(isPresented: $isPresented, heightFraction: 0.85) {
            DialogTabs(tabs: ["مصدر صوت", "إعدادات"], selected: $tab, onTap: { index in
                if index == 1 { onOpenSpeed(); return true }
                return false
            })
            ScrollView {
                VStack(spacing: 2) {
                    APiXDialogRow(title: "الصوت الأصلي", isSelected: currentIndex < 0, icon: "speaker.wave.2.fill", action: onOriginal)
                    ForEach(Array(sources.enumerated()), id: \.offset) { index, source in
                        APiXDialogRow(title: source.name.isEmpty ? "Audio" : source.name, isSelected: index == currentIndex, icon: "music.note") { onSelect(index) }
                    }
                }.padding(8)
            }
            DialogCloseButton { isPresented = false }
        }
    }
}

/// Android `AudioSpeedDialog`: 0.25x – 3.0x in 0.05 steps with reset.
struct PlayerSpeedDialog: View {
    @State var speed: Float
    @Binding var isPresented: Bool
    let onChange: (Float) -> Void

    init(speed: Float, isPresented: Binding<Bool>, onChange: @escaping (Float) -> Void) {
        _speed = State(initialValue: speed)
        _isPresented = isPresented
        self.onChange = onChange
    }

    var body: some View {
        PlayerDialogShell(isPresented: $isPresented, widthFraction: 0.7, heightFraction: 0.9, fitContent: true) {
            Text("سرعة مصدر الصوت").foregroundColor(PlayerPalette.gold).font(.system(size: 16, weight: .bold))
                .frame(maxWidth: .infinity, alignment: .leading).padding(16)
            Rectangle().fill(PlayerPalette.divider).frame(height: 1)
            VStack(spacing: 0) {
                Text(String(format: "%.2fx", speed)).font(.system(size: 26, weight: .bold)).foregroundColor(.white).frame(maxWidth: .infinity)
                Spacer().frame(height: 20)
                #if os(tvOS)
                // tvOS has no Slider: step the speed with the remote.
                HStack(spacing: 24) {
                    Button { speed = max(0.25, speed - 0.25); onChange(speed) } label: {
                        Image(systemName: "minus").font(.system(size: 22, weight: .bold)).foregroundColor(.white).frame(width: 70, height: 50)
                    }.apixPlainButton()
                    Button { speed = min(3.0, speed + 0.25); onChange(speed) } label: {
                        Image(systemName: "plus").font(.system(size: 22, weight: .bold)).foregroundColor(.white).frame(width: 70, height: 50)
                    }.apixPlainButton()
                }
                #else
                Slider(value: Binding(get: { Double(speed) }, set: { v in
                    let snapped = Float((v / 0.05).rounded() * 0.05)
                    speed = min(3.0, max(0.25, snapped))
                    onChange(speed)
                }), in: 0.25...3.0, step: 0.05)
                .tint(PlayerPalette.gold)
                #endif
                Spacer().frame(height: 8)
                HStack {
                    Text("0.25x").font(.system(size: 11)).foregroundColor(PlayerPalette.muted)
                    Spacer()
                    Text("3.0x").font(.system(size: 11)).foregroundColor(PlayerPalette.muted)
                }
                Spacer().frame(height: 20)
                Button { speed = 1.0; onChange(1.0) } label: {
                    Text("إعادة الضبط الطبيعي (1x)").font(.system(size: 13)).foregroundColor(Color(white: 0.667))
                        .frame(maxWidth: .infinity).padding(.vertical, 10).contentShape(Rectangle())
                }.apixPlainButton()
            }
            .padding(20)
            DialogCloseButton { isPresented = false }
        }
    }
}

// MARK: - Subtitle dialog (languages → tracks, plus customise tab)

struct PlayerSubtitleDialog: View {
    let external: [PlayerSubtitleTrack]
    let embedded: [PlayerMediaOption]
    let activeKey: String?
    let appearance: SubtitleAppearanceIOS
    let delay: Double
    @Binding var isPresented: Bool
    let onOff: () -> Void
    let onExternal: (Int) -> Void
    let onEmbedded: (Int) -> Void
    let onAppearance: (SubtitleAppearanceIOS) -> Void
    let onDelay: (Double) -> Void
    /// "إضافة ترجمة خارجية +": a direct link or an imported file, selected right away.
    var onAddExternal: ((PlayerSubtitleTrack) -> Void)? = nil

    @State private var tab = 0
    @State private var language: String?
    @State private var addOpen = false
    @State private var linkMode = false
    @State private var link = ""
    @State private var adding = false
    @State private var addError: String?
    @State private var importing = false

    private struct Entry { let key: String; let lang: String; let source: String; let select: () -> Void }

    private var entries: [Entry] {
        var out: [Entry] = []
        for (i, t) in external.enumerated() {
            out.append(Entry(key: "ext:\(i)", lang: normalize(t.languageCode), source: t.name, select: { onExternal(i) }))
        }
        for (i, e) in embedded.enumerated() {
            out.append(Entry(key: "emb:\(i)", lang: normalize(e.languageCode), source: "مدمجة • \(e.name)", select: { onEmbedded(i) }))
        }
        return out
    }

    private struct LangGroup: Identifiable { let id: String; let entries: [Entry] }

    private var groups: [LangGroup] {
        var order: [String] = []
        var map: [String: [Entry]] = [:]
        for e in entries {
            if map[e.lang] == nil { order.append(e.lang) }
            map[e.lang, default: []].append(e)
        }
        let rank: (String) -> Int = { $0 == "ar" ? 0 : ($0 == "en" ? 1 : 2) }
        return order.sorted { rank($0) < rank($1) }.map { LangGroup(id: $0, entries: map[$0] ?? []) }
    }

    private func normalize(_ code: String) -> String {
        let c = code.lowercased()
        if c.hasPrefix("ar") || c.contains("arab") { return "ar" }
        if c.hasPrefix("en") || c.contains("eng") { return "en" }
        return c.isEmpty ? "und" : String(c.prefix(2))
    }

    private func languageName(_ code: String) -> String {
        switch code {
        case "ar": return "العربية"
        case "en": return "English"
        case "und": return "غير محددة"
        default: return Locale(identifier: "ar").localizedString(forLanguageCode: code) ?? code.uppercased()
        }
    }

    private func countLabel(_ n: Int) -> String {
        switch n {
        case 1: return "ترجمة واحدة"
        case 2: return "ترجمتان"
        case 3...10: return "\(n) ترجمات"
        default: return "\(n) ترجمة"
        }
    }

    var body: some View {
        PlayerDialogShell(isPresented: $isPresented, heightFraction: 0.85) {
            if tab == 0, let lang = language {
                Button { withAnimation(.easeInOut(duration: 0.22)) { language = nil } } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "chevron.left").foregroundColor(.white)
                        Text(languageName(lang)).font(.system(size: 16, weight: .bold)).foregroundColor(.white)
                        Spacer()
                    }
                    .padding(.horizontal, 16).padding(.vertical, 14)
                    .background(PlayerPalette.header)
                    .contentShape(Rectangle())
                }.apixPlainButton()
                Rectangle().fill(PlayerPalette.divider).frame(height: 1)
            } else {
                DialogTabs(tabs: ["الترجمات", "تخصيص"], selected: $tab, onTap: { index in
                    if index == 1 { language = nil }
                    return false
                })
            }

            ScrollView {
                VStack(spacing: 2) {
                    if tab == 1 {
                        customisation
                    } else if let lang = language {
                        let list = groups.first(where: { $0.id == lang })?.entries ?? []
                        ForEach(Array(list.enumerated()), id: \.offset) { index, e in
                            APiXDialogRow(title: "\(languageName(lang)) \(index + 1)", subtitle: e.source, isSelected: e.key == activeKey, icon: "captions.bubble") { e.select() }
                        }
                        .transition(.move(edge: .trailing).combined(with: .opacity))
                    } else {
                        if onAddExternal != nil { addExternalSection }
                        APiXDialogRow(title: "إيقاف الترجمة", isSelected: activeKey == nil, icon: "xmark") { onOff() }
                        ForEach(groups) { group in
                            Button { withAnimation(.easeInOut(duration: 0.22)) { language = group.id } } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: "globe").foregroundColor(group.entries.contains(where: { $0.key == activeKey }) ? PlayerPalette.gold : .white.opacity(0.7))
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(languageName(group.id)).font(.system(size: 14, weight: .bold))
                                            .foregroundColor(group.entries.contains(where: { $0.key == activeKey }) ? PlayerPalette.gold : .white)
                                        Text(countLabel(group.entries.count)).font(.system(size: 11)).foregroundColor(.white.opacity(0.6))
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundColor(.white.opacity(0.5))
                                }
                                .padding(.horizontal, 14).padding(.vertical, 12)
                                .background(group.entries.contains(where: { $0.key == activeKey }) ? PlayerPalette.rowSelected : Color.clear)
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                                .contentShape(Rectangle())
                            }.apixPlainButton()
                        }
                    }
                }
                .padding(8)
            }
            DialogCloseButton { isPresented = false }
        }
        #if os(iOS)
        // Files app picker: the system grants access to the chosen file only (iOS has no
        // general storage permission to ask for).
        .fileImporter(isPresented: $importing, allowedContentTypes: [.item], allowsMultipleSelection: false) { result in
            guard case .success(let urls) = result, let url = urls.first else { return }
            adding = true; addError = nil
            Task {
                let track = await ExternalSubtitleImportIOS.fromFile(url)
                await MainActor.run { finishAdd(track) }
            }
        }
        #endif
    }

    private func finishAdd(_ track: PlayerSubtitleTrack?) {
        adding = false
        guard let track else { addError = "تعذر قراءة ملف الترجمة، تأكد أنه SRT أو VTT أو ASS"; return }
        addOpen = false; linkMode = false; link = ""; addError = nil
        onAddExternal?(track)
    }

    private func submitLink() {
        let value = link.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, !adding else { return }
        adding = true; addError = nil
        Task {
            let track = await ExternalSubtitleImportIOS.fromLink(value)
            await MainActor.run { finishAdd(track) }
        }
    }

    @ViewBuilder private var addExternalSection: some View {
        Button { withAnimation(.easeInOut(duration: 0.2)) { addOpen.toggle(); linkMode = false } } label: {
            HStack {
                Text("إضافة ترجمة خارجية +").font(.system(size: 15, weight: .bold)).foregroundColor(PlayerPalette.gold)
                Spacer()
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .contentShape(Rectangle())
        }.apixPlainButton()
        if addOpen {
            VStack(spacing: 2) {
                APiXDialogRow(title: "إضافة رابط مباشر", isSelected: false, icon: "link") { linkMode.toggle() }
                if linkMode {
                    HStack(spacing: 8) {
                        TextField("https://…/subtitle.srt", text: $link)
                            .textFieldStyle(.plain)
                            .foregroundColor(.white)
                            .autocorrectionDisabled(true)
                            #if os(iOS)
                            .textInputAutocapitalization(.never)
                            .keyboardType(.URL)
                            #endif
                            .onSubmit { submitLink() }
                            .padding(.horizontal, 12).padding(.vertical, 10)
                            .background(Color.white.opacity(0.06))
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                        Button(action: submitLink) {
                            Text("تشغيل").font(.system(size: 13, weight: .bold)).foregroundColor(.black)
                                .padding(.horizontal, 14).padding(.vertical, 10)
                                .background(PlayerPalette.gold)
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                        }.apixPlainButton()
                    }
                    .padding(.horizontal, 6).padding(.vertical, 4)
                }
                #if os(iOS)
                APiXDialogRow(title: "استيراد ملف ترجمة", isSelected: false, icon: "doc.badge.plus") { if !adding { importing = true } }
                #endif
                if adding {
                    HStack(spacing: 8) {
                        ProgressView().tint(PlayerPalette.gold)
                        Text("جاري إضافة الترجمة…").font(.system(size: 12)).foregroundColor(.white.opacity(0.7))
                        Spacer()
                    }.padding(10)
                }
                if let addError {
                    Text(addError).font(.system(size: 12)).foregroundColor(PlayerPalette.mediumRed)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(10)
                }
            }
            .padding(.leading, 14)
        }
    }

    @ViewBuilder private var customisation: some View {
        sectionTitle("لون الترجمة")
        choice("أبيض", appearance.color == SubtitleAppearanceIOS.white) { var a = appearance; a.color = SubtitleAppearanceIOS.white; onAppearance(a) }
        choice("أصفر", appearance.color == SubtitleAppearanceIOS.yellow) { var a = appearance; a.color = SubtitleAppearanceIOS.yellow; onAppearance(a) }
        choice("أخضر", appearance.color == SubtitleAppearanceIOS.green) { var a = appearance; a.color = SubtitleAppearanceIOS.green; onAppearance(a) }
        choice("أزرق فاتح", appearance.color == SubtitleAppearanceIOS.cyan) { var a = appearance; a.color = SubtitleAppearanceIOS.cyan; onAppearance(a) }
        choice("خلفية خلف الكتابة", appearance.background) { var a = appearance; a.background.toggle(); onAppearance(a) }
        sectionTitle("سواد الخلفية: \(appearance.opacity)%")
        HStack(spacing: 4) {
            choice("−", false) { var a = appearance; a.opacity = max(0, a.opacity - 10); onAppearance(a) }
            choice("+", false) { var a = appearance; a.opacity = min(100, a.opacity + 10); onAppearance(a) }
        }
        sectionTitle("حجم الترجمة: \(appearance.size)%")
        HStack(spacing: 4) {
            choice("−", false) { var a = appearance; a.size = max(50, a.size - 10); onAppearance(a) }
            choice("+", false) { var a = appearance; a.size = min(200, a.size + 10); onAppearance(a) }
        }
        sectionTitle("موضع الترجمة: \(appearance.position)%")
        HStack(spacing: 4) {
            choice("رفع ↑", false) { var a = appearance; a.position = min(45, a.position + 2); onAppearance(a) }
            choice("خفض ↓", false) { var a = appearance; a.position = max(0, a.position - 2); onAppearance(a) }
        }
        sectionTitle("تأخير الترجمة: \(Int((delay * 1000).rounded()))ms")
        HStack(spacing: 4) {
            choice("−1 ث", false) { onDelay(delay - 1) }
            choice("−0.25 ث", false) { onDelay(delay - 0.25) }
            choice("+0.25 ث", false) { onDelay(delay + 0.25) }
            choice("+1 ث", false) { onDelay(delay + 1) }
        }
        choice("إعادة ضبط التأخير", delay == 0) { onDelay(0) }
        choice("استعادة الافتراضي", false) { onAppearance(SubtitleAppearanceIOS()) }
    }

    private func sectionTitle(_ text: String) -> some View {
        Text(text).foregroundColor(PlayerPalette.gold).font(.system(size: 14)).frame(maxWidth: .infinity, alignment: .leading).padding(10)
    }

    private func choice(_ title: String, _ selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title).font(.system(size: 13, weight: selected ? .bold : .regular)).foregroundColor(selected ? PlayerPalette.gold : .white).lineLimit(1)
                Spacer(minLength: 0)
                if selected { Image(systemName: "checkmark.circle.fill").foregroundColor(PlayerPalette.gold) }
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity)
            .background(selected ? PlayerPalette.rowSelected : Color.white.opacity(0.04))
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .contentShape(Rectangle())
        }.apixPlainButton()
    }
}

// MARK: - Channels drawer (Android: slides in from the side with the package's channels)

struct PlayerChannelsDrawer: View {
    let channels: [Channel]
    let currentID: String
    @Binding var isPresented: Bool
    let onSelect: (Channel) -> Void

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .trailing) {
                Color.black.opacity(0.5).ignoresSafeArea().onTapGesture { withAnimation { isPresented = false } }
                VStack(spacing: 0) {
                    Text("القنوات").font(.system(size: 18, weight: .bold)).foregroundColor(.white)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(16)
                    Rectangle().fill(PlayerPalette.divider).frame(height: 1)
                    ScrollViewReader { proxy in
                        ScrollView {
                            LazyVStack(spacing: 6) {
                                ForEach(channels) { ch in
                                    Button { onSelect(ch) } label: {
                                        HStack(spacing: 12) {
                                            AsyncImage(url: URL(string: ch.imageUrl ?? "")) { img in
                                                img.resizable().scaledToFit()
                                            } placeholder: {
                                                Image(systemName: "tv").foregroundColor(.white.opacity(0.5))
                                            }
                                            .frame(width: 56, height: 36)
                                            .background(Color.white.opacity(0.06))
                                            .clipShape(RoundedRectangle(cornerRadius: 6))
                                            Text(ch.name).font(.system(size: 14, weight: ch.id == currentID ? .bold : .regular))
                                                .foregroundColor(ch.id == currentID ? PlayerPalette.gold : .white).lineLimit(1)
                                            Spacer()
                                            if ch.id == currentID {
                                                Image(systemName: "play.fill").foregroundColor(PlayerPalette.gold).font(.system(size: 12))
                                            }
                                        }
                                        .padding(10)
                                        .background(ch.id == currentID ? PlayerPalette.rowSelected : Color.clear)
                                        .clipShape(RoundedRectangle(cornerRadius: 8))
                                        .contentShape(Rectangle())
                                    }
                                    .apixPlainButton()
                                    .id(ch.id)
                                }
                            }.padding(8)
                        }
                        .onAppear { proxy.scrollTo(currentID, anchor: .center) }
                    }
                }
                .frame(width: min(360, geo.size.width * 0.4))
                .frame(maxHeight: .infinity)
                .background(PlayerPalette.dialog.opacity(0.97))
                .transition(.move(edge: .trailing))
            }
        }
        .ignoresSafeArea()
    }
}

// MARK: - Outline icons (same paths as Android's PlayerIcons)

struct PlayerIconPath: Shape {
    let type: PlayerIconType
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let sx = rect.width / 24.0
        let sy = rect.height / 24.0
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * sx, y: y * sy) }
        switch type {
        case .play:
            path.move(to: p(8, 6)); path.addLine(to: p(8, 18)); path.addLine(to: p(18, 12)); path.closeSubpath()
        case .pause:
            path.addRoundedRect(in: CGRect(origin: p(6, 5), size: CGSize(width: 4 * sx, height: 14 * sy)), cornerSize: CGSize(width: 1.5 * sx, height: 1.5 * sy))
            path.addRoundedRect(in: CGRect(origin: p(14, 5), size: CGSize(width: 4 * sx, height: 14 * sy)), cornerSize: CGSize(width: 1.5 * sx, height: 1.5 * sy))
        case .forward:
            path.move(to: p(4, 7)); path.addLine(to: p(11, 12)); path.addLine(to: p(4, 17)); path.closeSubpath()
            path.move(to: p(12, 7)); path.addLine(to: p(19, 12)); path.addLine(to: p(12, 17)); path.closeSubpath()
        case .rewind:
            path.move(to: p(20, 7)); path.addLine(to: p(13, 12)); path.addLine(to: p(20, 17)); path.closeSubpath()
            path.move(to: p(12, 7)); path.addLine(to: p(5, 12)); path.addLine(to: p(12, 17)); path.closeSubpath()
        case .back:
            path.move(to: p(19, 12)); path.addLine(to: p(5, 12)); path.move(to: p(12, 19)); path.addLine(to: p(5, 12)); path.addLine(to: p(12, 5))
        case .resize:
            path.move(to: p(15, 3)); path.addLine(to: p(21, 3)); path.addLine(to: p(21, 9))
            path.move(to: p(9, 21)); path.addLine(to: p(3, 21)); path.addLine(to: p(3, 15))
            path.move(to: p(21, 3)); path.addLine(to: p(14, 10))
            path.move(to: p(3, 21)); path.addLine(to: p(10, 14))
        case .server:
            // Cast outline
            path.move(to: p(2, 8)); path.addLine(to: p(2, 6)); path.addQuadCurve(to: p(4, 4), control: p(2, 4)); path.addLine(to: p(20, 4)); path.addQuadCurve(to: p(22, 6), control: p(22, 4)); path.addLine(to: p(22, 18)); path.addQuadCurve(to: p(20, 20), control: p(22, 20)); path.addLine(to: p(14, 20))
            path.move(to: p(2, 12)); path.addQuadCurve(to: p(10, 20), control: p(10, 12))
            path.move(to: p(2, 16)); path.addQuadCurve(to: p(6, 20), control: p(6, 16))
            path.move(to: p(2, 20)); path.addLine(to: p(2.01, 20))
        case .pip:
            path.addRoundedRect(in: CGRect(origin: p(2, 4), size: CGSize(width: 20 * sx, height: 16 * sy)), cornerSize: CGSize(width: 2 * sx, height: 2 * sy))
            path.addRoundedRect(in: CGRect(origin: p(12, 12), size: CGSize(width: 7 * sx, height: 5 * sy)), cornerSize: CGSize(width: 1 * sx, height: 1 * sy))
        case .settings:
            path.addEllipse(in: CGRect(origin: p(9, 9), size: CGSize(width: 6 * sx, height: 6 * sy)))
            let center = p(12, 12)
            let outer = 9.5 * sx, inner = 7.2 * sx
            for i in 0..<16 {
                let angle = Double(i) * .pi / 8 - .pi / 16
                let r = i % 2 == 0 ? outer : inner
                let pt = CGPoint(x: center.x + CGFloat(cos(angle)) * r, y: center.y + CGFloat(sin(angle)) * r)
                if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
                let angle2 = angle + .pi / 8 * 0.6
                let pt2 = CGPoint(x: center.x + CGFloat(cos(angle2)) * r, y: center.y + CGFloat(sin(angle2)) * r)
                path.addLine(to: pt2)
            }
            path.closeSubpath()
        }
        return path
    }
}


// MARK: - External subtitles (link / file), same flow as Android ExternalSubtitleImport.kt

enum ExternalSubtitleImportIOS {
    private static func decode(_ data: Data) -> String? {
        if let t = String(data: data, encoding: .utf8) { return t }
        let cp1256 = CFStringConvertEncodingToNSStringEncoding(CFStringConvertIANACharSetNameToEncoding("windows-1256" as CFString))
        if let t = String(data: data, encoding: String.Encoding(rawValue: cp1256)) { return t }
        return String(data: data, encoding: .isoLatin1)
    }

    private static func looksLikeSubtitle(_ text: String) -> Bool {
        let head = String(text.prefix(4000))
        if head.uppercased().contains("WEBVTT") || head.contains("[Script Info]") { return true }
        return head.range(of: #"\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->"#, options: .regularExpression) != nil
    }

    private static func language(_ text: String) -> String {
        let sample = text.prefix(6000)
        var arabic = 0, latin = 0
        for u in sample.unicodeScalars {
            if (0x0600...0x06FF).contains(u.value) { arabic += 1 }
            else if (0x41...0x5A).contains(u.value) || (0x61...0x7A).contains(u.value) { latin += 1 }
        }
        // Only Arabic / English groups are shown, so anything else is listed with English.
        return arabic > 20 && arabic * 3 > latin ? "ar" : "en"
    }

    /// Saves a UTF-8 copy in the app's temporary folder; the player reads file:// tracks.
    private static func save(_ data: Data, name: String) -> PlayerSubtitleTrack? {
        guard let text = decode(data), looksLikeSubtitle(text) else { return nil }
        let lower = name.lowercased()
        let ext = text.uppercased().hasPrefix("WEBVTT") || lower.hasSuffix(".vtt") ? "vtt" : (lower.hasSuffix(".ass") || lower.hasSuffix(".ssa") ? "ass" : "srt")
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("external_subtitles", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let file = dir.appendingPathComponent("sub_\(Int(Date().timeIntervalSince1970 * 1000)).\(ext)")
        guard (try? text.data(using: .utf8)?.write(to: file)) != nil else { return nil }
        let display = String((name.components(separatedBy: "/").last ?? name).components(separatedBy: "?").first?.prefix(40) ?? "ملف ترجمة")
        return PlayerSubtitleTrack(name: "ترجمة مضافة • \(display)", url: file.absoluteString, languageCode: language(text),
                                   mimeType: ext == "vtt" ? "text/vtt" : "application/x-subrip")
    }

    static func fromFile(_ url: URL) async -> PlayerSubtitleTrack? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url), !data.isEmpty, data.count < 15_000_000 else { return nil }
        return save(data, name: url.lastPathComponent)
    }

    static func fromLink(_ link: String) async -> PlayerSubtitleTrack? {
        guard let url = URL(string: link), let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 30)
        request.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        if let result = try? await URLSession.shared.data(for: request),
           let http = result.1 as? HTTPURLResponse, 200..<300 ~= http.statusCode,
           let track = save(result.0, name: url.lastPathComponent) {
            return track
        }
        // Could not pre-read it (compressed / unusual server): stream the link directly.
        return PlayerSubtitleTrack(name: "ترجمة مضافة • رابط مباشر", url: link, languageCode: "ar")
    }
}
