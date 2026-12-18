import ActivityKit
import AppIntents
import SwiftUI
import UIKit
import WidgetKit

private let orange = Color(red: 1.0, green: 0.525, blue: 0.239)
private let cream = Color(red: 1.0, green: 0.945, blue: 0.894)

/// The Dynamic Island and lock screen look for the song that is playing.
@available(iOS 16.2, *)
struct OxideLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: OxideActivityAttributes.self) { context in
            VStack(spacing: 12) {
                LiveHeader(state: context.state)
                LiveWave(state: context.state)
                LiveControls(state: context.state)
            }
            .padding(16)
            .activityBackgroundTint(Color.black)
            .activitySystemActionForegroundColor(cream)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    LiveCover(id: context.state.songID, side: 50, radius: 12)
                }
                DynamicIslandExpandedRegion(.center) {
                    LiveText(state: context.state)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 6) {
                        LiveWave(state: context.state)
                        LiveControls(state: context.state, compact: true)
                    }
                }
            } compactLeading: {
                LiveCover(id: context.state.songID, side: 22, radius: 6)
            } compactTrailing: {
                LiveRing(state: context.state, size: 24)
            } minimal: {
                LiveRing(state: context.state, size: 26)
            }
            .keylineTint(orange)
        }
    }
}

/// The song's cover, from the folder the app shares with the widgets.
@available(iOS 16.2, *)
private struct LiveCover: View {
    let id: String
    let side: CGFloat
    let radius: CGFloat

    var body: some View {
        Group {
            if let image = WidgetStore.image(id) {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                ZStack {
                    LinearGradient(colors: [orange, Color(red: 0.93, green: 0.33, blue: 0.12)], startPoint: .top, endPoint: .bottom)
                    Image(systemName: "music.note").font(.system(size: side * 0.4, weight: .bold)).foregroundStyle(cream)
                }
            }
        }
        .frame(width: side, height: side)
        .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }
}

@available(iOS 16.2, *)
private struct LiveText: View {
    let state: OxideActivityAttributes.ContentState

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(state.title).font(.system(size: 16, weight: .semibold)).lineLimit(1)
            Text(state.artist).font(.system(size: 13)).foregroundStyle(Color.white.opacity(0.65)).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

@available(iOS 16.2, *)
private struct LiveHeader: View {
    let state: OxideActivityAttributes.ContentState

    var body: some View {
        HStack(spacing: 12) {
            LiveCover(id: state.songID, side: 60, radius: 14)
            LiveText(state: state)
        }
    }
}

/// The song as a wave, with the time gone on its left and the time left on its right.
/// The coloured part is worked out by the app each time it sends news, so it needs no help from the system.
@available(iOS 16.2, *)
private struct LiveWave: View {
    let state: OxideActivityAttributes.ContentState

    private static let count = 34

    /// The same shape for the same song: a seed made from its id.
    private var heights: [CGFloat] {
        var seed = state.songID.unicodeScalars.reduce(UInt64(7)) { ($0 &* 31 &+ UInt64($1.value)) % 2_147_483_647 }
        return (0..<Self.count).map { _ in
            seed = (seed &* 48271) % 2_147_483_647
            return 6 + CGFloat(seed % 17)
        }
    }

    private var played: Int {
        let fraction = min(max(state.position / max(state.duration, 1), 0), 1)
        return Int((fraction * Double(Self.count)).rounded(.down))
    }

    var body: some View {
        let reached = played
        HStack(spacing: 8) {
            time(remaining: false).frame(width: 38, alignment: .leading)
            HStack(spacing: 3) {
                ForEach(Array(heights.enumerated()), id: \.offset) { index, height in
                    Capsule()
                        .fill(index < reached ? orange : Color.white.opacity(0.38))
                        .frame(width: 3, height: height)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 22)
            time(remaining: true).frame(width: 42, alignment: .trailing)
        }
        .font(.system(size: 11, weight: .medium))
        .monospacedDigit()
        .foregroundStyle(Color.white.opacity(0.7))
    }

    /// The system keeps these ticking by itself while the song plays.
    @ViewBuilder private func time(remaining: Bool) -> some View {
        if let span = state.span {
            Text(timerInterval: span, pauseTime: nil, countsDown: remaining, showsHours: false)
        } else {
            let left = max(state.duration - state.position, 0)
            Text(remaining ? "-" + clock(left) : clock(state.position))
        }
    }

    private func clock(_ seconds: Double) -> String {
        let whole = Int(max(seconds, 0))
        return String(format: "%d:%02d", whole / 60, whole % 60)
    }
}

/// Previous, play or pause, and next. Buttons work from iOS 17; before that the island only shows.
@available(iOS 16.2, *)
private struct LiveControls: View {
    let state: OxideActivityAttributes.ContentState
    /// Smaller, for the island, which has little room.
    var compact = false

    var body: some View {
        HStack(spacing: compact ? 30 : 34) {
            skip("previous", "backward.fill")
            toggle
            skip("next", "forward.fill")
        }
        .frame(maxWidth: .infinity)
    }

    private func skip(_ action: String, _ symbol: String) -> some View {
        control(action) {
            Image(systemName: symbol).font(.system(size: compact ? 18 : 22, weight: .bold)).foregroundStyle(Color.white).frame(width: compact ? 38 : 44, height: compact ? 34 : 44)
        }
    }

    private var toggle: some View {
        control("toggle") {
            Image(systemName: state.playing ? "pause.fill" : "play.fill")
                .font(.system(size: compact ? 17 : 20, weight: .bold))
                .foregroundStyle(Color.black)
                .frame(width: compact ? 38 : 46, height: compact ? 38 : 46)
                .background(Circle().fill(cream))
        }
    }

    @ViewBuilder private func control<Label: View>(_ action: String, @ViewBuilder label: () -> Label) -> some View {
        if #available(iOS 17.0, *) {
            Button(intent: PlayerButtonIntent(action)) { label() }.buttonStyle(.plain)
        } else {
            label()
        }
    }
}

/// The logo in small: a ring that fills with the song and the five bars inside it.
@available(iOS 16.2, *)
private struct LiveRing: View {
    let state: OxideActivityAttributes.ContentState
    let size: CGFloat

    private let shape: [CGFloat] = [0.29, 0.69, 0.87, 0.69, 0.29]

    var body: some View {
        ZStack {
            Circle().stroke(Color.white.opacity(0.2), lineWidth: size * 0.1)
            Circle()
                .trim(from: 0, to: min(max(state.position / max(state.duration, 1), 0), 1))
                .stroke(orange, style: StrokeStyle(lineWidth: size * 0.1, lineCap: .round))
                .rotationEffect(.degrees(-90))
            HStack(spacing: size * 0.04) {
                ForEach(0..<5, id: \.self) { bar in
                    Capsule().fill(cream).frame(width: size * 0.07, height: max(size * 0.07, size * 0.46 * shape[bar]))
                }
            }
        }
        .padding(size * 0.05)
        .frame(width: size, height: size)
    }
}
