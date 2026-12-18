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
                    LiveCover(id: context.state.songID, side: 60, radius: 14)
                }
                DynamicIslandExpandedRegion(.center) {
                    LiveText(state: context.state)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 10) {
                        LiveWave(state: context.state)
                        LiveControls(state: context.state)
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

/// The song as a wave. Its colour fills as the song plays, moved along by the system.
@available(iOS 16.2, *)
private struct LiveWave: View {
    let state: OxideActivityAttributes.ContentState

    /// The same shape for the same song: a seed made from its id.
    private var heights: [CGFloat] {
        var seed = state.songID.unicodeScalars.reduce(UInt64(7)) { ($0 &* 31 &+ UInt64($1.value)) % 2_147_483_647 }
        return (0..<36).map { _ in
            seed = (seed &* 48271) % 2_147_483_647
            return 6 + CGFloat(seed % 21)
        }
    }

    private var bars: some View {
        HStack(spacing: 3) {
            ForEach(Array(heights.enumerated()), id: \.offset) { _, height in
                Capsule().frame(width: 3, height: height)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 28)
    }

    @ViewBuilder private var progress: some View {
        if let span = state.span {
            ProgressView(timerInterval: span, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() })
        } else {
            let total = max(state.duration, 1)
            ProgressView(value: min(max(state.position, 0), total), total: total)
        }
    }

    var body: some View {
        VStack(spacing: 4) {
            // The progress bar is stretched to the wave's height and seen only through the wave.
            progress
                .progressViewStyle(.linear)
                .tint(orange)
                .scaleEffect(x: 1, y: 7, anchor: .center)
                .frame(height: 28)
                .mask(bars)
            HStack {
                if let span = state.span {
                    Text(timerInterval: span, pauseTime: nil, countsDown: false, showsHours: false)
                        .frame(width: 46, alignment: .leading)
                    Spacer()
                    Text(timerInterval: span, pauseTime: nil, countsDown: true, showsHours: false)
                        .frame(width: 52, alignment: .trailing)
                } else {
                    Text(clock(state.position)).frame(width: 46, alignment: .leading)
                    Spacer()
                    Text("-" + clock(max(state.duration - state.position, 0))).frame(width: 52, alignment: .trailing)
                }
            }
            .font(.system(size: 11, weight: .medium))
            .monospacedDigit()
            .foregroundStyle(Color.white.opacity(0.6))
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

    var body: some View {
        HStack(spacing: 34) {
            skip("previous", "backward.fill")
            toggle
            skip("next", "forward.fill")
        }
        .frame(maxWidth: .infinity)
    }

    private func skip(_ action: String, _ symbol: String) -> some View {
        control(action) {
            Image(systemName: symbol).font(.system(size: 22, weight: .bold)).foregroundStyle(Color.white).frame(width: 44, height: 44)
        }
    }

    private var toggle: some View {
        control("toggle") {
            Image(systemName: state.playing ? "pause.fill" : "play.fill")
                .font(.system(size: 20, weight: .bold))
                .foregroundStyle(Color.black)
                .frame(width: 46, height: 46)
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
            if let span = state.span {
                ProgressView(timerInterval: span, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() })
                    .progressViewStyle(.circular)
                    .tint(orange)
            } else {
                Circle()
                    .trim(from: 0, to: min(max(state.position / max(state.duration, 1), 0), 1))
                    .stroke(orange, style: StrokeStyle(lineWidth: size * 0.1, lineCap: .round))
                    .rotationEffect(.degrees(-90))
            }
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
