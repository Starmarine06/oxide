import Shared
import SwiftUI
import UIKit

/// The shared Kotlin core, announced to SwiftUI whenever something in it changes.
final class Model: NSObject, ObservableObject, ChangeListener {
    private(set) var core: Core!
    private var pending = false

    @Published var showPlayer = false
    @Published var showSettings = false

    override init() {
        super.init()
        core = MainKt.makeCore(audio: Player(), device: PhoneDevice(), jam: RustJam())
        core.listen(changes: self)
    }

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
            self.objectWillChange.send()
        }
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
