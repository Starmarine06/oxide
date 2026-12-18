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
    /// How far a swipe has pulled the bar sideways.
    @State private var pull: CGFloat = 0

    var body: some View {
        let song = model.playback.current
        HStack(spacing: 12) {
            Button { if song != nil { model.showPlayer = true } } label: {
                HStack(spacing: 12) {
                    Artwork(url: song?.artwork, radius: 8, shines: false).frame(width: 38, height: 38)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(song?.title ?? "Not Playing").font(.subheadline.weight(.semibold)).lineLimit(1)
                        if let message = model.notice {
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
        // Gaps in the bar belong to the bar, so a tap there does not reach the list underneath.
        .contentShape(Rectangle())
        .onTapGesture { if song != nil { model.showPlayer = true } }
        .offset(x: pull)
        // Swipe left for the next song, right for the one before.
        .simultaneousGesture(
            DragGesture(minimumDistance: 24)
                .onChanged { drag in
                    guard song != nil, abs(drag.translation.width) > abs(drag.translation.height) else { return }
                    pull = drag.translation.width / 4
                }
                .onEnded { drag in
                    defer { withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { pull = 0 } }
                    guard song != nil, abs(drag.translation.width) > abs(drag.translation.height),
                          abs(drag.translation.width) > 50 else { return }
                    if drag.translation.width < 0 {
                        model.playback.onNext()
                    } else if model.playback.index > 0 {
                        model.playback.select(target: model.playback.index - 1)
                    } else {
                        model.playback.seek(seconds: 0)
                    }
                }
        )
    }

    @ViewBuilder private var controls: some View {
        if model.playback.loading {
            OxideLoader(size: 22).frame(width: 32, height: 40)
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
    @Namespace private var space
    @State private var showJam = false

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
                .animation(.spring(response: 0.5, dampingFraction: 0.86), value: pane)
                .padding(.horizontal, 26)
            }
        }
        .environment(\.colorScheme, .dark)
        .foregroundStyle(.white)
        .sheet(isPresented: $showJam) {
            NavigationStack {
                JamScreen(padded: false)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showJam = false } } }
            }
            .environmentObject(model).environmentObject(look).tint(look.accent)
        }
        .onAppear {
            #if targetEnvironment(simulator)
            let wanted = UserDefaults.standard.string(forKey: "screen")
            if wanted == "lyrics" { pane = .lyrics }
            if wanted == "queue" { pane = .queue }
            #endif
        }
    }

    @ViewBuilder private func middle(_ song: Song) -> some View {
        // Kept outside the switch, so that it stays put between lyrics and queue.
        if pane != .art { compact(song) }
        switch pane {
        case .art:
            Spacer(minLength: 16)
            if look.disc {
                DiscArt(url: song.artwork, spinning: model.playback.playing)
                    .matchedGeometryEffect(id: "art", in: space)
                    .shadow(color: .black.opacity(0.5), radius: 26, y: 16)
            } else {
                Artwork(url: song.artwork, radius: 14)
                    .matchedGeometryEffect(id: "art", in: space)
                    .shadow(color: .black.opacity(0.5), radius: 26, y: 16)
                    .scaleEffect(model.playback.playing || model.playback.loading ? 1 : 0.82)
                    .animation(.spring(response: 0.45, dampingFraction: 0.7), value: model.playback.playing)
            }
            Spacer(minLength: 16)
            titles(song).transition(.opacity)
        case .lyrics:
            LyricsPane(song: song).transition(.opacity.combined(with: .offset(y: 36)))
        case .queue:
            QueuePane().transition(.opacity.combined(with: .offset(y: 36)))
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
                Text(model.notice ?? song.artist).font(.title3).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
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
                    OxideLoader(size: 20).frame(width: 34, height: 34).surface(17)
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
            Artwork(url: song.artwork, radius: 8)
                .matchedGeometryEffect(id: "art", in: space)
                .frame(width: 58, height: 58)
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
                OxideLoader(size: 44)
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
            Button { showJam = true } label: {
                Image(systemName: "person.2.wave.2").font(.title3)
                    .frame(width: 36, height: 36)
                    .background(Circle().fill(.white.opacity(model.together.jam.active ? 0.25 : 0)))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Oxide Jam")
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
        Button { pane = pane == wanted ? .art : wanted } label: {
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
            OxideLoader(size: 40).frame(maxWidth: .infinity, maxHeight: .infinity)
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

    private let spring = Animation.spring(response: 0.6, dampingFraction: 0.82)

    var body: some View {
        ScrollViewReader { reader in
            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .center, spacing: 24) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { index, line in
                        text(index, line)
                    }
                }
                // Room above and below, so that the first and last lines can reach the middle.
                .padding(.vertical, 170)
                .animation(spring, value: active)
            }
            .onAppear { if active >= 0 { reader.scrollTo(active, anchor: UnitPoint(x: 0.5, y: 0.4)) } }
            .onChange(of: active) { line in
                if line >= 0 { withAnimation(.spring(response: 0.75, dampingFraction: 0.86)) {
                    reader.scrollTo(line, anchor: UnitPoint(x: 0.5, y: 0.4))
                } }
            }
        }
        .mask(
            LinearGradient(
                stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.1),
                        .init(color: .black, location: 0.88), .init(color: .clear, location: 1)],
                startPoint: .top, endPoint: .bottom
            )
        )
    }

    /// The line being sung is large and bright; the rest shrink, dim and blur with distance.
    private func text(_ index: Int, _ line: Line) -> some View {
        let timed = line.time >= 0
        let current = index == active
        let distance = Double(active >= 0 ? abs(index - active) : index + 1)
        return Text(line.text.isEmpty ? "♪" : line.text)
            .font(.system(size: 32, weight: .bold))
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20)
            .frame(maxWidth: .infinity, alignment: .center)
            .scaleEffect(timed && !current ? 0.78 : 1, anchor: .center)
            .opacity(!timed ? 0.9 : current ? 1 : max(0.22, 0.55 - distance * 0.08))
            .blur(radius: timed && !current ? min(distance * 0.9, 3.5) : 0)
            .contentShape(Rectangle())
            .onTapGesture { if timed { model.playback.seek(seconds: line.time) } }
            .contextMenu {
                Button { shareCard(line.text) } label: { Label("Share Lyric", systemImage: "square.and.arrow.up") }
            }
            .id(index)
    }

    /// Turns a line into a picture to send, with the song's name under it.
    @MainActor private func shareCard(_ text: String) {
        guard let song = model.playback.current, !text.isEmpty else { return }
        let renderer = ImageRenderer(content: LyricCard(text: text, title: song.title, artist: song.artist))
        renderer.scale = 3
        if let image = renderer.uiImage {
            present(UIActivityViewController(activityItems: [image], applicationActivities: nil))
        }
    }
}

/// The picture made by Share Lyric.
private struct LyricCard: View {
    let text: String
    let title: String
    let artist: String

    var body: some View {
        VStack(spacing: 28) {
            Spacer(minLength: 0)
            Text(text)
                .font(.system(size: 44, weight: .bold))
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.5)
            Spacer(minLength: 0)
            VStack(spacing: 4) {
                Text(title).font(.headline)
                Text(artist).font(.subheadline).opacity(0.8)
                Text("Oxide").font(.caption.weight(.bold)).opacity(0.6).padding(.top, 10)
            }
        }
        .foregroundStyle(.white)
        .padding(48)
        .frame(width: 600, height: 750)
        .background(LinearGradient(
            colors: [Color(red: 0.95, green: 0.40, blue: 0.15), Color(red: 0.35, green: 0.08, blue: 0.20)],
            startPoint: .topLeading, endPoint: .bottomTrailing
        ))
    }
}

/// A small moving bar that shows what is playing.
private struct Bars: View {
    let playing: Bool

    var body: some View {
        if #available(iOS 17.0, *) {
            Image(systemName: "waveform").symbolEffect(.variableColor.iterative, isActive: playing)
        } else {
            Image(systemName: "waveform")
        }
    }
}

private struct QueuePane: View {
    @EnvironmentObject var model: Model

    private var current: Int { Int(model.playback.index) }

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                Text("Queue").font(.title3.bold())
                Spacer()
                chip("shuffle", false, "Shuffle what is next") { model.playback.shuffleUpcoming() }
                chip(model.playback.repeatingOne ? "repeat.1" : "repeat", model.playback.repeating, "Repeat") {
                    model.playback.cycleRepeat()
                }
            }
            ScrollViewReader { reader in
                list.onAppear { reader.scrollTo(current, anchor: .top) }
            }
        }
    }

    private var list: some View {
        let queue = model.playback.queue
        return List {
            if current > 0 { section("History", 0..<current, queue, dim: true) }
            if queue.indices.contains(current) { section("Now Playing", current..<(current + 1), queue, dim: false) }
            if current + 1 < queue.count { section("Playing Next", (current + 1)..<queue.count, queue, dim: false) }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .animation(.spring(response: 0.45, dampingFraction: 0.85), value: queue.map { $0.key })
    }

    private func section(_ title: String, _ range: Range<Int>, _ queue: [Song], dim: Bool) -> some View {
        Section {
            ForEach(Array(range), id: \.self) { index in
                row(index, queue[index], dim: dim)
            }
            .onDelete { offsets in
                for offset in offsets.sorted(by: >) { model.playback.remove(target: Int32(range.lowerBound + offset)) }
                model.refresh()
            }
            .onMove { offsets, destination in
                guard let from = offsets.first else { return }
                let start = range.lowerBound
                model.playback.move(from: Int32(start + from), to: Int32(start + (destination > from ? destination - 1 : destination)))
                model.refresh()
            }
        } header: {
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(.white.opacity(0.6)).textCase(nil)
        }
    }

    private func row(_ index: Int, _ song: Song, dim: Bool) -> some View {
        let now = index == current
        return Button { model.playback.select(target: Int32(index)) } label: {
            HStack(spacing: 12) {
                Artwork(url: song.artwork, radius: 8, shines: false).frame(width: 50, height: 50)
                VStack(alignment: .leading, spacing: 2) {
                    Text(song.title).font(.body.weight(.semibold)).lineLimit(1)
                    Text(song.artist).font(.subheadline).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                }
                Spacer(minLength: 0)
                if now { Bars(playing: model.playback.playing) }
            }
            .opacity(dim ? 0.5 : 1)
            .padding(.vertical, 6)
            .padding(.horizontal, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .id(index)
        .listRowBackground(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(.white.opacity(now ? 0.14 : 0))
                .padding(.horizontal, 0)
        )
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets(top: 1, leading: 0, bottom: 1, trailing: 0))
    }

    private func chip(_ icon: String, _ on: Bool, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.subheadline.weight(.semibold)).frame(width: 40, height: 32)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(.white.opacity(on ? 0.35 : 0.14)))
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
