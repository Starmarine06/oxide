import SwiftUI
import UIKit
import WidgetKit

struct OxideEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetStore.Snapshot
}

/// The app reloads the widgets whenever something changes.
struct OxideProvider: TimelineProvider {
    private var sample: OxideEntry {
        let song = WidgetStore.Entry(id: "", title: "Song title", artist: "Artist")
        return OxideEntry(date: Date(), snapshot: WidgetStore.Snapshot(now: song, picks: Array(repeating: song, count: 8)))
    }

    func placeholder(in context: Context) -> OxideEntry { sample }

    func getSnapshot(in context: Context, completion: @escaping (OxideEntry) -> Void) {
        let snapshot = WidgetStore.load()
        // The widget gallery should not look empty before the first song.
        completion(context.isPreview && snapshot.now == nil ? sample : OxideEntry(date: Date(), snapshot: snapshot))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<OxideEntry>) -> Void) {
        var snapshot = WidgetStore.load()
        var entries = [OxideEntry(date: Date(), snapshot: snapshot)]
        // If the app is closed mid-song it cannot say so, so stop claiming to play when the song ends.
        if let end = snapshot.span?.upperBound {
            snapshot.playing = false
            snapshot.position = snapshot.duration
            entries.append(OxideEntry(date: max(end.addingTimeInterval(5), Date()), snapshot: snapshot))
        }
        // A widget that cannot see the app's folder has to fetch the covers itself.
        let shown = [snapshot.now].compactMap { $0 } + snapshot.picks
        WidgetStore.fetchPictures(shown) { _ in completion(Timeline(entries: entries, policy: .never)) }
    }
}

private let accent = Color(red: 0.95, green: 0.40, blue: 0.15)

/// The cover, dimmed enough to read on, or a plain gradient without one.
private struct Backdrop: View {
    let art: String?

    var body: some View {
        let chosen = WidgetStore.load().colours.flatMap { $0.count == 2 ? $0 : nil }
        ZStack {
            LinearGradient(colors: chosen?.map(rgb) ?? fromCover, startPoint: .topLeading, endPoint: .bottomTrailing)
            // Picked colours show as they are; otherwise the small widget fills itself with the cover.
            if chosen == nil, let art, let image = WidgetStore.image(art) {
                Color.clear
                    .overlay { Image(uiImage: image).resizable().scaledToFill() }
                    .clipped()
                LinearGradient(colors: [.black.opacity(0.35), .black.opacity(0.82)], startPoint: .top, endPoint: .bottom)
            }
        }
    }
}

private func rgb(_ hex: Int) -> Color {
    Color(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
}

/// The current cover's average colour, fading to near black.
private var fromCover: [Color] {
    let dark = Color(red: 0.07, green: 0.05, blue: 0.07)
    guard let id = WidgetStore.load().now?.id, let image = WidgetStore.image(id) else {
        return [Color(red: 0.42, green: 0.14, blue: 0.24), dark]
    }
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    format.preferredRange = .standard
    // Drawn into one pixel, a picture averages itself.
    let dot = UIGraphicsImageRenderer(size: CGSize(width: 1, height: 1), format: format).image { _ in
        image.draw(in: CGRect(x: 0, y: 0, width: 1, height: 1))
    }
    guard let data = dot.cgImage?.dataProvider?.data, let bytes = CFDataGetBytePtr(data) else { return [dark, dark] }
    var hue: CGFloat = 0, saturation: CGFloat = 0, brightness: CGFloat = 0, alpha: CGFloat = 0
    // The bytes come blue first on iPhone.
    UIColor(red: CGFloat(bytes[2]) / 255, green: CGFloat(bytes[1]) / 255, blue: CGFloat(bytes[0]) / 255, alpha: 1)
        .getHue(&hue, saturation: &saturation, brightness: &brightness, alpha: &alpha)
    return [Color(hue: Double(hue), saturation: Double(min(saturation * 1.3, 1)), brightness: 0.45), dark]
}

private struct Surface: ViewModifier {
    @Environment(\.widgetFamily) private var family
    let art: String?

    private var onLockScreen: Bool {
        family == .accessoryRectangular || family == .accessoryCircular || family == .accessoryInline
    }

    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 17.0, *) {
            content.containerBackground(for: .widget) {
                if onLockScreen { Color.clear } else { Backdrop(art: art) }
            }
        } else if onLockScreen {
            content
        } else {
            content.padding(14).background(Backdrop(art: art))
        }
    }
}

private extension View {
    func surface(art: String? = nil) -> some View { modifier(Surface(art: art)) }
}

private struct Cover: View {
    let id: String
    var corner: CGFloat = 10

    var body: some View {
        Color.white.opacity(0.14)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image = WidgetStore.image(id) {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    Image(systemName: "music.note").foregroundStyle(.white.opacity(0.7))
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
    }
}

/// Play, pause and skip. Widgets got buttons in iOS 17; before that a tap just opens the app.
private struct ControlButton: View {
    let action: String
    let symbol: String
    var size: CGFloat = 32
    var filled = false

    var body: some View {
        if #available(iOS 17.0, *) {
            Button(intent: PlayerButtonIntent(action)) {
                Image(systemName: symbol)
                    .font(.system(size: size * 0.45, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: size, height: size)
                    .background(Circle().fill(filled ? accent : Color.white.opacity(0.16)))
            }
            .buttonStyle(.plain)
        }
    }
}

/// The system moves this along by itself, which is the only motion a widget is allowed.
private struct SongProgress: View {
    let snapshot: WidgetStore.Snapshot

    var body: some View {
        Group {
            if let span = snapshot.span {
                ProgressView(timerInterval: span, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() })
            } else {
                let total = max(snapshot.duration ?? 0, 1)
                ProgressView(value: min(max(snapshot.position ?? 0, 0), total), total: total)
            }
        }
        .progressViewStyle(.linear)
        .tint(accent)
    }
}

/// A button without a background, for the lock screen, which draws everything in one colour.
private struct LockButton: View {
    let action: String
    let symbol: String

    var body: some View {
        if #available(iOS 17.0, *) {
            Button(intent: PlayerButtonIntent(action)) {
                Image(systemName: symbol)
                    .font(.system(size: 15, weight: .bold))
                    .frame(maxWidth: .infinity, minHeight: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }
}

/// The round lock screen widget: the song's progress around a play button.
private struct LockDial: View {
    let snapshot: WidgetStore.Snapshot

    /// A small record, with the song's progress round its edge and play or pause on its label.
    private var dial: some View {
        ZStack {
            AccessoryWidgetBackground()
            ForEach([8, 12, 16], id: \.self) { inset in
                Circle().strokeBorder(Color.white.opacity(0.4), lineWidth: 1).padding(CGFloat(inset))
            }
            if let span = snapshot.span {
                ProgressView(timerInterval: span, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() })
                    .progressViewStyle(.circular)
            } else {
                let total = max(snapshot.duration ?? 0, 1)
                Gauge(value: min(max(snapshot.position ?? 0, 0), total), in: 0...total) { EmptyView() }
                    .gaugeStyle(.accessoryCircularCapacity)
            }
            ZStack {
                Circle().fill(Color.white)
                // Cut out of the label, so it shows in the one colour the lock screen allows.
                Image(systemName: snapshot.playing ? "pause.fill" : "play.fill")
                    .font(.system(size: 11, weight: .black))
                    .blendMode(.destinationOut)
            }
            .compositingGroup()
            .frame(width: 26, height: 26)
        }
    }

    var body: some View {
        if #available(iOS 17.0, *) {
            Button(intent: PlayerButtonIntent("toggle")) { dial }
                .buttonStyle(.plain)
        } else {
            dial
        }
    }
}

struct NowPlayingView: View {
    @Environment(\.widgetFamily) private var family
    let entry: OxideEntry

    private var snapshot: WidgetStore.Snapshot { entry.snapshot }
    private var playSymbol: String { snapshot.playing ? "pause.fill" : "play.fill" }

    var body: some View {
        content
            .foregroundStyle(.white)
            .widgetURL(URL(string: "oxide://open"))
            .surface(art: family == .systemSmall ? snapshot.now?.id : nil)
    }

    @ViewBuilder private var content: some View {
        switch family {
        case .accessoryCircular:
            LockDial(snapshot: snapshot)
        case .accessoryInline:
            Label(snapshot.now.map { "\($0.title) · \($0.artist)" } ?? "Open Oxide", systemImage: "music.note")
        case .accessoryRectangular:
            if let now = snapshot.now {
                VStack(alignment: .leading, spacing: 1) {
                    Text(now.title).font(.headline).lineLimit(1).widgetAccentable()
                    Text(now.artist).font(.caption2).opacity(0.8).lineLimit(1)
                    HStack(spacing: 0) {
                        LockButton(action: "previous", symbol: "backward.fill")
                        LockButton(action: "toggle", symbol: playSymbol)
                        LockButton(action: "next", symbol: "forward.fill")
                    }
                    SongProgress(snapshot: snapshot)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                Label("Open Oxide to start", systemImage: "play.circle.fill")
                    .font(.headline)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        case .systemSmall:
            if let now = snapshot.now {
                VStack(alignment: .leading, spacing: 3) {
                    Spacer(minLength: 0)
                    Text(now.title).font(.subheadline.weight(.bold)).lineLimit(2)
                    Text(now.artist).font(.caption2).opacity(0.75).lineLimit(1)
                    HStack(spacing: 8) {
                        SongProgress(snapshot: snapshot)
                        ControlButton(action: "toggle", symbol: playSymbol, filled: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                NothingYet()
            }
        default:
            if let now = snapshot.now {
                HStack(spacing: 14) {
                    Cover(id: now.id, corner: 14)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(now.title).font(.headline).lineLimit(1)
                        Text(now.artist).font(.subheadline).opacity(0.7).lineLimit(1)
                        Spacer(minLength: 4)
                        SongProgress(snapshot: snapshot)
                        Spacer(minLength: 4)
                        HStack(spacing: 0) {
                            ControlButton(action: "previous", symbol: "backward.fill")
                            Spacer(minLength: 0)
                            ControlButton(action: "toggle", symbol: playSymbol, size: 40, filled: true)
                            Spacer(minLength: 0)
                            ControlButton(action: "next", symbol: "forward.fill")
                        }
                    }
                }
            } else {
                NothingYet()
            }
        }
    }
}

private struct NothingYet: View {
    var body: some View {
        VStack(spacing: 6) {
            Image(systemName: "play.circle.fill").font(.largeTitle).foregroundStyle(accent)
            Text("Play something in Oxide")
                .font(.footnote.weight(.semibold))
                .multilineTextAlignment(.center)
            Text(WidgetStore.diagnosis)
                .font(.system(size: 9))
                .opacity(0.5)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct QuickPicksView: View {
    @Environment(\.widgetFamily) private var family
    let entry: OxideEntry

    private func link(_ pick: WidgetStore.Entry) -> URL {
        URL(string: "oxide://play/\(pick.id)") ?? URL(string: "oxide://open")!
    }

    var body: some View {
        content
            .foregroundStyle(.white)
            .surface()
    }

    @ViewBuilder private var content: some View {
        let picks = entry.snapshot.picks
        if family == .accessoryRectangular {
            VStack(alignment: .leading, spacing: 1) {
                Label("Play something", systemImage: "play.circle.fill").font(.caption2.weight(.semibold))
                Text(picks.first?.title ?? "Open Oxide").font(.headline).lineLimit(1)
                if let first = picks.first { Text(first.artist).font(.caption).lineLimit(1) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .widgetURL(picks.first.map(link))
        } else if picks.isEmpty {
            NothingYet()
        } else if family == .systemMedium {
            VStack(alignment: .leading, spacing: 8) {
                Text("Quick picks").font(.subheadline.weight(.bold))
                HStack(alignment: .top, spacing: 10) {
                    ForEach(Array(picks.prefix(4).enumerated()), id: \.offset) { _, pick in
                        Link(destination: link(pick)) {
                            VStack(alignment: .leading, spacing: 4) {
                                Cover(id: pick.id)
                                Text(pick.title).font(.caption2.weight(.semibold)).lineLimit(1)
                            }
                        }
                    }
                }
            }
            .frame(maxHeight: .infinity, alignment: .top)
        } else {
            VStack(alignment: .leading, spacing: 7) {
                Text("Quick picks").font(.headline)
                ForEach(Array(picks.prefix(6).enumerated()), id: \.offset) { _, pick in
                    Link(destination: link(pick)) {
                        HStack(spacing: 10) {
                            Cover(id: pick.id, corner: 7)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(pick.title).font(.footnote.weight(.semibold)).lineLimit(1)
                                Text(pick.artist).font(.caption2).opacity(0.7).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "play.fill").font(.caption).foregroundStyle(accent)
                        }
                        .frame(maxHeight: 38)
                    }
                }
            }
            .frame(maxHeight: .infinity, alignment: .top)
        }
    }
}

struct NowPlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NowPlaying", provider: OxideProvider()) { entry in
            NowPlayingView(entry: entry)
        }
        .configurationDisplayName("Now Playing")
        .description("The current song, with play and skip.")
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

@main
struct OxideWidgets: WidgetBundle {
    var body: some Widget {
        NowPlayingWidget()
        QuickPicksWidget()
        if #available(iOS 16.2, *) {
            OxideLiveActivity()
        }
    }
}
