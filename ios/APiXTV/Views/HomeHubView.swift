import SwiftUI
import UIKit

/// Port of Android `ui/Home/Home.kt` (HomeScreen): background art, clock + date, bell and
/// profile buttons, the APiX logo and three tiles (Live, Movies & Series, Settings).
/// iPhone portrait uses the stacked wide tiles; iPad (treated as a TV screen, like Android TV)
/// and landscape use the three poster tiles side by side.
struct HomeHubView: View {
    let onLive: () -> Void
    let onMovies: () -> Void
    let onSettings: () -> Void
    /// Opens the manual "code / link" screen (VIP code or a stream URL with headers).
    var onCode: (() -> Void)? = nil

    @Environment(\.horizontalSizeClass) private var hSize
    @EnvironmentObject private var appModel: AppViewModel
    @ObservedObject private var notifications = AppNotificationsIOS.shared
    @State private var now = Date()
    @State private var showProfile = false
    @State private var showNotifications = false
    private let clock = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    static let gold = Color(red: 1.0, green: 0xC9 / 255.0, blue: 0x4A / 255.0)
    static let goldDark = Color(red: 0x6E / 255.0, green: 0x4D / 255.0, blue: 0x13 / 255.0)
    static let tileFill = Color(red: 0x0B / 255.0, green: 0x09 / 255.0, blue: 0x06 / 255.0)
    static let subtitleColor = Color(red: 0xCF / 255.0, green: 0xC6 / 255.0, blue: 0xB4 / 255.0)

    private var tiles: [HubTile] {
        [
            HubTile(title: "بث مباشر", subtitle: "جميع القنوات المباشرة وأقوى البطولات", image: "HomeLive", action: onLive),
            HubTile(title: "أفلام ومسلسلات", subtitle: "أحدث الأفلام العالمية والمسلسلات", image: "HomeMovies", action: onMovies),
            HubTile(title: "الإعدادات", subtitle: "الحساب والسيرفر وتخصيص التطبيق", image: "HomeSettings", action: onSettings),
        ]
    }

    var body: some View {
        GeometryReader { geo in
            // Landscape (iPhone or iPad) uses the three poster tiles side by side, like Android
            // TV. iPad PORTRAIT is tall and narrow: three posters there were squeezed, so it uses
            // the stacked wide tiles, larger and centred.
            let tvLayout = geo.size.width > geo.size.height
            let padPortrait = !tvLayout && hSize == .regular
            VStack(spacing: 0) {
                topBar
                Spacer().frame(height: tvLayout ? 8 : 28)
                ApixHubLogo(big: !tvLayout)
                Spacer().frame(height: tvLayout ? 18 : 28)
                if tvLayout {
                    HStack(spacing: 22) {
                        ForEach(tiles) { tile in
                            HubPosterTile(tile: tile).frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                    }
                    .padding(.vertical, geo.size.height * 0.02)
                    .frame(maxHeight: .infinity)
                } else {
                    VStack(spacing: padPortrait ? 22 : 14) {
                        ForEach(tiles) { tile in HubWideTile(tile: tile).frame(maxHeight: .infinity) }
                    }
                    .frame(maxWidth: padPortrait ? 640 : .infinity, maxHeight: .infinity)
                    .frame(maxWidth: .infinity)
                }
                Spacer().frame(height: 10)
                Text("كل ما تحب .. في مكان واحد")
                    .font(.system(size: 12))
                    .foregroundStyle(Color(red: 0xBF / 255.0, green: 0xA9 / 255.0, blue: 0x78 / 255.0))
            }
            .padding(.horizontal, tvLayout ? 40 : (padPortrait ? 48 : 16))
            .padding(.vertical, tvLayout ? 20 : (padPortrait ? 32 : 18))
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .background(
            ZStack {
                Color.black
                Image("HomeBg").resizable().scaledToFill()
                    .frame(maxWidth: .infinity, maxHeight: .infinity).clipped()
                LinearGradient(colors: [Color.black.opacity(0.6), Color.black.opacity(0.33), Color.black.opacity(0.93)],
                               startPoint: .top, endPoint: .bottom)
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        )
        .environment(\.layoutDirection, .rightToLeft)
        .onReceive(clock) { now = $0 }
        .sheet(isPresented: $showProfile) { HubProfileSheet().environmentObject(appModel).preferredColorScheme(.dark) }
        .sheet(isPresented: $showNotifications) { HubNotificationsSheet().preferredColorScheme(.dark) }
    }

    private var topBar: some View {
        HStack {
            VStack(alignment: .leading, spacing: 0) {
                Text(Self.timeFormatter.string(from: now))
                    .font(.system(size: 20, weight: .bold)).foregroundStyle(.white)
                Text(Self.dateFormatter.string(from: now))
                    .font(.system(size: 12))
                    .foregroundStyle(Color(red: 0xD9 / 255.0, green: 0xC7 / 255.0, blue: 0x9B / 255.0))
            }
            Spacer()
            if let onCode {
                HubRoundIcon(systemName: "key.fill", action: onCode)
                Spacer().frame(width: 12)
            }
            HubRoundIcon(systemName: "bell.fill") { showNotifications = true }
                .overlay(alignment: .topTrailing) {
                    if notifications.unreadCount > 0 {
                        Text("\(min(notifications.unreadCount, 9))")
                            .font(.system(size: 11, weight: .black)).foregroundStyle(.white)
                            .frame(width: 18, height: 18).background(Circle().fill(Color.red))
                            .allowsHitTesting(false)
                    }
                }
            Spacer().frame(width: 12)
            HubRoundIcon(systemName: "person.fill") { showProfile = true }
        }
    }

    private static let dateFormatter: DateFormatter = {
        let f = DateFormatter(); f.locale = Locale(identifier: "ar"); f.dateFormat = "EEEE، d MMMM"; return f
    }()
    private static let timeFormatter: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "hh:mm a"; return f
    }()
}

struct HubTile: Identifiable {
    var id: String { image }
    let title: String
    let subtitle: String
    let image: String
    let action: () -> Void
}

struct ApixHubLogo: View {
    let big: Bool
    var body: some View {
        VStack(spacing: 0) {
            (Text("AP").foregroundColor(.white) + Text("i").foregroundColor(HomeHubView.gold) + Text("X").foregroundColor(.white))
                .font(.system(size: big ? 56 : 46, weight: .black))
                .kerning(-1)
            LinearGradient(colors: [.clear, HomeHubView.gold, .clear], startPoint: .leading, endPoint: .trailing)
                .frame(width: big ? 120 : 96, height: 3)
                .clipShape(RoundedRectangle(cornerRadius: 2))
        }
        .environment(\.layoutDirection, .leftToRight)
    }
}

private struct HubArrowCircle: View {
    let size: CGFloat
    var body: some View {
        Text("←")
            .font(.system(size: size / 2, weight: .bold))
            .foregroundStyle(HomeHubView.gold)
            .frame(width: size, height: size)
            .background(Circle().fill(Color.black.opacity(0.4)))
            .overlay(Circle().stroke(HomeHubView.gold, lineWidth: 1.5))
    }
}

/// Large poster tile (Android `PosterTile`), used on iPad and in landscape.
struct HubPosterTile: View {
    let tile: HubTile
    var body: some View {
        Button(action: tile.action) {
            ZStack(alignment: .bottom) {
                Color.clear
                GeometryReader { g in
                    Image(tile.image).resizable().scaledToFill().frame(width: g.size.width, height: g.size.height).clipped()
                }
                .allowsHitTesting(false)
                LinearGradient(stops: [.init(color: .clear, location: 0.35), .init(color: Color.black.opacity(0.95), location: 1)],
                               startPoint: .top, endPoint: .bottom)
                VStack(spacing: 0) {
                    Text(tile.title).font(.system(size: 24, weight: .bold)).foregroundStyle(.white)
                    Text(tile.subtitle).font(.system(size: 12)).foregroundStyle(HomeHubView.subtitleColor)
                        .lineLimit(2).multilineTextAlignment(.center)
                    Spacer().frame(height: 10)
                    HubArrowCircle(size: 40)
                }
                .padding(16)
            }
            .background(HomeHubView.tileFill)
            .clipShape(RoundedRectangle(cornerRadius: 24))
            .contentShape(RoundedRectangle(cornerRadius: 24))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(HomeHubView.goldDark, lineWidth: 1))
            .shadow(color: HomeHubView.gold.opacity(0.25), radius: 6)
        }
        .buttonStyle(HubPressStyle())
    }
}

/// Stacked wide tile (Android `WideTile`), used on iPhone portrait. In RTL the text sits on the
/// right and the picture on the left, fading into the tile.
struct HubWideTile: View {
    let tile: HubTile
    var body: some View {
        Button(action: tile.action) {
            // Android weights: text 1, picture 1.15.
            GeometryReader { outer in
                let textWidth = outer.size.width / 2.15
                HStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(tile.title).font(.system(size: 22, weight: .bold)).foregroundStyle(.white)
                            .lineLimit(1).minimumScaleFactor(0.8)
                        Spacer().frame(height: 4)
                        Text(tile.subtitle).font(.system(size: 12)).foregroundStyle(HomeHubView.subtitleColor)
                            .lineLimit(2).multilineTextAlignment(.leading)
                        Spacer().frame(height: 10)
                        HubArrowCircle(size: 34)
                    }
                    .padding(.horizontal, 16)
                    .frame(width: textWidth, alignment: .leading)
                    ZStack {
                        Image(tile.image).resizable().scaledToFill().allowsHitTesting(false)
                            .frame(width: outer.size.width - textWidth, height: outer.size.height).clipped()
                        LinearGradient(colors: [.clear, HomeHubView.tileFill], startPoint: .leading, endPoint: .trailing)
                    }
                    .frame(width: outer.size.width - textWidth, height: outer.size.height)
                }
                .frame(width: outer.size.width, height: outer.size.height)
            }
            .background(HomeHubView.tileFill)
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .contentShape(RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(HomeHubView.goldDark, lineWidth: 1))
            .shadow(color: HomeHubView.gold.opacity(0.25), radius: 6)
        }
        .buttonStyle(HubPressStyle())
    }
}

/// Focus/press feedback similar to the Android gold border on focus.
private struct HubPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .overlay(RoundedRectangle(cornerRadius: 22).stroke(HomeHubView.gold, lineWidth: configuration.isPressed ? 3 : 0))
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
            .apixFocusEffect(cornerRadius: 22)
    }
}

private struct HubRoundIcon: View {
    let systemName: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: 20))
                .foregroundStyle(HomeHubView.gold)
                .frame(width: 46, height: 46)
                .background(Circle().fill(Color.black.opacity(0.67)))
                .overlay(Circle().stroke(HomeHubView.gold.opacity(0.5), lineWidth: 1))
        }
        .apixPlainButton()
    }
}

/// Account details saved when the access code was verified (Android ProfileDialog).
private struct HubProfileSheet: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var appModel: AppViewModel
    var body: some View {
        let _ = appModel.vipStatusVersion
        let d = UserDefaults.standard
        let username = d.string(forKey: "ios_vip_username") ?? ""
        let expires = d.string(forKey: "ios_vip_expires_at") ?? ""
        VStack(spacing: 14) {
            Image(systemName: "person.crop.circle.fill").font(.system(size: 54)).foregroundStyle(HomeHubView.gold)
            Text("الحساب").font(.system(size: 20, weight: .bold)).foregroundStyle(.white)
            row("اسم المستخدم", username.isEmpty ? "—" : username)
            row("تاريخ الانتهاء", expires.isEmpty ? "—" : String(expires.prefix(10)))
            row("معرّف الجهاز", String(KeychainDeviceID.get().prefix(12)))
            Button("إغلاق") { dismiss() }
                .font(.system(size: 16, weight: .bold)).foregroundStyle(.black)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(HomeHubView.gold).clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(red: 0.07, green: 0.07, blue: 0.07).ignoresSafeArea())
        .environment(\.layoutDirection, .rightToLeft)
        // Always show the server's current expiry, not the one saved at login.
        .task { await appModel.revalidateVipAccess() }
    }
    private func row(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label).foregroundStyle(Color.white.opacity(0.65))
            Spacer()
            Text(value).foregroundStyle(.white).fontWeight(.semibold)
        }
        .font(.system(size: 14))
        .padding(12)
        .background(Color.white.opacity(0.05)).clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

private struct HubNotificationsSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var center = AppNotificationsIOS.shared
    var body: some View {
        VStack(spacing: 14) {
            Text("الإشعارات").font(.system(size: 20, weight: .bold)).foregroundStyle(.white)
            if center.items.isEmpty {
                Spacer()
                Image(systemName: "bell.slash").font(.system(size: 44)).foregroundStyle(HomeHubView.gold)
                Text("لا توجد إشعارات جديدة").foregroundStyle(Color.white.opacity(0.65))
                Spacer()
            } else {
                ScrollView {
                    LazyVStack(spacing: 10) {
                        ForEach(center.items) { item in
                            VStack(alignment: .leading, spacing: 6) {
                                Text(item.title).font(.system(size: 16, weight: .bold)).foregroundStyle(HomeHubView.gold)
                                Text(item.body).font(.system(size: 14)).foregroundStyle(.white.opacity(0.85))
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(14)
                            .background(Color.white.opacity(0.06)).clipShape(RoundedRectangle(cornerRadius: 12))
                        }
                    }
                }
            }
            Button("إغلاق") { dismiss() }
                .font(.system(size: 16, weight: .bold)).foregroundStyle(.black)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(HomeHubView.gold).clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(red: 0.07, green: 0.07, blue: 0.07).ignoresSafeArea())
        .environment(\.layoutDirection, .rightToLeft)
        .task {
            await center.refresh()
            center.markAllRead()
        }
    }
}
