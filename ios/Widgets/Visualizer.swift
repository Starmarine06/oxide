import SwiftUI
import WidgetKit

// A widget may not run animations. What it may do is show a timer that the system redraws every second.
// TimerMask-Regular draws even digits as a solid square and odd ones as nothing, so the timer's last
// digit works as a switch. Sixteen drawings, each switched on a little later than the one before,
// make a two second loop. The method is Naoya Maeda's, the font is from Fishtank (MIT, see the license).

private let night = Color(red: 0.09, green: 0.05, blue: 0.07)
private let frameCount = 16
private let frameTime = 2.0 / Double(frameCount)

/// Solid for a second, then clear for a second, `shift` seconds after the others.
private struct Blink: View {
    let date: Date
    let shift: TimeInterval

    var body: some View {
        GeometryReader { space in
            let side = max(1, max(space.size.width, space.size.height))
            // A minute in the past, so the timer only ever counts up.
            Text(date.addingTimeInterval(shift - 60), style: .timer)
                .font(.custom("TimerMask-Regular", size: side))
                .foregroundStyle(.white)
                .multilineTextAlignment(.trailing)
                .frame(width: side * 9, height: side)
                // Only the last digit stays in view.
                .offset(x: -side * 8)
                .environment(\.locale, Locale(identifier: "en_US_POSIX"))
                .environment(\.layoutDirection, .leftToRight)
        }
        .clipped()
    }
}

/// One drawing of the bars. It is opaque, so it covers the ones before it.
private struct Bars: View {
    let frame: Int
    let count: Int

    /// Made up, since a widget cannot hear the song. It comes round again after the last frame.
    private func level(_ bar: Int) -> CGFloat {
        let turn = 2 * Double.pi * Double(frame) / Double(frameCount)
        let value = 0.55 + 0.3 * sin(turn + Double(bar) * 1.7) + 0.15 * sin(3 * turn + Double(bar) * 0.9)
        return CGFloat(value)
    }

    var body: some View {
        GeometryReader { space in
            HStack(alignment: .bottom, spacing: 4) {
                ForEach(0..<count, id: \.self) { bar in
                    Capsule()
                        .fill(LinearGradient(colors: [Color(red: 0.95, green: 0.40, blue: 0.15), Color(red: 1.0, green: 0.68, blue: 0.30)],
                                             startPoint: .bottom, endPoint: .top))
                        .frame(height: max(6, space.size.height * level(bar)))
                }
            }
            .frame(width: space.size.width, height: space.size.height, alignment: .bottom)
        }
        .background(night)
    }
}

struct VisualizerView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.isLuminanceReduced) private var dimmed
    @Environment(\.accessibilityReduceMotion) private var still
    let entry: OxideEntry

    private var count: Int { family == .systemMedium ? 19 : 9 }

    var body: some View {
        content
            .foregroundStyle(.white)
            .widgetURL(URL(string: "oxide://open"))
            .modifier(NightBackground())
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 6) {
            if !entry.snapshot.playing {
                // Paused: low, still bars.
                HStack(alignment: .bottom, spacing: 4) {
                    ForEach(0..<count, id: \.self) { _ in
                        Capsule().fill(Color.white.opacity(0.25)).frame(height: 8)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
            } else if dimmed || still {
                Bars(frame: 0, count: count)
            } else {
                moving
            }
            Text(entry.snapshot.now?.title ?? "Play something in Oxide")
                .font(.caption2.weight(.semibold))
                .lineLimit(1)
        }
    }

    private var moving: some View {
        ZStack {
            // First second: each drawing appears over the last.
            ForEach(0..<frameCount / 2, id: \.self) { frame in
                if frame == 0 {
                    Bars(frame: frame, count: count)
                } else {
                    later(frame)
                }
            }
            // Second second: the rest, hidden again while the first eight replay.
            ZStack {
                ForEach(frameCount / 2..<frameCount, id: \.self) { frame in
                    later(frame)
                }
            }
            .mask(Blink(date: entry.date, shift: -1))
        }
    }

    private func later(_ frame: Int) -> some View {
        Bars(frame: frame, count: count)
            .mask(Blink(date: entry.date, shift: frameTime * Double(frame)))
    }
}

private struct NightBackground: ViewModifier {
    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 17.0, *) {
            content.containerBackground(for: .widget) { night }
        } else {
            content.padding(14).background(night)
        }
    }
}
