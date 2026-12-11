import Shared
import SwiftUI

@main
struct OxideApp: App {
    var body: some Scene {
        WindowGroup { SharedScreen().ignoresSafeArea() }
    }
}

/// The screens are written in Kotlin (ios/shared); this hosts them.
private struct SharedScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainKt.mainViewController(audio: Player(), device: PhoneDevice())
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
