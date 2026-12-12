import SwiftUI
import WidgetKit

struct OxideEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetStore.Snapshot
}

/// The app reloads the widgets whenever something changes, so one entry is enough.
struct OxideProvider: TimelineProvider {
    func placeholder(in context: Context) -> OxideEntry {
        let song = WidgetStore.Entry(id: "", title: "Song title", artist: "Artist")
        return OxideEntry(date: Date(), snapshot: WidgetStore.Snapshot(now: song, playing: true, picks: []))
    }

    func getSnapshot(in context: Context, completion: @escaping (OxideEntry) -> Void) {
        completion(OxideEntry(date: Date(), snapshot: WidgetStore.load()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<OxideEntry>) -> Void) {
        completion(Timeline(entries: [OxideEntry(date: Date(), snapshot: WidgetStore.load())], policy: .never))
    }
}

private let backdrop = LinearGradient(
    colors: [Color(red: 0.95, green: 0.40, blue: 0.15), Color(red: 0.35, green: 0.08, blue: 0.20)],
    startPoint: .topLeading, endPoint: .bottomTrailing
)

private struct Backdrop: ViewModifier {
    @Environment(\.widgetFamily) private var family

    private var onLockScreen: Bool {
        family == .accessoryRectangular || family == .accessoryCircular || family == .accessoryInline
    }

    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 17.0, *) {
            if onLockScreen {
                content.containerBackground(for: .widget) { Color.clear }
            } else {
                content.containerBackground(for: .widget) { backdrop }
            }
        } else if onLockScreen {
            content
        } else {
            content.background(backdrop)
        }
    }
}

private extension View {
    func widgetBackground() -> some View { modifier(Backdrop()) }
}

private struct Cover: View {
    let id: String

    var body: some View {
        Color.white.opacity(0.15)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image = WidgetStore.image(id) {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    Image(systemName: "music.note").font(.title).foregroundStyle(.white.opacity(0.7))
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct NowPlayingView: View {
    @Environment(\.widgetFamily) private var family
    let entry: OxideEntry

    var body: some View {
        let snapshot = entry.snapshot
        Group {
            if family == .accessoryCircular {
                ZStack {
                    AccessoryWidgetBackground()
                    Image(systemName: snapshot.playing ? "waveform" : "play.fill").font(.title2)
                }
            } else if family == .accessoryInline {
                if let now = snapshot.now {
                    Label("\(now.title) · \(now.artist)", systemImage: "music.note")
                } else {
                    Label("Open Oxide", systemImage: "music.note")
                }
            } else if family == .accessoryRectangular {
                VStack(alignment: .leading, spacing: 1) {
                    Label(snapshot.playing ? "Playing" : "Oxide", systemImage: snapshot.playing ? "waveform" : "music.note")
                        .font(.caption2.weight(.semibold))
                    Text(snapshot.now?.title ?? "Open Oxide to start").font(.headline).lineLimit(1)
                    if let now = snapshot.now { Text(now.artist).font(.caption).lineLimit(1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else if let now = snapshot.now {
                if family == .systemSmall {
                    VStack(alignment: .leading, spacing: 6) {
                        Cover(id: now.id)
                        Text(now.title).font(.footnote.weight(.semibold)).lineLimit(1)
                        Text(now.artist).font(.caption2).opacity(0.8).lineLimit(1)
                    }
                } else {
                    HStack(spacing: 14) {
                        Cover(id: now.id)
                        VStack(alignment: .leading, spacing: 4) {
                            Label(snapshot.playing ? "Playing" : "Paused", systemImage: snapshot.playing ? "waveform" : "pause.fill")
                                .font(.caption.weight(.semibold)).opacity(0.85)
                            Text(now.title).font(.headline).lineLimit(2)
                            Text(now.artist).font(.subheadline).opacity(0.8).lineLimit(1)
                            Spacer(minLength: 0)
                        }
                        Spacer(minLength: 0)
                    }
                }
            } else {
                VStack(spacing: 6) {
                    Image(systemName: "play.circle.fill").font(.largeTitle)
                    Text("Open Oxide to start").font(.footnote.weight(.semibold))
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .foregroundStyle(.white)
        .widgetURL(URL(string: "oxide://open"))
        .widgetBackground()
    }
}

struct QuickPicksView: View {
    @Environment(\.widgetFamily) private var family
    let entry: OxideEntry

    var body: some View {
        let picks = Array(entry.snapshot.picks.prefix(family == .systemLarge ? 8 : 4))
        Group {
            if family == .accessoryRectangular {
                VStack(alignment: .leading, spacing: 1) {
                    Label("Play something", systemImage: "play.circle.fill").font(.caption2.weight(.semibold))
                    Text(picks.first?.title ?? "Open Oxide").font(.headline).lineLimit(1)
                    if let first = picks.first { Text(first.artist).font(.caption).lineLimit(1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .widgetURL(picks.first.flatMap { URL(string: "oxide://play/\($0.id)") })
            } else if picks.isEmpty {
                VStack(spacing: 6) {
                    Image(systemName: "sparkles").font(.largeTitle)
                    Text("Open Oxide to load your picks").font(.footnote.weight(.semibold))
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Quick picks").font(.headline)
                    let rows = family == .systemLarge ? [Array(picks.prefix(4)), Array(picks.dropFirst(4))] : [picks]
                    ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                        HStack(alignment: .top, spacing: 10) {
                            ForEach(Array(row.enumerated()), id: \.offset) { _, pick in
                                Link(destination: URL(string: "oxide://play/\(pick.id)") ?? URL(string: "oxide://open")!) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Cover(id: pick.id)
                                        Text(pick.title).font(.caption2.weight(.semibold)).lineLimit(1)
                                    }
                                }
                            }
                        }
                    }
                    if family == .systemLarge { Spacer(minLength: 0) }
                }
            }
        }
        .foregroundStyle(.white)
        .widgetBackground()
    }
}

struct NowPlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NowPlaying", provider: OxideProvider()) { entry in
            NowPlayingView(entry: entry)
        }
        .configurationDisplayName("Now Playing")
        .description("What is playing. Tap to open the player.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}

struct QuickPicksWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "QuickPicks", provider: OxideProvider()) { entry in
            QuickPicksView(entry: entry)
        }
        .configurationDisplayName("Quick picks")
        .description("Songs YouTube Music suggests. Tap one to play it.")
        .supportedFamilies([.systemMedium, .systemLarge, .accessoryRectangular])
    }
}

/// Bars that move while music plays. A widget cannot listen to the sound or animate on its own,
/// so these come from a run of timeline entries a few seconds apart.
struct BarsEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetStore.Snapshot
}

struct BarsProvider: TimelineProvider {
    func placeholder(in context: Context) -> BarsEntry {
        BarsEntry(date: Date(), snapshot: WidgetStore.Snapshot(now: nil, playing: true, picks: []))
    }

    func getSnapshot(in context: Context, completion: @escaping (BarsEntry) -> Void) {
        completion(BarsEntry(date: Date(), snapshot: WidgetStore.load()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<BarsEntry>) -> Void) {
        let snapshot = WidgetStore.load()
        let start = Date()
        let steps = snapshot.playing ? 60 : 1
        let entries = (0..<steps).map { BarsEntry(date: start.addingTimeInterval(Double($0) * 5), snapshot: snapshot) }
        completion(Timeline(entries: entries, policy: .atEnd))
    }
}

struct BarsView: View {
    @Environment(\.widgetFamily) private var family
    let entry: BarsEntry

    private func height(_ index: Int) -> CGFloat {
        guard entry.snapshot.playing else { return 0.12 }
        let t = entry.date.timeIntervalSince1970
        let wave = sin(Double(index) * 1.9 + t * 0.9) * cos(Double(index) * 0.7 - t * 0.5)
        return CGFloat(0.2 + abs(wave) * 0.8)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { space in
                HStack(alignment: .bottom, spacing: 4) {
                    ForEach(0..<9, id: \.self) { index in
                        Capsule().frame(height: max(4, space.size.height * height(index)))
                    }
                }
                .frame(maxHeight: .infinity, alignment: .bottom)
            }
            Text(entry.snapshot.now?.title ?? "Oxide").font(.caption2.weight(.semibold)).lineLimit(1)
        }
        .foregroundStyle(.white)
        .widgetURL(URL(string: "oxide://open"))
        .widgetBackground()
    }
}

struct VisualizerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "Visualizer", provider: BarsProvider()) { entry in
            BarsView(entry: entry)
        }
        .configurationDisplayName("Visualizer")
        .description("Moving bars while music plays.")
        .supportedFamilies([.systemSmall, .accessoryRectangular])
    }
}

@main
struct OxideWidgets: WidgetBundle {
    var body: some Widget {
        NowPlayingWidget()
        QuickPicksWidget()
        VisualizerWidget()
    }
}
