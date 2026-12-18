import ActivityKit
import Foundation

/// What the Dynamic Island and the lock screen show while a song plays.
/// The app and the widget extension both use this file, and only Apple's frameworks.
@available(iOS 16.2, *)
struct OxideActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var songID: String
        var title: String
        var artist: String
        var playing: Bool
        /// When the song would have begun had it never been paused.
        var started: Date
        /// Seconds into the song, for while it is paused.
        var position: Double
        var duration: Double
        /// Counts up with each news item while a song plays; the wave moves with it.
        var beat: Int = 0

        /// The stretch of time the song covers while it moves; the system draws its progress by itself.
        var span: ClosedRange<Date>? {
            guard playing, duration > 1 else { return nil }
            return started...started.addingTimeInterval(duration)
        }
    }
}
