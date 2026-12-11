import Shared
import SwiftUI
import UIKit

private let pictures = NSCache<NSString, UIImage>()

/// A square picture, kept in memory so that scrolling does not fetch it again.
struct Artwork: View {
    @EnvironmentObject var look: Look
    let url: String?
    var radius: CGFloat = 8
    var shines = true
    @State private var image: UIImage?

    init(url: String?, radius: CGFloat = 8, shines: Bool = true) {
        self.url = url
        self.radius = radius
        self.shines = shines
        // Already-seen pictures show at once, so that moving one around does not flash.
        _image = State(initialValue: url.flatMap { pictures.object(forKey: $0 as NSString) })
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: look.radius(radius), style: .continuous)
        Color(.secondarySystemFill)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    Image(systemName: "music.note").foregroundStyle(.secondary)
                }
            }
            .overlay {
                if look.preset == .glossy && shines {
                    LinearGradient(
                        stops: [
                            .init(color: .white.opacity(look.gloss / 300), location: 0),
                            .init(color: .white.opacity(look.gloss / 1400), location: 0.3),
                            .init(color: .clear, location: 0.46),
                            .init(color: .clear, location: 0.76),
                            .init(color: .white.opacity(look.gloss / 800), location: 1),
                        ],
                        startPoint: .topLeading, endPoint: .bottomTrailing
                    )
                    .allowsHitTesting(false)
                }
            }
            .clipShape(shape)
            .contentShape(shape)
            .task(id: url) { await load() }
    }

    private func load() async {
        guard let url, let address = URL(string: url) else {
            image = nil
            return
        }
        if let kept = pictures.object(forKey: url as NSString) {
            image = kept
            return
        }
        image = nil
        guard let (data, _) = try? await URLSession.shared.data(from: address),
              let loaded = UIImage(data: data)
        else { return }
        pictures.setObject(loaded, forKey: url as NSString)
        image = loaded
    }
}

/// The entries every song offers.
struct SongActions: View {
    @EnvironmentObject var model: Model
    let song: Song
    var remove: (() -> Void)?

    var body: some View {
        Button { model.playback.start(song: song) } label: { Label("Start Radio", systemImage: "dot.radiowaves.left.and.right") }
        Button { model.playback.playNext(song: song) } label: { Label("Play Next", systemImage: "text.insert") }
        Button { model.playback.addToQueue(song: song) } label: { Label("Add to Queue", systemImage: "text.append") }
        let liked = model.library.isLiked(song: song)
        Button { model.account.toggleLike(song: song) } label: {
            Label(liked ? "Remove from Favourites" : "Favourite", systemImage: liked ? "star.slash" : "star")
        }
        Button { present(host: PlaylistPicker(song: song), model: model) } label: {
            Label("Add to Playlist", systemImage: "music.note.list")
        }
        if model.library.isDownloaded(song: song) {
            Button(role: .destructive) { model.playback.deleteDownload(song: song) } label: {
                Label("Remove Download", systemImage: "trash")
            }
        } else {
            Button { model.playback.download(song: song) } label: { Label("Download", systemImage: "arrow.down.circle") }
        }
        Button { present(UIActivityViewController(activityItems: [song.link], applicationActivities: nil)) } label: {
            Label("Share", systemImage: "square.and.arrow.up")
        }
        if let remove {
            Button(role: .destructive, action: remove) { Label("Remove from Playlist", systemImage: "minus.circle") }
        }
    }
}

/// Shows a SwiftUI screen over whatever is up, including another sheet.
func present<Content: View>(host content: Content, model: Model) {
    let look = Look()
    present(UIHostingController(rootView: content.environmentObject(model).environmentObject(look).tint(look.accent)))
}

struct SongRow: View {
    @EnvironmentObject var model: Model
    let song: Song
    var remove: (() -> Void)?
    let play: () -> Void

    var body: some View {
        let current = model.playback.isCurrent(song: song)
        HStack(spacing: 12) {
            Button(action: play) {
                HStack(spacing: 12) {
                    Artwork(url: song.artwork, radius: 6, shines: false).frame(width: 48, height: 48)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(song.title)
                            .lineLimit(1)
                            .foregroundStyle(current ? Color.accentColor : Color.primary)
                        HStack(spacing: 4) {
                            if model.playback.isDownloading(song: song) {
                                ProgressView().controlSize(.mini)
                            } else if model.library.isDownloaded(song: song) {
                                Image(systemName: "arrow.down.circle.fill").font(.caption2)
                            }
                            Text(song.artist).lineLimit(1)
                        }
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                    if current { Image(systemName: "waveform").foregroundStyle(Color.accentColor) }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Menu {
                SongActions(song: song, remove: remove)
            } label: {
                Image(systemName: "ellipsis").frame(width: 32, height: 40).contentShape(Rectangle())
            }
            .foregroundStyle(.primary)
        }
        .listRowBackground(Color.clear)
        .contextMenu { SongActions(song: song, remove: remove) }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if !model.library.isDownloaded(song: song) {
                Button { model.playback.download(song: song) } label: { Label("Download", systemImage: "arrow.down.circle") }
                    .tint(.green)
            }
        }
        .swipeActions(edge: .leading) {
            Button { model.playback.playNext(song: song) } label: { Label("Play Next", systemImage: "text.insert") }
                .tint(.indigo)
            Button { model.playback.addToQueue(song: song) } label: { Label("Queue", systemImage: "text.append") }
                .tint(.orange)
        }
    }
}

/// An album, playlist or artist in a list.
struct CollectionRow: View {
    let item: Item

    var body: some View {
        HStack(spacing: 12) {
            Artwork(url: item.artwork, radius: 6, shines: false).frame(width: 48, height: 48)
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title).lineLimit(1)
                Text(item.subtitle).lineLimit(1).font(.subheadline).foregroundStyle(.secondary)
            }
        }
    }
}

/// A heading over a row of cards that scrolls sideways.
struct ShelfRow: View {
    @EnvironmentObject var model: Model
    let title: String
    let items: [Item]

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.title2.bold()).padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                        card(item)
                    }
                }
                .padding(.horizontal, 20)
            }
        }
    }

    @ViewBuilder private func card(_ item: Item) -> some View {
        if let song = item.song {
            Button { model.playback.start(song: song) } label: { face(item) }
                .buttonStyle(.plain)
                .contextMenu { SongActions(song: song) }
        } else if let browseId = item.browseId {
            NavigationLink(value: Route.online(browseId: browseId, title: item.title)) { face(item) }
                .buttonStyle(.plain)
        }
    }

    private func face(_ item: Item) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Artwork(url: item.artwork, radius: 10).frame(width: 160, height: 160)
            Text(item.title).font(.subheadline).lineLimit(1)
            Text(item.subtitle).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
        }
        .frame(width: 160, alignment: .leading)
    }
}

struct PlayButtons: View {
    @EnvironmentObject var model: Model
    let songs: [Song]

    var body: some View {
        HStack(spacing: 12) {
            button("Play", "play.fill") { model.playback.playAll(songs: songs, from: 0) }
            button("Shuffle", "shuffle") { model.playback.shuffleAll(songs: songs) }
        }
        .disabled(songs.isEmpty)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func button(_ title: String, _ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: icon).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 6)
        }
        .buttonStyle(.bordered)
    }
}

/// Saves a whole list for listening without a connection.
struct DownloadButton: View {
    @EnvironmentObject var model: Model
    let songs: [Song]
    /** The list is also kept under this name, so that it can be found offline. */
    var keepAs: String?

    var body: some View {
        let saved = songs.filter { model.library.isDownloaded(song: $0) }.count
        let busy = songs.contains { model.playback.isDownloading(song: $0) }
        Button {
            if busy {
                model.playback.cancelDownloads(songs: songs)
            } else {
                if let keepAs, !keepAs.isEmpty { model.library.keepPlaylist(name: keepAs, songs: songs) }
                model.playback.downloadAll(songs: songs)
            }
        } label: {
            HStack(spacing: 8) {
                if busy {
                    ProgressView()
                    Text("Downloading \(saved) of \(songs.count) · Cancel")
                } else if saved == songs.count {
                    Label("Downloaded", systemImage: "checkmark.circle.fill")
                } else {
                    Label("Download All", systemImage: "arrow.down.circle")
                }
            }
            .font(.headline)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
        }
        .buttonStyle(.bordered)
        .disabled(!busy && saved == songs.count)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }
}

struct PlaylistPicker: View {
    @EnvironmentObject var model: Model
    @Environment(\.dismiss) private var dismiss
    let song: Song
    @State private var name = ""

    var body: some View {
        NavigationStack {
            List {
                Section("New playlist") {
                    HStack {
                        TextField("Name", text: $name)
                        Button("Create") {
                            model.library.createPlaylist(name: name.trimmingCharacters(in: .whitespaces), first: song)
                            dismiss()
                        }
                        .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
                Section("On this iPhone") {
                    ForEach(Array(model.library.data.playlists.enumerated()), id: \.offset) { _, playlist in
                        Button(playlist.name) {
                            model.library.addToPlaylist(key: playlist.key, song: song)
                            dismiss()
                        }
                    }
                }
                if !model.account.playlists.isEmpty {
                    Section("YouTube Music") {
                        ForEach(Array(model.account.playlists.enumerated()), id: \.offset) { _, playlist in
                            Button(playlist.title) {
                                if let browseId = playlist.browseId {
                                    model.account.addToPlaylist(browseId: browseId, song: song)
                                }
                                dismiss()
                            }
                        }
                    }
                }
            }
            .navigationTitle("Add to Playlist")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .onAppear { model.account.loadPlaylists() }
        }
    }
}
