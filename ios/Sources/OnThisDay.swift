import SwiftUI
import Shared

/// What was played, and when, kept on this phone only. It feeds "On This Day".
struct PlayEntry: Codable {
    let id: String
    let title: String
    let artist: String
    let artwork: String?
    let time: Double
    /// Seconds actually listened. Plays saved before this existed have none.
    var sec: Double? = nil
}

final class PlayLog {
    static let shared = PlayLog()

    private let key = "playLog"
    private(set) var entries: [PlayEntry] = []
    private var last: String?
    private var primed = false

    private init() {
        if let data = UserDefaults.standard.data(forKey: key),
           let saved = try? JSONDecoder().decode([PlayEntry].self, from: data) {
            entries = saved
        }
    }

    /// Called whenever the player may have moved on. The song restored at launch is not a new play.
    func note(_ song: Song?) {
        guard let song else { return }
        if !primed { primed = true; last = song.id; return }
        guard song.id != last else { return }
        last = song.id
        entries.append(PlayEntry(id: song.id, title: song.title, artist: song.artist, artwork: song.artwork, time: Date().timeIntervalSince1970))
        if entries.count > 4000 { entries.removeFirst(entries.count - 4000) }
        if let data = try? JSONEncoder().encode(entries) { UserDefaults.standard.set(data, forKey: key) }
    }

    private var ticks = 0

    /// Adds listening time to the song that is playing.
    func tick(playing: Bool, seconds: Double) {
        guard playing, let last, let end = entries.indices.last, entries[end].id == last else { return }
        entries[end].sec = (entries[end].sec ?? 0) + seconds
        ticks += 1
        if ticks % 10 == 0, let data = try? JSONEncoder().encode(entries) {
            UserDefaults.standard.set(data, forKey: key)
        }
    }

    /// Songs played on this day of an earlier month, newest first, with how long ago it was.
    func onThisDay(now: Date = Date()) -> [(entry: PlayEntry, ago: String)] {
        let calendar = Calendar.current
        var out: [(PlayEntry, String)] = []
        var seen = Set<String>()
        for months in 1...60 {
            guard let day = calendar.date(byAdding: .month, value: -months, to: now) else { continue }
            let label = months % 12 == 0
                ? (months == 12 ? "1 year ago" : "\(months / 12) years ago")
                : (months == 1 ? "1 month ago" : "\(months) months ago")
            for entry in entries.reversed() where calendar.isDate(Date(timeIntervalSince1970: entry.time), inSameDayAs: day) {
                if seen.insert(entry.id).inserted { out.append((entry, label)) }
            }
        }
        return out
    }
}

/// A Home shelf of songs from this day in earlier months and years. Hidden until there is some.
struct OnThisDayShelf: View {
    @EnvironmentObject var model: Model
    @State private var items: [Item] = []

    var body: some View {
        Group {
            if !items.isEmpty {
                ShelfRow(title: "On This Day", items: items)
            }
        }
        .onAppear(perform: load)
        .onChange(of: model.playback.current?.id) { _ in load() }
    }

    private func load() {
        items = PlayLog.shared.onThisDay().prefix(20).map { found in
            let e = found.entry
            return Item(
                title: e.title, subtitle: found.ago, artwork: e.artwork,
                song: Song(id: e.id, title: e.title, artist: e.artist, artwork: e.artwork, duration: 0.0),
                browseId: nil
            )
        }
    }
}

/// One slider from calm to hype. Start plays a mix of songs to match.
struct MoodCard: View {
    @EnvironmentObject var model: Model
    @State private var mood = 2.0
    @State private var waiting = false

    private let moods: [(name: String, icon: String, query: String)] = [
        ("Sleepy", "moon.zzz.fill", "calm sleep piano ambient music"),
        ("Chill", "leaf.fill", "chill acoustic relaxing songs"),
        ("Feel good", "sun.max.fill", "feel good pop songs"),
        ("Upbeat", "figure.dance", "upbeat dance pop hits"),
        ("Hype", "flame.fill", "high energy workout hype songs"),
    ]

    private var chosen: (name: String, icon: String, query: String) { moods[Int(mood.rounded())] }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Mood").font(.title2.bold())
            HStack {
                Image(systemName: chosen.icon).font(.title2).frame(width: 34)
                Text(chosen.name).font(.headline)
                Spacer()
                Button {
                    waiting = true
                    model.core.search.run(query: chosen.query, filter: 0)
                } label: {
                    if waiting { OxideLoader(size: 16) } else { Label("Start", systemImage: "play.fill") }
                }
                .buttonStyle(.borderedProminent)
                .disabled(waiting)
            }
            Slider(value: $mood, in: 0...4, step: 1)
            HStack {
                Text("Calm").font(.caption).foregroundStyle(.secondary)
                Spacer()
                Text("Hype").font(.caption).foregroundStyle(.secondary)
            }
        }
        .padding(16)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .padding(.horizontal, 20)
        .onChange(of: model.core.search.busy) { busy in
            guard waiting, !busy else { return }
            waiting = false
            let songs = model.core.search.results.compactMap { $0.song }.shuffled()
            if !songs.isEmpty { model.playback.playAll(songs: songs, from: 0) }
        }
    }
}
