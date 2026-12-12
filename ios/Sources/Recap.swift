import SwiftUI
import UIKit

enum RecapPeriod: String, CaseIterable, Identifiable {
    case month = "This month"
    case year = "This year"
    case all = "All time"

    var id: String { rawValue }

    var since: Date? {
        let calendar = Calendar.current
        switch self {
        case .month: return calendar.date(from: calendar.dateComponents([.year, .month], from: Date()))
        case .year: return calendar.date(from: calendar.dateComponents([.year], from: Date()))
        case .all: return nil
        }
    }
}

/// What was listened to over a stretch of time.
struct Recap {
    struct Top {
        let entry: PlayEntry
        let plays: Int
    }

    struct Artist {
        let name: String
        let plays: Int
        let artwork: String?
    }

    let plays: Int
    let minutes: Int
    let songs: Int
    let artists: Int
    let days: Int
    let streak: Int
    let peakHour: Int
    let busiestDay: String
    let topSongs: [Top]
    let topArtists: [Artist]

    /// A name for when the listening happens.
    var title: String {
        switch peakHour {
        case 5..<11: return "Early bird"
        case 11..<17: return "Daytime listener"
        case 17..<22: return "Evening groover"
        default: return "Night owl"
        }
    }

    var peakLabel: String {
        let hour = peakHour % 12 == 0 ? 12 : peakHour % 12
        return "\(hour) \(peakHour < 12 ? "AM" : "PM")"
    }
}

extension PlayLog {
    func recap(_ period: RecapPeriod) -> Recap? {
        let calendar = Calendar.current
        let start = period.since?.timeIntervalSince1970 ?? 0
        let list = entries.filter { $0.time >= start }
        guard !list.isEmpty else { return nil }

        var songPlays: [String: Int] = [:]
        var songFirst: [String: PlayEntry] = [:]
        var artistPlays: [String: Int] = [:]
        var artistArt: [String: String] = [:]
        var hours = [Int](repeating: 0, count: 24)
        var weekdays = [Int](repeating: 0, count: 8)
        var dayStarts = Set<Date>()
        var seconds = 0.0

        for entry in list {
            songPlays[entry.id, default: 0] += 1
            if songFirst[entry.id] == nil { songFirst[entry.id] = entry }
            if !entry.artist.isEmpty {
                artistPlays[entry.artist, default: 0] += 1
                if artistArt[entry.artist] == nil, let art = entry.artwork { artistArt[entry.artist] = art }
            }
            let date = Date(timeIntervalSince1970: entry.time)
            hours[calendar.component(.hour, from: date)] += 1
            weekdays[calendar.component(.weekday, from: date)] += 1
            dayStarts.insert(calendar.startOfDay(for: date))
            // Plays from before listening time was kept count as a typical song.
            seconds += entry.sec ?? 180
        }

        let rankedSongs = songPlays.sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
        let topSongs: [Recap.Top] = rankedSongs.prefix(5).compactMap { pair in
            songFirst[pair.key].map { Recap.Top(entry: $0, plays: pair.value) }
        }
        let rankedArtists = artistPlays.sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
        let topArtists: [Recap.Artist] = rankedArtists.prefix(5).map {
            Recap.Artist(name: $0.key, plays: $0.value, artwork: artistArt[$0.key])
        }

        let peak = hours.indices.max { hours[$0] < hours[$1] } ?? 20
        let weekday = weekdays.indices.max { weekdays[$0] < weekdays[$1] } ?? 1
        let names = calendar.weekdaySymbols
        let busiest = names[min(max(weekday, 1), names.count) - 1]

        let sorted = dayStarts.sorted()
        var best = 1
        var run = 1
        if sorted.count > 1 {
            for index in 1..<sorted.count {
                if calendar.date(byAdding: .day, value: 1, to: sorted[index - 1]) == sorted[index] {
                    run += 1
                    best = max(best, run)
                } else {
                    run = 1
                }
            }
        }

        return Recap(
            plays: list.count,
            minutes: max(1, Int((seconds / 60).rounded())),
            songs: songPlays.count,
            artists: artistPlays.count,
            days: dayStarts.count,
            streak: best,
            peakHour: peak,
            busiestDay: busiest,
            topSongs: topSongs,
            topArtists: topArtists
        )
    }
}

/// The recap is for 1 to 10 December each year, and goes away once it has been watched.
enum RecapSeason {
    static var isOpen: Bool {
        let parts = Calendar.current.dateComponents([.month, .day], from: Date())
        return parts.month == 12 && (parts.day ?? 99) <= 10
    }

    private static var year: Int { Calendar.current.component(.year, from: Date()) }

    static var watched: Bool { UserDefaults.standard.bool(forKey: "recapWatched\(year)") }
    static func markWatched() { UserDefaults.standard.set(true, forKey: "recapWatched\(year)") }

    /// The pop-up shows once a year.
    static var announced: Bool { UserDefaults.standard.bool(forKey: "recapAnnounced\(year)") }
    static func markAnnounced() { UserDefaults.standard.set(true, forKey: "recapAnnounced\(year)") }

    static var showing: Bool { isOpen && !watched }
}

/// The card on Home that opens the recap, in its season only.
struct RecapEntry: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @State private var open = false
    @State private var visible = RecapSeason.showing

    var body: some View {
        Group {
            if visible { card }
        }
        .fullScreenCover(isPresented: $open, onDismiss: { visible = RecapSeason.showing }) {
            RecapView().environmentObject(model).environmentObject(look).tint(look.accent)
        }
        .onAppear {
            visible = RecapSeason.showing
            // The first time it is seen this season, it opens by itself.
            if visible && !RecapSeason.announced {
                RecapSeason.markAnnounced()
                open = true
            }
        }
    }

    private var card: some View {
        Button { open = true } label: {
            HStack(spacing: 14) {
                Image(systemName: "chart.bar.fill").font(.title).frame(width: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Your Oxide Recap").font(.headline)
                    Text("Top songs, artists and minutes").font(.subheadline).opacity(0.85)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.subheadline.weight(.bold)).opacity(0.7)
            }
            .foregroundStyle(.white)
            .padding(18)
            .background(
                LinearGradient(
                    colors: [Color(red: 0.55, green: 0.25, blue: 0.95), Color(red: 0.95, green: 0.35, blue: 0.45)],
                    startPoint: .topLeading, endPoint: .bottomTrailing
                ),
                in: RoundedRectangle(cornerRadius: 22, style: .continuous)
            )
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 20)
    }
}

/// The same entry as a row, for the Library list.
struct RecapRow: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            Label {
                Text("Your Recap").foregroundStyle(Color.primary)
            } icon: {
                Image(systemName: "chart.bar.fill").foregroundStyle(Color.accentColor)
            }
        }
        .fullScreenCover(isPresented: $open) {
            RecapView().environmentObject(model).environmentObject(look).tint(look.accent)
        }
    }
}

/// Swipe through pages about what you listened to.
struct RecapView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var period = RecapSeason.isOpen ? RecapPeriod.year : RecapPeriod.all
    @State private var page = 0

    private static let colours: [[Color]] = [
        [Color(red: 0.45, green: 0.2, blue: 0.9), Color(red: 0.95, green: 0.3, blue: 0.5)],
        [Color(red: 0.05, green: 0.45, blue: 0.5), Color(red: 0.3, green: 0.85, blue: 0.55)],
        [Color(red: 0.9, green: 0.35, blue: 0.1), Color(red: 0.6, green: 0.1, blue: 0.3)],
        [Color(red: 0.1, green: 0.25, blue: 0.7), Color(red: 0.55, green: 0.3, blue: 0.9)],
        [Color(red: 0.85, green: 0.2, blue: 0.45), Color(red: 0.95, green: 0.6, blue: 0.2)],
        [Color(red: 0.08, green: 0.1, blue: 0.35), Color(red: 0.35, green: 0.2, blue: 0.7)],
        [Color(red: 0.95, green: 0.5, blue: 0.1), Color(red: 0.95, green: 0.2, blue: 0.2)],
        [Color(red: 0.2, green: 0.2, blue: 0.25), Color(red: 0.55, green: 0.25, blue: 0.9)],
    ]

    var body: some View {
        let recap = PlayLog.shared.recap(period)
        let count = recap == nil ? 1 : 8
        ZStack {
            LinearGradient(colors: Self.colours[min(page, Self.colours.count - 1)], startPoint: .topLeading, endPoint: .bottomTrailing)
                .ignoresSafeArea()
                .animation(.easeInOut(duration: 0.5), value: page)
            TabView(selection: $page) {
                ForEach(0..<count, id: \.self) { index in
                    pageView(index, recap, count: count)
                        .contentShape(Rectangle())
                        .onTapGesture { if page < count - 1 { withAnimation { page += 1 } } }
                        .tag(index)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    ForEach(0..<count, id: \.self) { index in
                        Capsule().fill(.white.opacity(index <= page ? 0.95 : 0.3)).frame(height: 3)
                    }
                    Button { dismiss() } label: {
                        Image(systemName: "xmark").font(.subheadline.weight(.bold)).padding(.leading, 10)
                    }
                    .accessibilityLabel("Close")
                }
                .padding(.horizontal, 20)
                .padding(.top, 8)
                Spacer()
            }
        }
        .foregroundStyle(.white)
        .environment(\.colorScheme, .dark)
        .onChange(of: period) { _ in page = 0 }
        .onChange(of: page) { now in if now >= 7 { RecapSeason.markWatched() } }
    }

    @ViewBuilder private func pageView(_ index: Int, _ recap: Recap?, count: Int) -> some View {
        if let recap {
            switch index {
            case 0: intro(recap)
            case 1: minutes(recap)
            case 2: topArtist(recap)
            case 3: topSongs(recap)
            case 4: topArtists(recap)
            case 5: habits(recap)
            case 6: streak(recap)
            default: outro(recap)
            }
        } else {
            VStack(spacing: 18) {
                Spacer()
                Text("Nothing here yet").font(.largeTitle.bold())
                Text("Play some music and your recap fills in. Pick another time range if you have listened before.")
                    .multilineTextAlignment(.center).opacity(0.85)
                picker
                Spacer()
            }
            .padding(32)
        }
    }

    private var picker: some View {
        Picker("Range", selection: $period) {
            ForEach(RecapPeriod.allCases) { Text($0.rawValue).tag($0) }
        }
        .pickerStyle(.segmented)
    }

    private func centered<Body: View>(@ViewBuilder _ content: () -> Body) -> some View {
        VStack(spacing: 18) {
            Spacer()
            content()
            Spacer()
        }
        .padding(.horizontal, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func intro(_ recap: Recap) -> some View {
        centered {
            Image(systemName: "waveform").font(.system(size: 54, weight: .bold)).modifier(Reveal(delay: 0))
            Text("Your Oxide Recap").font(.system(size: 44, weight: .heavy)).multilineTextAlignment(.center)
                .modifier(Reveal(delay: 0.15))
            Text("Here is what you played on this iPhone.").opacity(0.85).multilineTextAlignment(.center)
                .modifier(Reveal(delay: 0.3))
            picker.padding(.top, 20).modifier(Reveal(delay: 0.45))
            Text("Swipe or tap to go on").font(.footnote).opacity(0.7).padding(.top, 12)
        }
    }

    private func minutes(_ recap: Recap) -> some View {
        centered {
            Text("You listened for").font(.title3).opacity(0.85).modifier(Reveal(delay: 0))
            Text("\(recap.minutes)").font(.system(size: 96, weight: .heavy)).minimumScaleFactor(0.5)
                .modifier(Reveal(delay: 0.2))
            Text("minutes").font(.title.bold()).modifier(Reveal(delay: 0.35))
            Text("\(recap.plays) plays, \(recap.songs) different songs, \(recap.artists) artists, over \(recap.days) \(recap.days == 1 ? "day" : "days").")
                .multilineTextAlignment(.center).opacity(0.85).modifier(Reveal(delay: 0.5))
        }
    }

    private func topArtist(_ recap: Recap) -> some View {
        centered {
            Text("Your top artist").font(.title3).opacity(0.85).modifier(Reveal(delay: 0))
            if let artist = recap.topArtists.first {
                Artwork(url: artist.artwork, radius: 20, shines: false).frame(width: 220, height: 220)
                    .shadow(color: .black.opacity(0.35), radius: 20, y: 12).modifier(Reveal(delay: 0.2))
                Text(artist.name).font(.system(size: 36, weight: .heavy)).multilineTextAlignment(.center)
                    .minimumScaleFactor(0.6).modifier(Reveal(delay: 0.4))
                Text("\(artist.plays) \(artist.plays == 1 ? "play" : "plays")").opacity(0.85).modifier(Reveal(delay: 0.5))
            }
        }
    }

    private func topSongs(_ recap: Recap) -> some View {
        centered {
            Text("Your top songs").font(.title.bold()).modifier(Reveal(delay: 0))
            VStack(spacing: 12) {
                ForEach(Array(recap.topSongs.enumerated()), id: \.offset) { index, top in
                    HStack(spacing: 12) {
                        Text("\(index + 1)").font(.title2.bold()).frame(width: 28)
                        Artwork(url: top.entry.artwork, radius: 8, shines: false).frame(width: 52, height: 52)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(top.entry.title).font(.headline).lineLimit(1)
                            Text("\(top.entry.artist) · \(top.plays) \(top.plays == 1 ? "play" : "plays")")
                                .font(.subheadline).opacity(0.8).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .modifier(Reveal(delay: 0.1 + Double(index) * 0.12))
                }
            }
        }
    }

    private func topArtists(_ recap: Recap) -> some View {
        centered {
            Text("Your top artists").font(.title.bold()).modifier(Reveal(delay: 0))
            VStack(spacing: 12) {
                ForEach(Array(recap.topArtists.enumerated()), id: \.offset) { index, artist in
                    HStack(spacing: 12) {
                        Text("\(index + 1)").font(.title2.bold()).frame(width: 28)
                        Artwork(url: artist.artwork, radius: 26, shines: false).frame(width: 52, height: 52)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(artist.name).font(.headline).lineLimit(1)
                            Text("\(artist.plays) \(artist.plays == 1 ? "play" : "plays")").font(.subheadline).opacity(0.8)
                        }
                        Spacer(minLength: 0)
                    }
                    .modifier(Reveal(delay: 0.1 + Double(index) * 0.12))
                }
            }
        }
    }

    private func habits(_ recap: Recap) -> some View {
        centered {
            Text("You are a").font(.title3).opacity(0.85).modifier(Reveal(delay: 0))
            Text(recap.title).font(.system(size: 46, weight: .heavy)).multilineTextAlignment(.center)
                .minimumScaleFactor(0.6).modifier(Reveal(delay: 0.2))
            Text("Most of your music plays around \(recap.peakLabel), and \(recap.busiestDay) is your busiest day.")
                .multilineTextAlignment(.center).opacity(0.9).modifier(Reveal(delay: 0.4))
        }
    }

    private func streak(_ recap: Recap) -> some View {
        centered {
            Image(systemName: "flame.fill").font(.system(size: 54)).modifier(Reveal(delay: 0))
            Text("\(recap.streak)").font(.system(size: 96, weight: .heavy)).modifier(Reveal(delay: 0.2))
            Text(recap.streak == 1 ? "day in a row" : "days in a row").font(.title.bold()).modifier(Reveal(delay: 0.35))
            Text(recap.streak > 1 ? "Your longest run of listening." : "Come back tomorrow to start a streak.")
                .opacity(0.85).modifier(Reveal(delay: 0.5))
        }
    }

    private func outro(_ recap: Recap) -> some View {
        centered {
            Text("That was your recap").font(.system(size: 36, weight: .heavy)).multilineTextAlignment(.center)
            Text("\(recap.minutes) minutes · \(recap.plays) plays").opacity(0.85)
            Button { share(recap) } label: {
                Label("Share", systemImage: "square.and.arrow.up").font(.headline)
                    .frame(maxWidth: .infinity).padding(.vertical, 14)
                    .background(.white, in: Capsule()).foregroundStyle(.black)
            }
            .padding(.top, 12)
            Button("Done") { dismiss() }.font(.headline).padding(.top, 4)
        }
    }

    @MainActor private func share(_ recap: Recap) {
        let renderer = ImageRenderer(content: RecapShareCard(recap: recap, range: period.rawValue))
        renderer.scale = 3
        if let image = renderer.uiImage {
            present(UIActivityViewController(activityItems: [image], applicationActivities: nil))
        }
    }
}

/// Fades a page's contents in one after another.
private struct Reveal: ViewModifier {
    let delay: Double
    @State private var shown = false

    func body(content: Content) -> some View {
        content
            .opacity(shown ? 1 : 0)
            .offset(y: shown ? 0 : 24)
            .onAppear { withAnimation(.easeOut(duration: 0.6).delay(delay)) { shown = true } }
    }
}

/// The picture made by Share.
private struct RecapShareCard: View {
    let recap: Recap
    let range: String

    var body: some View {
        VStack(alignment: .leading, spacing: 22) {
            Text("My Oxide Recap").font(.system(size: 44, weight: .heavy))
            Text(range).font(.title3).opacity(0.8)
            Text("\(recap.minutes) minutes").font(.system(size: 64, weight: .heavy)).minimumScaleFactor(0.5)
            if let artist = recap.topArtists.first {
                Text("Top artist: \(artist.name)").font(.title2.bold()).lineLimit(1)
            }
            VStack(alignment: .leading, spacing: 8) {
                ForEach(Array(recap.topSongs.prefix(3).enumerated()), id: \.offset) { index, top in
                    Text("\(index + 1). \(top.entry.title)").font(.title3).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
            Text("\(recap.title) · Oxide").font(.headline).opacity(0.8)
        }
        .foregroundStyle(.white)
        .padding(48)
        .frame(width: 600, height: 800, alignment: .leading)
        .background(LinearGradient(
            colors: [Color(red: 0.45, green: 0.2, blue: 0.9), Color(red: 0.95, green: 0.3, blue: 0.5)],
            startPoint: .topLeading, endPoint: .bottomTrailing
        ))
    }
}
