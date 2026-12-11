import SwiftUI

@main
struct OxideSpikeApp: App {
    var body: some Scene {
        WindowGroup { ContentView() }
    }
}

struct ContentView: View {
    @StateObject private var player = Player()
    @State private var query = ""
    @State private var songs: [Song] = []
    @State private var status = "Search for a song"

    var body: some View {
        NavigationStack {
            List(songs) { song in
                Button(song.title) { Task { await play(song) } }
            }
            .searchable(text: $query)
            .onSubmit(of: .search) { Task { await search() } }
            .safeAreaInset(edge: .bottom) {
                HStack {
                    Text(status).lineLimit(2)
                    Spacer()
                    Button("Play/Pause") { player.toggle() }
                }
                .padding()
                .background(.thinMaterial)
            }
            .navigationTitle("Oxide test")
        }
    }

    private func search() async {
        do {
            songs = try await YouTube.search(query)
            status = "\(songs.count) results"
        } catch {
            status = error.localizedDescription
        }
    }

    private func play(_ song: Song) async {
        status = "Loading \(song.title)"
        do {
            let stream = try await YouTube.stream(song.id)
            try player.play(stream.url, userAgent: stream.userAgent, title: song.title)
            status = song.title
        } catch {
            status = error.localizedDescription
        }
    }
}
