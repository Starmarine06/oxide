import Shared
import SwiftUI

@main
struct OxideApp: App {
    @StateObject private var model = Model.shared
    @StateObject private var look = Look()

    init() {
        WidgetControls.press = { await Model.shared.press($0) }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(look)
                .onOpenURL { url in
                    // Taps from the home-screen widgets.
                    if url.scheme == "oxide", url.host == "open" {
                        model.showPlayer = true
                        return
                    }
                    if url.scheme == "oxide", url.host == "play" {
                        let id = url.lastPathComponent
                        if let pick = WidgetStore.load().picks.first(where: { $0.id == id }) {
                            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) {
                                model.playback.start(song: Song(id: pick.id, title: pick.title, artist: pick.artist, artwork: pick.artwork, duration: pick.duration ?? 0))
                            }
                        }
                        return
                    }
                    // At a cold start the window is not up yet.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { model.ask(url.absoluteString) }
                }
        }
    }
}
