import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// The only place where platform differences live (iOS/iPadOS, Mac Catalyst, tvOS).
/// Features stay in the shared code; these adapters only swap the device interaction layer.
enum ApixPlatform {
    static var isTV: Bool {
        #if os(tvOS)
        return true
        #else
        return false
        #endif
    }

    static var isMac: Bool {
        #if targetEnvironment(macCatalyst)
        return true
        #else
        return false
        #endif
    }

    /// Web-page based extractors (WKWebView) do not exist on tvOS.
    static var supportsWebView: Bool { !isTV }

    static func copyToClipboard(_ text: String) {
        #if os(tvOS)
        _ = text // tvOS has no pasteboard; the ID stays visible on screen.
        #else
        UIPasteboard.general.string = text
        #endif
    }
}

private let apixFocusGold = Color(red: 1.0, green: 0xC9 / 255.0, blue: 0x4A / 255.0)

/// Apple TV focus: zoom + gold glow when the Siri Remote focuses the element.
/// Mac Catalyst: a light zoom + gold outline on mouse hover. iPhone/iPad: no change.
struct ApixFocusEffect: ViewModifier {
    var cornerRadius: CGFloat = 18
    #if os(tvOS)
    @Environment(\.isFocused) private var isFocused
    #elseif targetEnvironment(macCatalyst)
    @State private var hovering = false
    #endif

    func body(content: Content) -> some View {
        #if os(tvOS)
        content
            .scaleEffect(isFocused ? 1.08 : 1)
            .brightness(isFocused ? 0.06 : 0)
            .shadow(color: isFocused ? apixFocusGold.opacity(0.75) : .clear, radius: isFocused ? 18 : 0)
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius)
                    .stroke(apixFocusGold, lineWidth: isFocused ? 3 : 0)
            )
            .animation(.easeOut(duration: 0.18), value: isFocused)
        #elseif targetEnvironment(macCatalyst)
        content
            .scaleEffect(hovering ? 1.03 : 1)
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius)
                    .stroke(apixFocusGold.opacity(0.9), lineWidth: hovering ? 2 : 0)
            )
            .animation(.easeOut(duration: 0.15), value: hovering)
            .onHover { hovering = $0 }
        #else
        content
        #endif
    }
}

/// `.plain` everywhere, with the remote-focus / hover effect added on TV and Mac.
struct ApixPlainButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        #if os(tvOS) || targetEnvironment(macCatalyst)
        configuration.label
            .opacity(configuration.isPressed ? 0.85 : 1)
            .modifier(ApixFocusEffect())
        #else
        configuration.label
        #endif
    }
}

extension View {
    /// Same as `.buttonStyle(.plain)` on iPhone/iPad; adds focus (tvOS) and hover (Mac).
    @ViewBuilder
    func apixPlainButton() -> some View {
        #if os(tvOS) || targetEnvironment(macCatalyst)
        self.buttonStyle(ApixPlainButtonStyle())
        #else
        self.buttonStyle(.plain)
        #endif
    }

    /// Adds the TV focus / Mac hover effect to custom-styled buttons. No-op on iPhone/iPad.
    func apixFocusEffect(cornerRadius: CGFloat = 18) -> some View {
        modifier(ApixFocusEffect(cornerRadius: cornerRadius))
    }

    @ViewBuilder
    func apixInlineNavigationTitle() -> some View {
        #if os(tvOS)
        self
        #else
        self.navigationBarTitleDisplayMode(.inline)
        #endif
    }

    @ViewBuilder
    func apixStatusBarHidden() -> some View {
        #if os(tvOS)
        self
        #else
        self.statusBarHidden(true)
        #endif
    }
}
