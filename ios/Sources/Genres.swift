import SwiftUI

private struct Genre: Identifiable {
    let name: String
    let icon: String
    let colours: [Int]
    /// What to search for, when it is not just the name.
    var search: String?
    var id: String { name }
}

private let genres: [Genre] = [
    Genre(name: "Pop", icon: "sparkles", colours: [0xFF5E9C, 0xC2185B]),
    Genre(name: "Hip-Hop", icon: "headphones", colours: [0xFFB347, 0xE65100]),
    Genre(name: "Rock", icon: "guitars.fill", colours: [0xEF5350, 0x7F0000]),
    Genre(name: "Dance", icon: "waveform.path", colours: [0x7C4DFF, 0x311B92], search: "dance electronic"),
    Genre(name: "Bollywood", icon: "film.fill", colours: [0xFF8A65, 0xD84315], search: "bollywood hits"),
    Genre(name: "Punjabi", icon: "drum.fill", colours: [0xFFD54F, 0xF57F17], search: "punjabi hits"),
    Genre(name: "Tamil", icon: "music.mic", colours: [0x4DB6AC, 0x00695C], search: "tamil hits"),
    Genre(name: "K-Pop", icon: "star.fill", colours: [0xF48FB1, 0x6A1B9A], search: "k-pop"),
    Genre(name: "R&B", icon: "heart.fill", colours: [0xBA68C8, 0x4A148C], search: "r&b soul"),
    Genre(name: "Indie", icon: "leaf.fill", colours: [0x81C784, 0x1B5E20], search: "indie"),
    Genre(name: "Latin", icon: "sun.max.fill", colours: [0xFFA726, 0xBF360C], search: "latin hits"),
    Genre(name: "Country", icon: "hare.fill", colours: [0xD7A86E, 0x5D4037], search: "country"),
    Genre(name: "Jazz", icon: "pianokeys", colours: [0x64B5F6, 0x0D47A1], search: "jazz"),
    Genre(name: "Classical", icon: "music.quarternote.3", colours: [0xB0BEC5, 0x37474F], search: "classical music"),
    Genre(name: "Metal", icon: "bolt.fill", colours: [0x9E9E9E, 0x212121], search: "metal"),
    Genre(name: "Chill", icon: "moon.stars.fill", colours: [0x4FC3F7, 0x01579B], search: "chill music"),
    Genre(name: "Workout", icon: "figure.run", colours: [0xFF7043, 0xB71C1C], search: "workout music"),
    Genre(name: "Focus", icon: "brain.head.profile", colours: [0x26C6DA, 0x006064], search: "focus music"),
    Genre(name: "Party", icon: "party.popper.fill", colours: [0xEC407A, 0x880E4F], search: "party music"),
    Genre(name: "Sleep", icon: "bed.double.fill", colours: [0x7986CB, 0x1A237E], search: "sleep music"),
]

/// Shown in Search until something is typed: tap a tile to search that kind of music.
struct GenreGrid: View {
    let pick: (String) -> Void

    var body: some View {
        ScrollView {
            Text("Browse All").font(.title3.bold()).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20)
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                ForEach(genres) { genre in
                    Button { pick(genre.search ?? genre.name) } label: { tile(genre) }
                        .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 16)
        }
    }

    private func tile(_ genre: Genre) -> some View {
        ZStack(alignment: .topLeading) {
            LinearGradient(colors: genre.colours.map { Color(hex: $0) }, startPoint: .topLeading, endPoint: .bottomTrailing)
            Image(systemName: genre.icon)
                .font(.system(size: 54))
                .foregroundStyle(.white.opacity(0.28))
                .rotationEffect(.degrees(18))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                .padding(10)
            Text(genre.name).font(.headline.weight(.bold)).foregroundStyle(.white).padding(14)
        }
        .frame(height: 96)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}
