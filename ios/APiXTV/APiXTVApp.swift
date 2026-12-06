import SwiftUI

@main
struct APiXTVApp: App {
    @StateObject private var viewModel = AppViewModel()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        #if os(iOS)
        // Background refresh picks up panel notifications / new episodes while closed.
        BackgroundRefreshIOS.register()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(viewModel)
                .preferredColorScheme(.dark)
                .protectedFromScreenCapture()
                .onOpenURL { url in
                    handleExternal(url: url)
                }
                .task {
                    // Ask for notification permission on launch and start receiving panel
                    // notifications (Android requests POST_NOTIFICATIONS on start too).
                    AppNotificationsIOS.shared.start()
                }
        }
        .onChange(of: scenePhase) { phase in
            guard phase == .active else { return }
            AppNotificationsIOS.shared.appBecameActive()
            // The panel may have extended / shortened the account meanwhile.
            Task { await viewModel.revalidateVipAccess() }
        }
    }

    private func handleExternal(url: URL) {
        guard let payload = ExternalLinkDecoder.extractPayload(from: url),
              let stream  = ExternalLinkDecoder.decode(payload: payload) else { return }
        viewModel.openExternalStream(stream)
    }
}
