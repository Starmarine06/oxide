import SwiftUI
import Shared

/// Songs on the Home screen that can be played: the listener's history first, then the feed.
func homeSongs(model: Model, page: Page?) -> [Song] {
    var seen = Set<String>()
    var all: [Song] = []
    let fromFeed = page?.shelves.flatMap { $0.items.compactMap { $0.song } } ?? []
    for song in Array(model.library.data.history) + fromFeed where seen.insert(song.id).inserted {
        all.append(song)
    }
    return all
}

/// "Speed dial": Surprise me, Radio, and what was played lately.
struct SpeedDial: View {
    @EnvironmentObject var model: Model
    let songs: [Song]

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 12), count: 3)

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Speed dial").font(.title2.bold()).padding(.horizontal, 20)
            LazyVGrid(columns: columns, spacing: 12) {
                tile(title: "Surprise me", icon: "shuffle", tint: .accentColor) {
                    if let song = songs.randomElement() { model.playback.start(song: song) }
                }
                tile(title: "Radio", icon: "dot.radiowaves.left.and.right", tint: .pink) {
                    // Songs like the one playing now, or the last one played.
                    if let song = model.playback.current ?? songs.first { model.playback.start(song: song) }
                }
                ForEach(Array(songs.prefix(4)), id: \.key) { song in
                    Button { model.playback.start(song: song) } label: {
                        Color.clear
                            .aspectRatio(1, contentMode: .fit)
                            .overlay {
                                ZStack(alignment: .bottomLeading) {
                                    Artwork(url: song.artwork, radius: 16)
                                    LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .center, endPoint: .bottom)
                                    Text(song.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(.white)
                                        .lineLimit(1)
                                        .padding(8)
                                }
                            }
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .contextMenu { SongActions(song: song) }
                }
            }
            .padding(.horizontal, 20)
        }
    }

    private func tile(title: String, icon: String, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Color.clear
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    VStack(spacing: 8) {
                        Image(systemName: icon).font(.system(size: 30, weight: .semibold))
                        Text(title).font(.footnote.weight(.semibold)).lineLimit(1)
                    }
                    .foregroundStyle(.white)
                }
                .background(
                    LinearGradient(colors: [tint, tint.opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing),
                    in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                )
        }
        .buttonStyle(.plain)
    }
}

/// "Quick picks": a short list to start from, with Play all.
struct QuickPicks: View {
    @EnvironmentObject var model: Model
    let songs: [Song]

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Quick picks").font(.title2.bold())
                Spacer()
                Button {
                    model.playback.playAll(songs: songs, from: 0)
                } label: {
                    Label("Play all", systemImage: "play.fill").font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
            .padding(.horizontal, 20)
            ForEach(Array(songs.enumerated()), id: \.element.key) { index, song in
                SongRow(song: song) { model.playback.playAll(songs: songs, from: Int32(index)) }
                    .padding(.horizontal, 20)
            }
        }
    }
}
