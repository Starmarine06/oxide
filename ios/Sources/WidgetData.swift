import Foundation
import UIKit

/// What the app tells the widgets. Both sides use this file, and only Apple's frameworks.
enum WidgetStore {
    static let group = "group.dev.oxide.spike"

    struct Entry: Codable {
        let id: String
        let title: String
        let artist: String
    }

    struct Snapshot: Codable {
        var now: Entry?
        var playing = false
        var picks: [Entry] = []
    }

    private static var folder: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
    }

    static func load() -> Snapshot {
        guard let url = folder?.appendingPathComponent("widget.json"),
              let data = try? Data(contentsOf: url),
              let snapshot = try? JSONDecoder().decode(Snapshot.self, from: data)
        else { return Snapshot() }
        return snapshot
    }

    static func save(_ snapshot: Snapshot) {
        guard let url = folder?.appendingPathComponent("widget.json"),
              let data = try? JSONEncoder().encode(snapshot)
        else { return }
        try? data.write(to: url, options: .atomic)
    }

    private static func picture(_ id: String) -> URL? {
        let art = folder?.appendingPathComponent("art", isDirectory: true)
        if let art { try? FileManager.default.createDirectory(at: art, withIntermediateDirectories: true) }
        return art?.appendingPathComponent("\(id).jpg")
    }

    static func hasPicture(_ id: String) -> Bool {
        guard let url = picture(id) else { return true }
        return FileManager.default.fileExists(atPath: url.path)
    }

    static func savePicture(_ data: Data, id: String) {
        guard let url = picture(id) else { return }
        try? data.write(to: url, options: .atomic)
    }

    static func image(_ id: String) -> UIImage? {
        guard let url = picture(id) else { return nil }
        return UIImage(contentsOfFile: url.path)
    }
}
