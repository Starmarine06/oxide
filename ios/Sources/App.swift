import SwiftUI

@main
struct OxideApp: App {
    @StateObject private var model = Model()
    @StateObject private var look = Look()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(look)
                .onOpenURL { url in
                    // At a cold start the window is not up yet.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { model.ask(url.absoluteString) }
                }
        }
    }
}
