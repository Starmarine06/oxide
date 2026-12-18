import ActivityKit
import Foundation
import Shared

/// Puts the song that is playing in the Dynamic Island and on the lock screen.
enum LiveActivityBridge {
    /// Called when the song, its state or its place has changed, never on every tick.
    static func update(now: Song?, playing: Bool, position: Double, duration: Double) {
        guard #available(iOS 16.2, *) else { return }
        LiveSong.shared.update(now: now, playing: playing, position: position, duration: duration)
    }
}

@available(iOS 16.2, *)
private final class LiveSong {
    static let shared = LiveSong()

    private var activity: Activity<OxideActivityAttributes>?
    /// The song whose activity the listener swiped away: it stays gone until the next song.
    private var dismissedFor: String?
    private var lastSong: String?
    private var lastState: OxideActivityAttributes.ContentState?
    private var lastSent = Date.distantPast

    func update(now: Song?, playing: Bool, position: Double, duration: Double) {
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        if activity == nil { activity = Activity<OxideActivityAttributes>.activities.first }
        if let current = activity, current.activityState == .dismissed || current.activityState == .ended {
            if current.activityState == .dismissed { dismissedFor = lastSong }
            activity = nil
        }
        guard let now else {
            end()
            return
        }
        lastSong = now.id
        let state = OxideActivityAttributes.ContentState(
            songID: now.id,
            title: now.title,
            artist: now.artist,
            playing: playing,
            started: Date().addingTimeInterval(-position),
            position: position,
            duration: duration > 0 ? duration : now.duration,
            beat: (lastState?.beat ?? 0) + 1
        )
        // While a song plays the ring and the wave only move when news arrives, so send some every few seconds.
        if let last = lastState, last.songID == state.songID, last.playing == state.playing, activity != nil {
            let drift = abs(last.started.timeIntervalSince(state.started))
            let quiet = playing ? Date().timeIntervalSince(lastSent) < 8 && drift < 3 : abs(last.position - state.position) < 1
            if quiet { return }
        }
        lastState = state
        lastSent = Date()
        playing ? startBeat() : stopBeat()
        let content = ActivityContent(state: state, staleDate: nil)
        if let activity {
            Task { await activity.update(content) }
        } else if playing, dismissedFor != now.id {
            // Starting one only works while the app is in front; from the background it just fails.
            activity = try? Activity.request(attributes: OxideActivityAttributes(), content: content, pushType: nil)
        }
    }

    /// The island cannot move on its own, so while a song plays it is sent a fresh state every moment.
    /// The wave that comes of it is not the song's real sound: iOS gives an app no way to draw that here.
    private var beatTimer: Timer?

    private func startBeat() {
        guard beatTimer == nil else { return }
        beatTimer = Timer.scheduledTimer(withTimeInterval: 1.2, repeats: true) { [weak self] _ in
            self?.pulse()
        }
    }

    private func stopBeat() {
        beatTimer?.invalidate()
        beatTimer = nil
    }

    private func pulse() {
        guard let activity, var state = lastState, state.playing else { return stopBeat() }
        state.position = min(max(Date().timeIntervalSince(state.started), 0), max(state.duration, 1))
        state.beat += 1
        lastState = state
        lastSent = Date()
        let content = ActivityContent(state: state, staleDate: nil)
        Task { await activity.update(content) }
    }

    private func end() {
        stopBeat()
        guard let activity else { return }
        self.activity = nil
        Task { await activity.end(nil, dismissalPolicy: .immediate) }
    }
}
