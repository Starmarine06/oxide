import Foundation

struct Song: Identifiable {
    let id: String
    let title: String
}

struct Failure: LocalizedError {
    let errorDescription: String?
}

/// Client values mirror innertube/.../models/YouTubeClient.kt
enum YouTube {
    static let userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

    private static let visionOS: [String: Any] = [
        "clientName": "VISIONOS", "clientVersion": "0.1",
        "osName": "visionOS", "osVersion": "1.3.21O771",
        "deviceMake": "Apple", "deviceModel": "RealityDevice14,1",
        "hl": "en", "gl": "US",
    ]

    private static let iPadOS: [String: Any] = [
        "clientName": "IOS", "clientVersion": "21.03.3",
        "osName": "iPadOS", "osVersion": "17.7.10.21H450",
        "deviceMake": "Apple", "deviceModel": "iPad7,6",
        "hl": "en", "gl": "US",
    ]

    private static let iPadUserAgent = "com.google.ios.youtube/21.03.3 (iPad7,6; U; CPU iPadOS 17_7_10 like Mac OS X; en-US)"

    /// YouTube answers "Sign in to confirm you're not a bot" to player requests without one.
    @MainActor private static var visitorData: String?

    private static let webRemix: [String: Any] = [
        "clientName": "WEB_REMIX", "clientVersion": "1.20260315.01.00",
        "hl": "en", "gl": "US",
    ]

    private static func post(_ endpoint: String, client: [String: Any], agent: String = userAgent, _ extra: [String: Any]) async throws -> [String: Any] {
        var request = URLRequest(url: URL(string: "https://music.youtube.com/youtubei/v1/\(endpoint)?prettyPrint=false")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        request.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        var client = client
        if let visitor = await visitorData {
            client["visitorData"] = visitor
            request.setValue(visitor, forHTTPHeaderField: "X-Goog-Visitor-Id")
        }
        var body = extra
        body["context"] = ["client": client]
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let (data, _) = try await URLSession.shared.data(for: request)
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw Failure(errorDescription: "Unreadable response")
        }
        if let visitor = (json["responseContext"] as? [String: Any])?["visitorData"] as? String {
            await remember(visitor)
        }
        return json
    }

    @MainActor private static func remember(_ visitor: String) {
        if visitorData == nil { visitorData = visitor }
    }

    static func search(_ query: String) async throws -> [Song] {
        // The params value limits results to songs.
        let json = try await post("search", client: webRemix, ["query": query, "params": "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"])
        var songs: [Song] = []
        walk(json) { node in
            guard let item = node["musicResponsiveListItemRenderer"] as? [String: Any],
                  let id = (item["playlistItemData"] as? [String: Any])?["videoId"] as? String,
                  let column = (item["flexColumns"] as? [[String: Any]])?.first,
                  let renderer = column["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any],
                  let runs = (renderer["text"] as? [String: Any])?["runs"] as? [[String: Any]],
                  let title = runs.first?["text"] as? String
            else { return }
            songs.append(Song(id: id, title: title))
        }
        return songs
    }

    /// Direct AAC link (itag 140) and the User-Agent it must be fetched with.
    /// AVPlayer cannot play the Opus/WebM formats.
    static func stream(_ videoId: String) async throws -> (url: URL, userAgent: String) {
        var reason: String?
        for (client, agent) in [(visionOS, userAgent), (iPadOS, iPadUserAgent)] {
            let json = try await post("player", client: client, agent: agent, ["videoId": videoId])
            let formats = (json["streamingData"] as? [String: Any])?["adaptiveFormats"] as? [[String: Any]] ?? []
            if let link = formats.first(where: { $0["itag"] as? Int == 140 })?["url"] as? String,
               let url = URL(string: link), await playable(url, agent: agent) {
                return (url, agent)
            }
            reason = (json["playabilityStatus"] as? [String: Any])?["reason"] as? String ?? reason
        }
        throw Failure(errorDescription: reason ?? "No audio link")
    }

    /// Some clients return links that answer 403.
    private static func playable(_ url: URL, agent: String) async -> Bool {
        var request = URLRequest(url: url)
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        request.setValue("bytes=0-1", forHTTPHeaderField: "Range")
        let response = try? await URLSession.shared.data(for: request).1
        return (response as? HTTPURLResponse)?.statusCode == 206
    }

    private static func walk(_ value: Any, _ visit: ([String: Any]) -> Void) {
        if let object = value as? [String: Any] {
            visit(object)
            object.values.forEach { walk($0, visit) }
        } else if let array = value as? [Any] {
            array.forEach { walk($0, visit) }
        }
    }
}
