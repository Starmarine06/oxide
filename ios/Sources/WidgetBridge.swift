import Shared
import UIKit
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
        if let now { fetchPicture(now.id, now.artwork) }
        WidgetCenter.shared.reloadAllTimelines()
    }

    static func picks(_ songs: [Song]) {
        let list = Array(songs.prefix(8))
        var snapshot = WidgetStore.load()
        for song in list { fetchPicture(song.id, song.artwork) }
        guard list.map({ $0.id }) != snapshot.picks.map({ $0.id }) else { return }
        snapshot.picks = list.map(entry)
        WidgetStore.save(snapshot)
        WidgetCenter.shared.reloadAllTimelines()
    }

    private static func entry(_ song: Song) -> WidgetStore.Entry {
        WidgetStore.Entry(id: song.id, title: song.title, artist: song.artist, artwork: song.artwork, duration: song.duration)
    }

    /// A small square copy of the cover, for the widget to draw.
    private static func fetchPicture(_ id: String, _ address: String?) {
        guard !WidgetStore.hasPicture(id), let address, let url = URL(string: address) else { return }
        URLSession.shared.dataTask(with: url) { data, _, _ in
            guard let data, let image = UIImage(data: data) else { return }
            let side: CGFloat = 300
            let scale = max(side / image.size.width, side / image.size.height)
            let width = image.size.width * scale
            let height = image.size.height * scale
            let square = UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { _ in
                image.draw(in: CGRect(x: (side - width) / 2, y: (side - height) / 2, width: width, height: height))
            }
            guard let jpeg = square.jpegData(compressionQuality: 0.75) else { return }
            WidgetStore.savePicture(jpeg, id: id)
            DispatchQueue.main.async { WidgetCenter.shared.reloadAllTimelines() }
        }.resume()
    }
}
