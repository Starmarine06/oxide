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

private extension View {
    @ViewBuilder func widgetBackground() -> some View {
        if #available(iOS 17.0, *) {
            containerBackground(for: .widget) { backdrop }
        } else {
            background(backdrop)
        }
    }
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
            if let now = snapshot.now {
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
            if picks.isEmpty {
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
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

struct QuickPicksWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "QuickPicks", provider: OxideProvider()) { entry in
            QuickPicksView(entry: entry)
        }
        .configurationDisplayName("Quick picks")
        .description("Songs YouTube Music suggests. Tap one to play it.")
        .supportedFamilies([.systemMedium, .systemLarge])
    }
}

@main
struct OxideWidgets: WidgetBundle {
    var body: some Widget {
        NowPlayingWidget()
        QuickPicksWidget()
    }
}
