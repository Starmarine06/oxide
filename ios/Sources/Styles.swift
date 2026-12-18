import Shared
import SwiftUI

/// Oxide's own loading mark, drawn like the logo: an orange ring round five sound-wave bars.
/// The ring is swept round by a growing and shrinking arc while a ripple runs through the bars.
struct OxideLoader: View {
    var size: CGFloat = 28
    @Environment(\.colorScheme) private var scheme

    /// The logo's bars, tallest in the middle.
    private let shape: [Double] = [0.29, 0.69, 0.87, 0.69, 0.29]

    var body: some View {
        let line = size * 0.094
        let orange = LinearGradient(
            colors: [Color(hex: 0xFF863D), Color(hex: 0xEE551E)], startPoint: .top, endPoint: .bottom
        )
        // Cream on dark screens, as in the logo; dark brown where the screen is light.
        let bars = scheme == .dark ? Color(hex: 0xFFF1E4) : Color(hex: 0x2C170E)
        TimelineView(.animation) { time in
            let now = time.date.timeIntervalSinceReferenceDate
            ZStack {
                Circle().stroke(Color(hex: 0xFF863D).opacity(0.2), lineWidth: line)
                Circle()
                    .trim(from: 0, to: 0.3 + 0.5 * (0.5 + 0.5 * sin(now * 2.4)))
                    .stroke(orange, style: StrokeStyle(lineWidth: line, lineCap: .round))
                    .rotationEffect(.degrees(now * 200 - 90))
                HStack(spacing: size * 0.04) {
                    ForEach(0..<5, id: \.self) { bar in
                        let ripple = 0.55 + 0.45 * sin(now * 5.5 - Double(bar) * 0.9)
                        Capsule()
                            .fill(bars)
                            .frame(width: size * 0.066, height: max(size * 0.066, size * 0.5 * CGFloat(shape[bar] * ripple)))
                    }
                }
            }
            .padding(line / 2)
            .frame(width: size, height: size)
        }
        .accessibilityLabel("Loading")
    }
}

/// The chosen background of the scrolling screens.
struct ScreenBackground: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look

    var body: some View {
        switch look.scenery {
        case .plain:
            Color(.systemBackground).ignoresSafeArea()
        case .colours:
            LinearGradient(colors: [Color(hex: look.top), Color(hex: look.bottom)], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
        case .cover:
            ZStack {
                Color.black
                GeometryReader { space in
                    Artwork(url: model.playback.current?.artwork, radius: 0, shines: false)
                        .frame(width: space.size.height, height: space.size.height)
                        .position(x: space.size.width / 2, y: space.size.height / 2)
                        .blur(radius: 70)
                        .saturation(look.colour / 100 * 1.9)
                }
                Color.black.opacity(0.62)
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
    }
}

/// The cover on a record that turns while the music plays.
struct DiscArt: View {
    let url: String?
    let spinning: Bool
    /// Degrees turned before the last pause.
    @State private var turned = 0.0
    @State private var since: Date?

    var body: some View {
        TimelineView(.animation(paused: !spinning)) { time in
            record.rotationEffect(.degrees(turned + (since.map { time.date.timeIntervalSince($0) * 36 } ?? 0)))
        }
        .aspectRatio(1, contentMode: .fit)
        .onAppear { since = spinning ? Date() : nil }
        .onChange(of: spinning) { now in
            if let since { turned += Date().timeIntervalSince(since) * 36 }
            since = now ? Date() : nil
        }
    }

    private var record: some View {
        GeometryReader { space in
            let side = min(space.size.width, space.size.height)
            ZStack {
                Circle().fill(Color(hex: 0x0C0C10))
                ForEach(0..<14, id: \.self) { ring in
                    Circle().strokeBorder(Color.white.opacity(ring % 3 == 0 ? 0.13 : 0.06), lineWidth: 1)
                        .padding(CGFloat(ring) * side * 0.018 + 4)
                }
                Artwork(url: url, radius: 0, shines: false)
                    .frame(width: side * 0.48, height: side * 0.48)
                    .clipShape(Circle())
                Circle().fill(Color(hex: 0x0C0C10)).frame(width: side * 0.035, height: side * 0.035)
                // A still highlight would hide the turning, so this one goes round too.
                Circle().fill(AngularGradient(colors: [.clear, .white.opacity(0.12), .clear, .clear, .white.opacity(0.08), .clear],
                                              center: .center))
            }
            .frame(width: side, height: side)
            .position(x: space.size.width / 2, y: space.size.height / 2)
        }
    }
}

/// Home's picks as a list of rows.
struct PickList: View {
    @EnvironmentObject var model: Model
    let songs: [Song]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Jump back in").font(.title2.bold())
            ForEach(Array(songs.prefix(6)), id: \.key) { song in
                Button { model.playback.start(song: song) } label: {
                    HStack(spacing: 12) {
                        Artwork(url: song.artwork, radius: 8, shines: false).frame(width: 52, height: 52)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(song.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                            Text(song.artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                        Image(systemName: "play.fill").foregroundStyle(.secondary)
                    }
                    .padding(8)
                    .background(Color.primary.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .contextMenu { SongActions(song: song) }
            }
        }
        .padding(.horizontal, 20)
    }
}

/// Home's picks as large covers.
struct BigCards: View {
    @EnvironmentObject var model: Model
    let songs: [Song]

    var body: some View {
        VStack(spacing: 14) {
            ForEach(Array(songs.prefix(4)), id: \.key) { song in
                Button { model.playback.start(song: song) } label: {
                    Color.clear
                        .frame(height: 190)
                        .overlay {
                            // The picture is square, so it is sized by the width and cropped.
                            GeometryReader { space in
                                Artwork(url: song.artwork, radius: 0)
                                    .frame(width: space.size.width, height: space.size.width)
                                    .position(x: space.size.width / 2, y: space.size.height / 2)
                            }
                            .allowsHitTesting(false)
                        }
                        .overlay {
                            LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .center, endPoint: .bottom)
                        }
                        .overlay(alignment: .bottomLeading) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(song.title).font(.title3.bold()).lineLimit(1)
                                Text(song.artist).font(.subheadline).opacity(0.8).lineLimit(1)
                            }
                            .foregroundStyle(.white)
                            .padding(14)
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .contextMenu { SongActions(song: song) }
            }
        }
        .padding(.horizontal, 20)
    }
}

/// Tiles that jump straight to what the listener keeps.
struct Shortcuts: View {
    @EnvironmentObject var model: Model

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 10), count: 2)

    var body: some View {
        let saved = model.library.data
        LazyVGrid(columns: columns, spacing: 10) {
            tile("Liked", "\(saved.liked.count) songs", "heart.fill", .pink, .liked)
            tile("Downloads", "\(saved.downloads.count) songs", "arrow.down.circle.fill", .green, .downloads)
            tile("Playlists", "\(saved.playlists.count) saved", "music.note.list", .purple, .playlists)
            tile("History", "\(saved.history.count) songs", "clock.fill", .orange, .history)
        }
        .padding(.horizontal, 20)
    }

    private func tile(_ title: String, _ detail: String, _ icon: String, _ tint: Color, _ route: Route) -> some View {
        NavigationLink(value: route) {
            HStack(spacing: 10) {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundStyle(.white)
                    .frame(width: 40, height: 40)
                    .background(tint.gradient, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.subheadline.weight(.semibold)).lineLimit(1)
                    Text(detail).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(8)
            .background(Color.primary.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// The listener's own playlists, side by side.
struct PlaylistShelf: View {
    @EnvironmentObject var model: Model

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Your playlists").font(.title2.bold()).padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(Array(model.library.data.playlists.enumerated()), id: \.offset) { _, playlist in
                        NavigationLink(value: Route.mine(key: playlist.key)) {
                            face(playlist.name, "\(playlist.songs.count) songs") {
                                Artwork(url: playlist.songs.first?.artwork, radius: 12)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    // Also what shows before there is any playlist.
                    NavigationLink(value: Route.playlists) {
                        face("New playlist", "Make one") {
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(Color.primary.opacity(0.08))
                                .overlay { Image(systemName: "plus").font(.largeTitle).foregroundStyle(.secondary) }
                        }
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 20)
            }
        }
    }

    private func face<Picture: View>(_ title: String, _ detail: String, @ViewBuilder picture: () -> Picture) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            picture().frame(width: 130, height: 130)
            Text(title).font(.subheadline).lineLimit(1)
            Text(detail).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
        }
        .frame(width: 130, alignment: .leading)
    }
}
