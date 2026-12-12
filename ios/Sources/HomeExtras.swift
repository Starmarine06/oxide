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

/// YouTube Music's "Quick picks": columns of four songs that swipe sideways. Tapping one starts its radio.
struct QuickPicks: View {
    @EnvironmentObject var model: Model
    let title: String
    let songs: [Song]

    var body: some View {
        let pages: [[Song]] = stride(from: 0, to: songs.count, by: 4).map { Array(songs[$0..<min($0 + 4, songs.count)]) }
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.title2.bold()).padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 16) {
                    ForEach(Array(pages.enumerated()), id: \.offset) { _, page in
                        VStack(spacing: 8) {
                            ForEach(Array(page.enumerated()), id: \.offset) { _, song in row(song) }
                        }
                        .frame(width: UIScreen.main.bounds.width - 70)
                    }
                }
                .padding(.horizontal, 20)
            }
        }
        .onAppear { WidgetBridge.picks(songs) }
        .onChange(of: songs.first?.key) { _ in WidgetBridge.picks(songs) }
    }

    private func row(_ song: Song) -> some View {
        Button { model.playback.start(song: song) } label: {
            HStack(spacing: 12) {
                Artwork(url: song.artwork, radius: 6, shines: false).frame(width: 48, height: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(song.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                    Text(song.artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu { SongActions(song: song) }
    }
}
