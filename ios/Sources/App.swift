import Shared
import SwiftUI

@main
struct OxideApp: App {
    var body: some Scene {
        WindowGroup {
            SharedScreen()
                .ignoresSafeArea()
                .onOpenURL { MainKt.openLink(url: $0.absoluteString) }
        }
    }
}

/// The screens are written in Kotlin (ios/shared); this hosts them.
private struct SharedScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainKt.mainViewController(audio: Player(), device: PhoneDevice(), jam: RustJam())
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
