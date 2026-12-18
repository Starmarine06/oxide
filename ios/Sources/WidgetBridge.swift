import Foundation
import Shared
import WidgetKit

/// Keeps the home-screen widgets up to date with the player and the Home picks.
enum WidgetBridge {
    private static var last: WidgetStore.Snapshot?

    /// Cheap to call often: the widgets are only reloaded when what they show has changed.
    static func update(now: Song?, playing: Bool, position: Double, duration: Double) {
        var snapshot = WidgetStore.load()
        snapshot.now = now.map(entry)
        snapshot.playing = playing && now != nil
        snapshot.position = position
        snapshot.duration = duration
        snapshot.started = Date().addingTimeInterval(-position)
        // The island has its own idea of when news is due.
        LiveActivityBridge.update(now: now, playing: snapshot.playing, position: position, duration: duration)
        if let last, last.now?.id == snapshot.now?.id, last.playing == snapshot.playing,
           abs((last.duration ?? 0) - duration) < 1 {
            // Same song in the same state, so only a seek or a stall matters.
            let drift = snapshot.playing
                ? snapshot.started!.timeIntervalSince(last.started ?? .distantPast)
                : position - (last.position ?? 0)
            if abs(drift) < 3 { return }
        }
        last = snapshot
        WidgetStore.save(snapshot)
        if let now { fetch([entry(now)]) }
        WidgetCenter.shared.reloadAllTimelines()
    }

    static func colours(_ colours: [Int]?) {
        var snapshot = WidgetStore.load()
        guard snapshot.colours != colours else { return }
        snapshot.colours = colours
        WidgetStore.save(snapshot)
        WidgetCenter.shared.reloadAllTimelines()
    }

    static func picks(_ songs: [Song]) {
        let list = Array(songs.prefix(8))
        var snapshot = WidgetStore.load()
        fetch(list.map(entry))
        guard list.map({ $0.id }) != snapshot.picks.map({ $0.id }) else { return }
        snapshot.picks = list.map(entry)
        WidgetStore.save(snapshot)
        WidgetCenter.shared.reloadAllTimelines()
    }

    private static func entry(_ song: Song) -> WidgetStore.Entry {
        WidgetStore.Entry(id: song.id, title: song.title, artist: song.artist, artwork: song.artwork, duration: song.duration)
    }

    private static func fetch(_ entries: [WidgetStore.Entry]) {
        WidgetStore.fetchPictures(entries) { arrived in
            if arrived { WidgetCenter.shared.reloadAllTimelines() }
        }
    }
}
