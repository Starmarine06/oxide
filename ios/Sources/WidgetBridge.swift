import Shared
import UIKit
import WidgetKit

/// Keeps the home-screen widgets up to date with the player and the Home picks.
enum WidgetBridge {
    private static var lastNow = ""
    private static var lastPlaying = false

    static func update(now: Song?, playing: Bool) {
        let id = now?.id ?? ""
        guard id != lastNow || playing != lastPlaying else { return }
        lastNow = id
        lastPlaying = playing
        var snapshot = WidgetStore.load()
        snapshot.now = now.map { WidgetStore.Entry(id: $0.id, title: $0.title, artist: $0.artist) }
        snapshot.playing = playing
        WidgetStore.save(snapshot)
        if let now { fetchPicture(now.id, now.artwork) }
        WidgetCenter.shared.reloadAllTimelines()
    }

    static func picks(_ songs: [Song]) {
        let list = Array(songs.prefix(8))
        let entries = list.map { WidgetStore.Entry(id: $0.id, title: $0.title, artist: $0.artist) }
        var snapshot = WidgetStore.load()
        guard entries.map({ $0.id }) != snapshot.picks.map({ $0.id }) else { return }
        snapshot.picks = entries
        WidgetStore.save(snapshot)
        for song in list { fetchPicture(song.id, song.artwork) }
        WidgetCenter.shared.reloadAllTimelines()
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
