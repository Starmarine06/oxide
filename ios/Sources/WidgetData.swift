import Foundation
import UIKit

/// What the app tells the widgets. Both sides use this file, and only Apple's frameworks.
enum WidgetStore {
    /// A sideloader signs with its own account and renames the group, so the name has to be
    /// read from the signature the phone actually installed.
    static let group: String = {
        let built = "group.dev.oxide.spike"
        var found = Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String] ?? []
        if let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
           let data = try? Data(contentsOf: url),
           let start = data.range(of: Data("<?xml".utf8)),
           let end = data.range(of: Data("</plist>".utf8)),
           let plist = (try? PropertyListSerialization.propertyList(
               from: data.subdata(in: start.lowerBound..<end.upperBound), options: [], format: nil)) as? [String: Any],
           let rights = plist["Entitlements"] as? [String: Any],
           let groups = rights["com.apple.security.application-groups"] as? [String] {
            found += groups
        }
        // The app and the widgets have to arrive at the same one.
        let usable = found.sorted().filter { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) != nil }
        return usable.first { $0.hasPrefix(built) } ?? usable.first ?? built
    }()

    /// False when the install left the widgets with no way to hear from the app.
    static var reachable: Bool { folder != nil }

    struct Entry: Codable {
        let id: String
        let title: String
        let artist: String
        var artwork: String? = nil
        var duration: Double? = nil
    }

    struct Snapshot: Codable {
        var now: Entry?
        var playing = false
        var picks: [Entry] = []
        /// When the current song would have begun had it never been paused.
        var started: Date? = nil
        /// Seconds into the song, for while it is paused.
        var position: Double? = nil
        var duration: Double? = nil

        /// The stretch of time the song covers, when it is moving and its length is known.
        var span: ClosedRange<Date>? {
            guard playing, let started, let duration, duration > 1 else { return nil }
            return started...started.addingTimeInterval(duration)
        }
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
