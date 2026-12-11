import AVKit
import MediaPlayer
import Shared
import SwiftUI

/// The mini player in Apple's bar, which has less room once the bar has collapsed.
@available(iOS 26.0, *)
struct AccessoryPlayer: View {
    @Environment(\.tabViewBottomAccessoryPlacement) private var placement

    var body: some View {
        MiniPlayer(compact: placement == .inline)
    }
}

struct MiniPlayer: View {
    @EnvironmentObject var model: Model
    var compact = false

    var body: some View {
        let song = model.playback.current
        HStack(spacing: 12) {
            Button { if song != nil { model.showPlayer = true } } label: {
                HStack(spacing: 12) {
                    Artwork(url: song?.artwork, radius: 8, shines: false).frame(width: 38, height: 38)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(song?.title ?? "Not Playing").font(.subheadline.weight(.semibold)).lineLimit(1)
                        if let message = model.playback.message {
                            Text(message).font(.caption2).foregroundStyle(.red).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if song != nil { controls }
        }
        .padding(.horizontal, 12)
    }

    @ViewBuilder private var controls: some View {
        if model.playback.loading {
            ProgressView().frame(width: 32, height: 40)
        } else {
            Button { model.playback.toggle() } label: {
                Image(systemName: model.playback.playing ? "pause.fill" : "play.fill").font(.title3).frame(width: 32, height: 40)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(model.playback.playing ? "Pause" : "Play")
        }
        if !compact {
            Button { model.playback.onNext() } label: {
                Image(systemName: "forward.fill").font(.title3).frame(width: 36, height: 40)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Next")
        }
    }
}

private enum Pane { case art, lyrics, queue }

struct NowPlaying: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @State private var pane = Pane.art

    var body: some View {
        ZStack {
            backdrop
            if let song = model.playback.current {
                VStack(spacing: 0) {
                    Capsule().fill(.white.opacity(0.4)).frame(width: 40, height: 5).padding(.top, 10)
                    middle(song)
                    controls
                    bottom
                }
                .padding(.horizontal, 26)
            }
        }
        .environment(\.colorScheme, .dark)
        .foregroundStyle(.white)
        .onAppear {
            #if targetEnvironment(simulator)
            let wanted = UserDefaults.standard.string(forKey: "screen")
            if wanted == "lyrics" { pane = .lyrics }
            if wanted == "queue" { pane = .queue }
            #endif
        }
    }

    @ViewBuilder private func middle(_ song: Song) -> some View {
        switch pane {
        case .art:
            Spacer(minLength: 16)
            Artwork(url: song.artwork, radius: 14)
                .shadow(color: .black.opacity(0.5), radius: 26, y: 16)
                .scaleEffect(model.playback.playing || model.playback.loading ? 1 : 0.82)
                .animation(.spring(response: 0.45, dampingFraction: 0.7), value: model.playback.playing)
            Spacer(minLength: 16)
            titles(song)
        case .lyrics:
            compact(song)
            LyricsPane(song: song)
        case .queue:
            compact(song)
            QueuePane()
        }
    }

    private var backdrop: some View {
        ZStack {
            Color.black
            GeometryReader { space in
                Artwork(url: model.playback.current?.artwork, radius: 0, shines: false)
                    .frame(width: space.size.height, height: space.size.height)
                    .position(x: space.size.width / 2, y: space.size.height / 2)
                    .blur(radius: 70)
                    .saturation(look.colour / 100 * 1.9)
            }
            Color.black.opacity(0.8 - look.colour / 100 * 0.42)
        }
        .ignoresSafeArea()
    }

    private func titles(_ song: Song) -> some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text(song.title).font(.title3.bold()).lineLimit(1)
                Text(model.playback.message ?? song.artist).font(.title3).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
            }
            Spacer(minLength: 0)
            Button { model.account.toggleLike(song: song) } label: {
                circle(model.library.isLiked(song: song) ? "star.fill" : "star")
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Favourite")
            Button {
                if !model.library.isDownloaded(song: song) { model.playback.download(song: song) }
            } label: {
                if model.playback.isDownloading(song: song) {
                    ProgressView().frame(width: 34, height: 34).surface(17)
                } else {
                    circle(model.library.isDownloaded(song: song) ? "checkmark" : "arrow.down")
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(model.library.isDownloaded(song: song) ? "Downloaded" : "Download")
            Menu { more(song) } label: { circle("ellipsis") }
                .accessibilityLabel("More")
        }
    }

    private func circle(_ icon: String) -> some View {
        Image(systemName: icon).font(.headline).frame(width: 34, height: 34).surface(17)
    }

    @ViewBuilder private func more(_ song: Song) -> some View {
        SongActions(song: song)
        Button { model.playback.watch() } label: { Label("Watch Video", systemImage: "play.rectangle") }
        Menu {
            ForEach([0, 15, 30, 60], id: \.self) { minutes in
                Button(minutes == 0 ? "Off" : "\(minutes) minutes") { model.playback.sleep(minutes: Int32(minutes)) }
            }
        } label: { Label("Sleep Timer", systemImage: "moon.zzz") }
    }

    private func compact(_ song: Song) -> some View {
        HStack(spacing: 12) {
            Artwork(url: song.artwork, radius: 8).frame(width: 58, height: 58)
            VStack(alignment: .leading) {
                Text(song.title).font(.headline).lineLimit(1)
                Text(song.artist).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(.top, 18)
        .padding(.bottom, 8)
    }

    private var controls: some View {
        VStack(spacing: 18) {
            Scrubber()
            HStack(spacing: 44) {
                transport("backward.fill", 30, "Previous") { model.playback.onPrevious() }
                playButton
                transport("forward.fill", 30, "Next") { model.playback.onNext() }
            }
            HStack(spacing: 10) {
                Image(systemName: "speaker.fill").font(.caption)
                VolumeSlider().frame(height: 22)
                Image(systemName: "speaker.wave.3.fill").font(.caption)
            }
            .foregroundStyle(.white.opacity(0.65))
        }
        .padding(.top, 16)
    }

    private var playButton: some View {
        ZStack {
            if model.playback.loading {
                ProgressView().controlSize(.large)
            } else {
                transport(model.playback.playing ? "pause.fill" : "play.fill", 42, "Play or pause") {
                    model.playback.toggle()
                }
            }
        }
        .frame(width: 80, height: 80)
        .modifier(PlayDisc())
    }

    private func transport(_ icon: String, _ size: CGFloat, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: size)).frame(minWidth: 52, minHeight: 52).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }

    private var bottom: some View {
        HStack {
            toggle("quote.bubble", .lyrics, "Lyrics")
            Spacer()
            RoutePicker().frame(width: 36, height: 36)
            Spacer()
            toggle("list.bullet", .queue, "Queue")
        }
        .padding(.horizontal, 26)
        .frame(height: 52)
        .surface(26)
        .padding(.horizontal, 30)
        .padding(.vertical, 14)
    }

    private func toggle(_ icon: String, _ wanted: Pane, _ label: String) -> some View {
        Button { withAnimation { pane = pane == wanted ? .art : wanted } } label: {
            Image(systemName: icon).font(.title3)
                .frame(width: 36, height: 36)
                .background(Circle().fill(.white.opacity(pane == wanted ? 0.25 : 0)))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// Glossy puts the play button on a surface of its own.
private struct PlayDisc: ViewModifier {
    @EnvironmentObject var look: Look

    func body(content: Content) -> some View {
        if look.preset == .glossy {
            content.surface(40)
                .overlay(
                    RoundedRectangle(cornerRadius: look.radius(40), style: .continuous)
                        .stroke(look.accent, lineWidth: look.lacquer ? 2 : 0)
                        .allowsHitTesting(false)
                )
                .shadow(color: look.lacquer ? look.accent.opacity(0.6) : .clear, radius: 14)
        } else {
            content
        }
    }
}

private func clock(_ seconds: Double) -> String {
    let total = Int(max(0, seconds.isFinite ? seconds : 0))
    return String(format: "%d:%02d", total / 60, total % 60)
}

private struct Scrubber: View {
    @EnvironmentObject var model: Model
    @State private var start: Double?
    @State private var dragged: Double?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.5)) { _ in
            let duration = max(model.playback.duration, 1)
            let position = min(dragged ?? model.playback.position, duration)
            VStack(spacing: 6) {
                bar(position, duration)
                HStack {
                    Text(clock(position))
                    Spacer()
                    Text("-" + clock(model.playback.duration - position))
                }
                .font(.caption.monospacedDigit())
                .foregroundStyle(.white.opacity(0.6))
            }
        }
    }

    private func bar(_ position: Double, _ duration: Double) -> some View {
        GeometryReader { space in
            ScrubberTrack(fraction: position / duration, thick: dragged != nil)
                .frame(maxHeight: .infinity)
                .contentShape(Rectangle())
                // Moves from where the song is, wherever the finger lands.
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { drag in
                            let from = start ?? model.playback.position
                            start = from
                            let moved = Double(drag.translation.width / space.size.width) * duration
                            dragged = min(max(from + moved, 0), duration)
                        }
                        .onEnded { _ in
                            if let dragged { model.playback.seek(seconds: dragged) }
                            start = nil
                            dragged = nil
                        }
                )
        }
        .frame(height: 20)
    }
}

private struct ScrubberTrack: View {
    @EnvironmentObject var look: Look
    let fraction: Double
    let thick: Bool

    private var glow: Color {
        guard look.preset == .glossy else { return .clear }
        return look.lacquer ? look.accent : .white
    }

    var body: some View {
        GeometryReader { space in
            ZStack(alignment: .leading) {
                Capsule().fill(look.lacquer ? Color.black : Color.white.opacity(0.28))
                Capsule().fill(look.lacquer ? look.accent : Color.white)
                    .frame(width: space.size.width * CGFloat(fraction))
                    .shadow(color: glow, radius: 6)
            }
        }
        .frame(height: thick ? 11 : 7)
    }
}

private struct LyricsPane: View {
    @EnvironmentObject var model: Model
    let song: Song
    @State private var load: LyricsLoad?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.5)) { _ in
            lyrics
        }
        // The length arrives with the stream and helps find the right lyrics.
        .task(id: "\(song.key)|\(song.duration > 0)") { load = model.core.lyrics(song: song) }
    }

    @ViewBuilder private var lyrics: some View {
        if let lines = load?.lines, !lines.isEmpty {
            LyricsList(lines: lines, active: active(lines))
        } else if load?.lines == nil {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            Text("No lyrics found").foregroundStyle(.white.opacity(0.6)).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func active(_ lines: [Line]) -> Int {
        let position = model.playback.position + 0.3
        return lines.lastIndex { $0.time >= 0 && $0.time <= position } ?? -1
    }
}

private struct LyricsList: View {
    @EnvironmentObject var model: Model
    let lines: [Line]
    let active: Int

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 18) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { index, line in
                        text(index, line)
                    }
                }
                .padding(.vertical, 20)
            }
            .onAppear { if active >= 0 { reader.scrollTo(active, anchor: .center) } }
            .onChange(of: active) { line in
                if line >= 0 { withAnimation { reader.scrollTo(line, anchor: .center) } }
            }
        }
    }

    private func text(_ index: Int, _ line: Line) -> some View {
        Text(line.text.isEmpty ? "♪" : line.text)
            .font(line.time >= 0 ? .title.bold() : .title3)
            .foregroundStyle(.white.opacity(index == active || line.time < 0 ? 1 : 0.35))
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .onTapGesture { if line.time >= 0 { model.playback.seek(seconds: line.time) } }
            .id(index)
    }
}

private struct QueuePane: View {
    @EnvironmentObject var model: Model

    var body: some View {
        VStack(spacing: 6) {
            HStack(spacing: 10) {
                Text("Playing Next").font(.headline)
                Spacer()
                chip("shuffle", false, "Shuffle what is next") { model.playback.shuffleUpcoming() }
                chip(model.playback.repeatingOne ? "repeat.1" : "repeat", model.playback.repeating, "Repeat") {
                    model.playback.cycleRepeat()
                }
            }
            list
        }
    }

    private var list: some View {
        List {
            ForEach(Array(model.playback.queue.enumerated()), id: \.offset) { index, song in
                row(index, song)
            }
            .onDelete { offsets in
                for index in offsets.sorted(by: >) { model.playback.remove(target: Int32(index)) }
                model.refresh()
            }
            .onMove { offsets, destination in
                guard let from = offsets.first else { return }
                model.playback.move(from: Int32(from), to: Int32(destination > from ? destination - 1 : destination))
                model.refresh()
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private func row(_ index: Int, _ song: Song) -> some View {
        Button { model.playback.select(target: Int32(index)) } label: {
            HStack(spacing: 12) {
                Artwork(url: song.artwork, radius: 6, shines: false).frame(width: 42, height: 42)
                VStack(alignment: .leading) {
                    Text(song.title).lineLimit(1)
                    Text(song.artist).font(.footnote).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                }
                Spacer(minLength: 0)
                if index == Int(model.playback.index) { Image(systemName: "waveform") }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
    }

    private func chip(_ icon: String, _ on: Bool, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).frame(width: 44, height: 30)
                .background(Capsule().fill(.white.opacity(on ? 0.35 : 0.12)))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

private struct VolumeSlider: UIViewRepresentable {
    func makeUIView(context: Context) -> MPVolumeView {
        let view = MPVolumeView()
        view.tintColor = .white
        return view
    }

    func updateUIView(_ view: MPVolumeView, context: Context) {}
}

private struct RoutePicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = .white
        view.activeTintColor = .white
        return view
    }

    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}
