import SwiftUI

/// Player "HDR" colour layer (same as Android/Windows).
/// The control panel decides whether the button exists (playerUiConfig.showHdrButton); the
/// user's on/off choice is remembered. Hidden by the panel = hidden and disabled for everyone.
@MainActor
final class HdrSettingsIOS: ObservableObject {
    static let shared = HdrSettingsIOS()
    private let defaults = UserDefaults.standard
    @Published private(set) var buttonEnabled: Bool
    @Published private(set) var userOn: Bool
    var active: Bool { buttonEnabled && userOn }

    private init() {
        buttonEnabled = defaults.bool(forKey: "apix.player.showHdrButton")
        userOn = defaults.bool(forKey: "apix.player.hdrOn")
    }

    func toggle() {
        userOn.toggle()
        defaults.set(userOn, forKey: "apix.player.hdrOn")
    }

    func refresh() async {
        guard let flag = await CloudAPI().fetchShowHdrButton() else { return }
        buttonEnabled = flag
        defaults.set(flag, forKey: "apix.player.showHdrButton")
    }
}

/// A static colour grade drawn above the video: it never touches the stream, the decoder or
/// the frames (no re-encode, no per-frame filter), so playback cost stays the same.
/// Vignette for deeper edges, cool shadows top/bottom, warm mid-tones, a soft centre lift.
struct HdrColorLayerIOS: View {
    var body: some View {
        GeometryReader { geo in
            let r = max(geo.size.width, geo.size.height) * 0.75
            ZStack {
                Color(red: 1.0, green: 0.69, blue: 0.40).opacity(0.045)
                LinearGradient(stops: [
                    .init(color: Color(red: 0.02, green: 0.14, blue: 0.23).opacity(0.22), location: 0),
                    .init(color: .clear, location: 0.22),
                    .init(color: .clear, location: 0.78),
                    .init(color: Color(red: 0.02, green: 0.14, blue: 0.23).opacity(0.22), location: 1),
                ], startPoint: .top, endPoint: .bottom)
                RadialGradient(stops: [
                    .init(color: Color.white.opacity(0.055), location: 0),
                    .init(color: .clear, location: 0.55),
                ], center: .center, startRadius: 0, endRadius: r)
                RadialGradient(stops: [
                    .init(color: .clear, location: 0.55),
                    .init(color: Color.black.opacity(0.38), location: 1),
                ], center: .center, startRadius: 0, endRadius: r)
            }
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }
}

/// The "HDR" mark (rounded frame + H D R) as vector strokes, 24×24 design space.
struct HdrMarkShape: Shape {
    func path(in rect: CGRect) -> Path {
        let s = min(rect.width, rect.height) / 24
        let ox = rect.midX - 12 * s, oy = rect.midY - 12 * s
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: ox + x * s, y: oy + y * s) }
        var path = Path()
        path.addRoundedRect(in: CGRect(origin: p(1.5, 5.5), size: CGSize(width: 21 * s, height: 13 * s)),
                            cornerSize: CGSize(width: 2.5 * s, height: 2.5 * s))
        // H
        path.move(to: p(5, 9)); path.addLine(to: p(5, 15))
        path.move(to: p(5, 12)); path.addLine(to: p(8, 12))
        path.move(to: p(8, 9)); path.addLine(to: p(8, 15))
        // D
        path.move(to: p(10.2, 9)); path.addLine(to: p(11.6, 9))
        path.addCurve(to: p(14.1, 12), control1: p(13.5, 9), control2: p(14.1, 10.4))
        path.addCurve(to: p(11.6, 15), control1: p(14.1, 13.6), control2: p(13.5, 15))
        path.addLine(to: p(10.2, 15)); path.closeSubpath()
        // R
        path.move(to: p(15.9, 15)); path.addLine(to: p(15.9, 9)); path.addLine(to: p(17.6, 9))
        path.addCurve(to: p(19.3, 10.6), control1: p(18.7, 9), control2: p(19.3, 9.7))
        path.addCurve(to: p(17.6, 12.2), control1: p(19.3, 11.5), control2: p(18.7, 12.2))
        path.addLine(to: p(15.9, 12.2))
        path.move(to: p(17.5, 12.2)); path.addLine(to: p(19.3, 15))
        return path
    }
}

/// Translucent when off; solid white with a soft white halo when on.
struct HdrToggleButtonIOS: View {
    let on: Bool
    var size: CGFloat = 32
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HdrMarkShape()
                .stroke(style: StrokeStyle(lineWidth: max(1.4, size * 0.055), lineCap: .round, lineJoin: .round))
                .foregroundColor(on ? .white : Color.white.opacity(0.38))
                .frame(width: size * 0.9, height: size * 0.9)
                .frame(width: size + 8, height: size + 8)
                .background(Circle().fill(on ? Color.white.opacity(0.18) : Color.clear))
                .contentShape(Circle())
        }
        .buttonStyle(ScaleButtonStyle())
        .accessibilityLabel(on ? "إيقاف HDR" : "تشغيل HDR")
    }
}
