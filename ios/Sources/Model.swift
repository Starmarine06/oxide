import Network
import Shared
import SwiftUI
import UIKit

/// The shared Kotlin core, announced to SwiftUI whenever something in it changes.
final class Model: NSObject, ObservableObject, ChangeListener {
    /// One for the whole process: a widget button can start the app with no window.
    static let shared = Model()

    private(set) var core: Core!
    private var pending = false

    @Published var showPlayer = false
    @Published var showSettings = false
    /// False while the phone has no connection.
    @Published var online = true
    /// The listener chose offline mode: only downloaded songs.
    @Published var manualOffline = false
    private let monitor = NWPathMonitor()

    var offline: Bool { manualOffline || !online }

    override init() {
        super.init()
        core = MainKt.makeCore(audio: Player(), device: PhoneDevice(), jam: RustJam())
        core.listen(changes: self)
        manualOffline = UserDefaults.standard.bool(forKey: "offlineMode")
        playback.offlineMode = manualOffline
        monitor.pathUpdateHandler = { [weak self] path in
            DispatchQueue.main.async {
                guard let self else { return }
                let now = path.status == .satisfied
                let wasOnline = self.online
                self.online = now
                // Back after a drop: carry on where the song stopped.
                if now && !wasOnline { self.playback.recover() }
            }
        }
        monitor.start(queue: DispatchQueue(label: "oxide.network"))
        Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            guard let self else { return }
            PlayLog.shared.tick(playing: self.playback.playing, seconds: 3)
            self.updateWidgets()
        }
    }

    func setOffline(_ on: Bool) {
        manualOffline = on
        UserDefaults.standard.set(on, forKey: "offlineMode")
        playback.offlineMode = on
    }

    /// Without a connection every failure is just "Offline".
    func friendly(_ text: String) -> String {
        if offline { return "Offline" }
        let low = text.lowercased()
        for word in ["offline", "internet connection", "network connection", "network is", "timed out", "could not connect", "connection was lost", "not connected", "cannot find host", "cannot connect"]
        where low.contains(word) {
            return "Offline"
        }
        return text
    }

    /// What the player says is wrong, if anything.
    var notice: String? { playback.message.map(friendly) }

    var playback: Playback { core.playback }
    var library: Library { core.library }
    var account: Account { core.account }
    var together: Together { core.together }

    /// Many changes arrive together, so one announcement covers them.
    func changed() {
        guard !pending else { return }
        pending = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.pending = false
            // A locked phone stops downloads, so the screen stays on while any are running.
            UIApplication.shared.isIdleTimerDisabled = self.playback.hasDownloads
            PlayLog.shared.note(self.playback.current)
            self.updateWidgets()
            self.objectWillChange.send()
        }
    }

    private func updateWidgets() {
        // Half way through loading, the position and state still belong to the last song.
        guard !playback.loading else { return }
        WidgetBridge.update(now: playback.current, playing: playback.playing,
                            position: playback.position, duration: playback.duration)
    }

    /// A button on a widget. Waits for the player, so the app is not suspended half way.
    @MainActor func press(_ action: String) async {
        switch action {
        case "next": playback.onNext()
        case "previous": playback.onPrevious()
        default: playback.toggle()
        }
        for _ in 0..<40 {
            try? await Task.sleep(nanoseconds: 250_000_000)
            if !playback.loading { break }
        }
        updateWidgets()
    }

    /// For edits that a list has to show at once.
    func refresh() {
        objectWillChange.send()
    }

    /// Asks before acting on an invite or pairing link. False if the text is neither.
    @discardableResult
    func ask(_ text: String) -> Bool {
        guard together.open(text: text) else { return false }
        let pairs = together.openedLinkPairs
        let alert = UIAlertController(
            title: pairs ? "Pair with this device?" : "Join this Jam?",
            message: pairs
                ? "The two can then pick up each other's music. Only accept your own devices."
                : "Your player will follow the host.",
            preferredStyle: .alert
        )
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel) { _ in self.together.declineLink() })
        alert.addAction(UIAlertAction(title: pairs ? "Pair" : "Join", style: .default) { _ in self.together.acceptLink() })
        present(alert)
        return true
    }
}
