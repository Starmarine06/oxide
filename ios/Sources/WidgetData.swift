import Foundation
import Security
import UIKit

/// What the app tells the widgets. Both sides use this file, and only Apple's frameworks.
enum WidgetStore {
    /// What the signature the phone installed allows. A sideloader writes its own, under its own account.
    private static let rights: [String: Any] = {
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let start = data.range(of: Data("<?xml".utf8)),
              let end = data.range(of: Data("</plist>".utf8)),
              let plist = (try? PropertyListSerialization.propertyList(
                  from: data.subdata(in: start.lowerBound..<end.upperBound), options: [], format: nil)) as? [String: Any]
        else { return [:] }
        return plist["Entitlements"] as? [String: Any] ?? [:]
    }()

    /// The folder shared with the widgets, under whatever name the sideloader gave it. Some give none.
    private static let container: URL? = {
        let built = "group.dev.oxide.spike"
        var found = Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String] ?? []
        found += rights["com.apple.security.application-groups"] as? [String] ?? []
        found.append(built)
        // The app and the widgets have to arrive at the same one.
        let sorted = found.sorted()
        let ordered = sorted.filter { $0.hasPrefix(built) } + sorted.filter { !$0.hasPrefix(built) }
        return ordered.lazy.compactMap { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) }.first
    }()

    /// Without a shared folder the keychain carries the news. `nil` is wherever the system puts it.
    private static let keychainGroups: [String?] = {
        guard let id = rights["application-identifier"] as? String, let team = id.split(separator: ".").first else { return [nil] }
        return [nil, "\(team).dev.oxide.shared", "\(team).*"]
    }()

    private static let item: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "dev.oxide.widgets",
        kSecAttrAccount as String: "snapshot",
    ]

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
        var saved: Date? = nil
        /// The background the listener picked: top and bottom as RGB.
        var colours: [Int]? = nil

        /// The stretch of time the song covers, when it is moving and its length is known.
        var span: ClosedRange<Date>? {
            guard playing, let started, let duration, duration > 1 else { return nil }
            return started...started.addingTimeInterval(duration)
        }
    }

    static func load() -> Snapshot {
        var found: [Data] = []
        if let container, let data = try? Data(contentsOf: container.appendingPathComponent("widget.json")) {
            found.append(data)
        }
        found += keychain().items
        // Either way in may be stale or missing, so the newest one wins.
        return found.compactMap { try? JSONDecoder().decode(Snapshot.self, from: $0) }
            .max { ($0.saved ?? .distantPast) < ($1.saved ?? .distantPast) } ?? Snapshot()
    }

    static func save(_ snapshot: Snapshot) {
        var snapshot = snapshot
        snapshot.saved = Date()
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        if let container { try? data.write(to: container.appendingPathComponent("widget.json"), options: .atomic) }
        // The lock screen reads this too, so it has to open while the phone is locked.
        let values: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock,
        ]
        for group in keychainGroups {
            var match = item
            if let group { match[kSecAttrAccessGroup as String] = group }
            if SecItemUpdate(match as CFDictionary, values as CFDictionary) == errSecItemNotFound {
                SecItemAdd(match.merging(values) { $1 } as CFDictionary, nil)
            }
        }
    }

    private static func keychain() -> (items: [Data], status: OSStatus) {
        var match = item
        match[kSecMatchLimit as String] = kSecMatchLimitAll
        match[kSecReturnAttributes as String] = true
        match[kSecReturnData as String] = true
        var result: AnyObject?
        let status = SecItemCopyMatching(match as CFDictionary, &result)
        let rows = result as? [[String: Any]] ?? []
        return (rows.compactMap { $0[kSecValueData as String] as? Data }, status)
    }

    /// Which way in is blocked, for a widget that has heard nothing.
    static var diagnosis: String {
        "folder \(container == nil ? "no" : "yes"), keychain \(keychain().status)"
    }

    /// Covers go in the shared folder, or else each side keeps its own.
    private static func picture(_ id: String) -> URL? {
        guard let base = container ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first else { return nil }
        let art = base.appendingPathComponent("art", isDirectory: true)
        try? FileManager.default.createDirectory(at: art, withIntermediateDirectories: true)
        return art.appendingPathComponent("\(id).jpg")
    }

    static func image(_ id: String) -> UIImage? {
        guard let url = picture(id) else { return nil }
        return UIImage(contentsOfFile: url.path)
    }

    /// Saves small square copies of the covers not here yet. `done` says whether any arrived.
    static func fetchPictures(_ entries: [Entry], done: @escaping (Bool) -> Void) {
        let group = DispatchGroup()
        let lock = NSLock()
        var arrived = false
        for entry in entries {
            guard let file = picture(entry.id), !FileManager.default.fileExists(atPath: file.path),
                  let address = entry.artwork, let url = URL(string: address) else { continue }
            group.enter()
            URLSession.shared.dataTask(with: url) { data, _, _ in
                defer { group.leave() }
                guard let data, let image = UIImage(data: data) else { return }
                let side: CGFloat = 300
                let scale = max(side / image.size.width, side / image.size.height)
                let width = image.size.width * scale
                let height = image.size.height * scale
                let format = UIGraphicsImageRendererFormat()
                format.scale = 1
                let square = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
                    image.draw(in: CGRect(x: (side - width) / 2, y: (side - height) / 2, width: width, height: height))
                }
                guard let jpeg = square.jpegData(compressionQuality: 0.75),
                      (try? jpeg.write(to: file, options: .atomic)) != nil else { return }
                lock.lock()
                arrived = true
                lock.unlock()
            }.resume()
        }
        group.notify(queue: .main) { done(arrived) }
    }
}
