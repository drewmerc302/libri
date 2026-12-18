import SwiftUI
import LibriKit

@main
struct LibriApp: SwiftUI.App {
    init() {
        // Apple's Translation framework is Swift-only: Kotlin's Translation class reaches it through this.
        TranslationBridgeKt.registerTranslationBridge(bridge: LibriTranslation.shared)
    }

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea()
                .background(LibriTranslationHost(model: LibriTranslation.shared.host))
                // "Open in" and a file shared to Libri: delivered to the activity as an ACTION_VIEW intent.
                .onOpenURL { url in LibriBootstrap.shared.openInPlace(url: url) }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
