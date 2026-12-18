import Shared
import SwiftUI

/// Home without a connection: what is on the phone, and a way back online.
struct OfflineHome: View {
    @EnvironmentObject var model: Model

    var body: some View {
        let songs = model.library.data.downloads
        // Songs heard while online are kept too, so they play here as well.
        let cached = model.library.cachedSongs().filter { kept in !songs.contains { $0.id == kept.id } }
        List {
            VStack(spacing: 8) {
                Image(systemName: "wifi.slash").font(.system(size: 38, weight: .semibold)).foregroundStyle(.secondary)
                Text(model.manualOffline ? "Offline mode is on" : "You are offline").font(.title3.bold())
                Text(model.manualOffline
                    ? "Only your downloaded songs play."
                    : "Your downloaded songs still play. Everything else comes back when you are online.")
                    .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                if model.manualOffline {
                    Button("Go Online") { model.setOffline(false) }
                        .buttonStyle(.borderedProminent).padding(.top, 6)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 12)
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
            if songs.isEmpty && cached.isEmpty {
                Text("No downloads yet. Download songs while you are online and they will play here.")
                    .foregroundStyle(.secondary).listRowSeparator(.hidden)
            }
            if !songs.isEmpty {
                PlayButtons(songs: songs)
                ForEach(Array(songs.enumerated()), id: \.offset) { index, song in
                    SongRow(song: song) { model.playback.playAll(songs: songs, from: Int32(index)) }
                }
            }
            if !cached.isEmpty {
                Text("Cached").font(.headline).listRowSeparator(.hidden).padding(.top, 8)
                PlayButtons(songs: cached)
                ForEach(Array(cached.enumerated()), id: \.offset) { index, song in
                    SongRow(song: song) { model.playback.playAll(songs: cached, from: Int32(index)) }
                }
            }
        }
        .listStyle(.plain)
        .barInset()
    }
}

/// Search without a connection looks through the downloaded songs.
struct OfflineSearch: View {
    @EnvironmentObject var model: Model
    let query: String

    var body: some View {
        let all = (model.library.data.downloads + model.library.cachedSongs())
            .reduce(into: [Song]()) { list, song in if !list.contains(where: { $0.id == song.id }) { list.append(song) } }
        let wanted = query.trimmingCharacters(in: .whitespaces).lowercased()
        let songs = wanted.isEmpty ? all : all.filter {
            $0.title.lowercased().contains(wanted) || $0.artist.lowercased().contains(wanted)
        }
        List {
            Label("Searching your downloads and cache", systemImage: "wifi.slash")
                .font(.subheadline).foregroundStyle(.secondary).listRowSeparator(.hidden).listRowBackground(Color.clear)
            if songs.isEmpty {
                Text("No downloaded songs match.").foregroundStyle(.secondary)
                    .listRowSeparator(.hidden).listRowBackground(Color.clear)
            }
            ForEach(Array(songs.enumerated()), id: \.offset) { index, song in
                SongRow(song: song) { model.playback.playAll(songs: songs, from: Int32(index)) }
            }
        }
        .listStyle(.plain)
        .scrollDismissesKeyboard(.immediately)
    }
}
