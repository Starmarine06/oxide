import Shared
import SwiftUI

enum Route: Hashable {
    case online(browseId: String, title: String)
    case liked, history, downloads, cached, playlists
    case mine(key: String)
    case jam, devices
}

enum AppTab: String, CaseIterable, Identifiable {
    case home, library, search
    var id: String { rawValue }
    var name: String { rawValue.capitalized }
    var icon: String {
        switch self {
        case .home: return "house.fill"
        case .library: return "square.stack.fill"
        case .search: return "magnifyingglass"
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @State private var tab = AppTab.home
    @State private var homePath: [Route] = []
    @State private var libraryPath: [Route] = []
    @State private var searchPath: [Route] = []
    @State private var query = ""

    var body: some View {
        tabs
            .overlay(alignment: .top) { Banner() }
            .sheet(isPresented: $model.showPlayer) {
                NowPlaying().environmentObject(model).environmentObject(look).tint(look.accent)
            }
            .sheet(isPresented: $model.showSettings) {
                SettingsScreen().environmentObject(model).environmentObject(look).tint(look.accent)
            }
            .tint(look.accent)
            // The search keyboard must not follow the listener to another tab.
            .onChange(of: tab) { _ in hideKeyboard() }
            .onAppear {
                look.applyToWindows()
                #if targetEnvironment(simulator)
                openForScreenshot()
                #endif
            }
    }

    @ViewBuilder private var tabs: some View {
        if #available(iOS 26.0, *), look.systemBars {
            TabView(selection: $tab) {
                ForEach(AppTab.allCases) { entry in
                    stack(entry)
                        .tabItem { Label(entry.name, systemImage: entry.icon) }
                        .tag(entry)
                }
            }
            .tabBarMinimizeBehavior(.onScrollDown)
            .tabViewBottomAccessory { AccessoryPlayer() }
        } else {
            ZStack(alignment: .bottom) {
                ForEach(AppTab.allCases) { entry in
                    stack(entry)
                        .opacity(tab == entry ? 1 : 0)
                        .allowsHitTesting(tab == entry)
                        .accessibilityHidden(tab != entry)
                }
                bars.ignoresSafeArea(.keyboard, edges: .bottom)
            }
        }
    }

    /// The mini player and tab bar that follow the chosen look.
    private var bars: some View {
        VStack(spacing: 8) {
            if model.playback.current != nil {
                MiniPlayer().frame(height: 56).surface(28)
            }
            HStack(spacing: 4) {
                ForEach(AppTab.allCases) { entry in
                    tabButton(entry)
                }
            }
            .padding(5)
            .surface(32)
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 2)
    }

    private func tabButton(_ entry: AppTab) -> some View {
        Button {
            if tab == entry { popToRoot(entry) }
            tab = entry
        } label: {
            VStack(spacing: 2) {
                Image(systemName: entry.icon).font(.system(size: 20, weight: .semibold))
                Text(entry.name).font(.caption2.weight(.semibold))
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 8)
            .foregroundStyle(tab == entry ? look.accent : Color.primary)
            .background {
                if tab == entry {
                    RoundedRectangle(cornerRadius: look.radius(26), style: .continuous)
                        .fill(look.lacquer ? Color.black.opacity(0.75) : Color.primary.opacity(0.12))
                        .shadow(color: look.lacquer ? look.accent.opacity(0.55) : .clear, radius: 8)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func popToRoot(_ entry: AppTab) {
        switch entry {
        case .home: homePath = []
        case .library: libraryPath = []
        case .search: searchPath = []
        }
    }

    @ViewBuilder private func stack(_ entry: AppTab) -> some View {
        switch entry {
        case .home:
            NavigationStack(path: $homePath) { HomeScreen().routes() }
        case .library:
            NavigationStack(path: $libraryPath) { LibraryScreen().routes() }
        case .search:
            NavigationStack(path: $searchPath) { SearchScreen(query: $query).routes() }
        }
    }

    #if targetEnvironment(simulator)
    /// Lets the build take pictures of each screen: `-screen settings` and so on.
    private func openForScreenshot() {
        let wanted = UserDefaults.standard.string(forKey: "screen") ?? ""
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
            switch wanted {
            case "library": tab = .library
            case "jam":
                tab = .library
                libraryPath = [.jam]
            case "search":
                tab = .search
                query = "daft punk"
            case "genres": tab = .search
            case "settings", "appearance": model.showSettings = true
            case "play":
                model.playback.select(target: 0)
                model.showPlayer = true
            case "player", "lyrics", "queue": model.showPlayer = true
            default: break
            }
        }
    }
    #endif
}

private struct Routes: ViewModifier {
    func body(content: Content) -> some View {
        content.navigationDestination(for: Route.self) { route in
            RouteView(route: route)
        }
    }
}

private struct RouteView: View {
    let route: Route

    var body: some View {
        switch route {
        case let .online(browseId, title): OnlineScreen(browseId: browseId, title: title)
        case .jam: JamScreen()
        case .devices: DevicesScreen()
        case .playlists: PlaylistsScreen()
        default: SongsScreen(route: route)
        }
    }
}

/// Room at the bottom of a scrolling screen for Oxide's own bars.
private struct BarInset: ViewModifier {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look

    func body(content: Content) -> some View {
        let painted = content.scrollContentBackground(.hidden).background(ScreenBackground())
        if look.systemBars {
            painted
        } else {
            painted.safeAreaInset(edge: .bottom, spacing: 0) {
                Color.clear.frame(height: model.playback.current == nil ? 70 : 134)
            }
        }
    }
}

extension View {
    fileprivate func routes() -> some View { modifier(Routes()) }
    func barInset() -> some View { modifier(BarInset()) }
}

private struct AccountButton: View {
    @EnvironmentObject var model: Model

    var body: some View {
        Button { model.showSettings = true } label: {
            if model.account.signedIn, let photo = model.account.avatar {
                Artwork(url: photo, radius: 100, shines: false).frame(width: 30, height: 30).clipShape(Circle())
            } else {
                Image(systemName: "person.crop.circle").font(.title2)
            }
        }
        .accessibilityLabel("Account and settings")
    }
}

struct HomeScreen: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @State private var load: PageLoad?
    @State private var editing = false

    private var recent: [Item] {
        model.library.data.history.prefix(12).map { song in
            Item(title: song.title, subtitle: song.artist, artwork: song.artwork, song: song, browseId: nil)
        }
    }

    var body: some View {
        Group {
            if model.offline {
                OfflineHome()
            } else {
                content
            }
        }
        .navigationTitle("Home")
        .toolbar {
            Button { editing = true } label: { Image(systemName: "slider.horizontal.3") }
                .accessibilityLabel("Edit Home")
            AccountButton()
        }
        .sheet(isPresented: $editing) {
            NavigationStack {
                HomeEditor()
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { editing = false } } }
            }
            .environmentObject(look).tint(look.accent)
        }
        .onAppear {
            #if targetEnvironment(simulator)
            if UserDefaults.standard.string(forKey: "screen") == "edithome" { editing = true }
            #endif
        }
    }

    private var content: some View {
        let pool = homeSongs(model: model, page: load?.page)
        let picks = quickPicks(from: load?.page, fallback: pool)
        return ScrollView {
            LazyVStack(alignment: .leading, spacing: 24) {
                ForEach(look.sections) { block($0, pool: pool, picks: picks) }
                Button { editing = true } label: { Label("Edit Home", systemImage: "slider.horizontal.3") }
                    .buttonStyle(.bordered)
                    .frame(maxWidth: .infinity)
            }
            .padding(.vertical, 8)
        }
        // The widgets get the picks even when Quick picks is off Home.
        .onAppear { WidgetBridge.picks(Array(picks.songs.prefix(20))) }
        .onChange(of: picks.songs.first?.key) { _ in
            let now = quickPicks(from: load?.page, fallback: homeSongs(model: model, page: load?.page))
            WidgetBridge.picks(Array(now.songs.prefix(20)))
        }
        .barInset()
        .refreshable { load?.reload() }
        .task(id: model.account.signedIn) { load = model.core.home() }
    }

    @ViewBuilder private func block(_ section: HomeSection, pool: [Song], picks: (title: String, songs: [Song])) -> some View {
        switch section {
        case .shortcuts: Shortcuts()
        case .playlists: PlaylistShelf()
        case .dial: if !pool.isEmpty { SpeedDial(songs: pool) }
        case .picks: if !pool.isEmpty { QuickPicks(title: picks.title, songs: Array(picks.songs.prefix(20))) }
        case .cards: if !pool.isEmpty { BigCards(songs: pool) }
        case .list: if !pool.isEmpty { PickList(songs: pool) }
        case .recap: RecapEntry()
        case .mood: MoodCard()
        case .memories: OnThisDayShelf()
        case .recent: if !recent.isEmpty { ShelfRow(title: "Recently Played", items: recent) }
        case .liked: shelf("Liked Songs", Array(model.library.data.liked.prefix(12)))
        case .downloads: shelf("Downloads", Array(model.library.data.downloads.prefix(12)))
        case .feed: feed
        }
    }

    @ViewBuilder private func shelf(_ title: String, _ songs: [Song]) -> some View {
        if !songs.isEmpty {
            ShelfRow(title: title, items: songs.map { song in
                Item(title: song.title, subtitle: song.artist, artwork: song.artwork, song: song, browseId: nil)
            })
        }
    }

    /// YouTube's own "Quick picks" shelf if the feed has one, else the first shelf of songs.
    private func quickPicks(from page: Page?, fallback: [Song]) -> (title: String, songs: [Song]) {
        let shelves = page?.shelves ?? []
        let named = shelves.first { $0.title.lowercased().contains("quick picks") }
        let shelf = named ?? shelves.first { !$0.items.isEmpty && $0.items.allSatisfy { $0.song != nil } }
        let songs = shelf?.items.compactMap { $0.song } ?? []
        if songs.isEmpty { return ("Picks for you", fallback) }
        return (shelf?.title ?? "Quick picks", songs)
    }

    @ViewBuilder private var feed: some View {
        if let page = load?.page {
            ForEach(Array(page.shelves.enumerated()), id: \.offset) { _, shelf in
                ShelfRow(title: shelf.title, items: shelf.items)
            }
        } else if let error = load?.error {
            VStack(spacing: 12) {
                Text(model.friendly(error)).foregroundStyle(.secondary)
                Button("Try Again") { load?.reload() }.buttonStyle(.borderedProminent)
            }
            .frame(maxWidth: .infinity)
            .padding()
        } else {
            OxideLoader(size: 36).frame(maxWidth: .infinity).padding(40)
        }
    }
}

struct LibraryScreen: View {
    @EnvironmentObject var model: Model

    var body: some View {
        List {
            Section {
                link("Playlists", "music.note.list", .playlists)
                link("Favourite Songs", "star", .liked)
                link("Downloaded", "arrow.down.circle", .downloads)
                link("Cached", "internaldrive", .cached)
                link("Recently Played", "clock", .history)
                RecapRow()
            }
            Section("Together") {
                link("Oxide Jam", "person.2.wave.2", .jam)
                link("Continue on Other Devices", "iphone.and.arrow.forward", .devices)
            }
            Section("YouTube Music") {
                if model.offline {
                    Label("Offline", systemImage: "wifi.slash").foregroundStyle(.secondary)
                } else if model.account.signedIn {
                    link("Liked Music", "heart", .online(browseId: "VLLM", title: "Liked Music"))
                    link("Your Playlists", "rectangle.stack", .online(browseId: "FEmusic_liked_playlists", title: "Your Playlists"))
                    link("Albums", "square.stack", .online(browseId: "FEmusic_liked_albums", title: "Albums"))
                    link("Artists", "music.mic", .online(browseId: "FEmusic_library_corpus_track_artists", title: "Artists"))
                } else {
                    Button("Sign in to YouTube Music") { model.account.signIn() }
                }
            }
        }
        .barInset()
        .navigationTitle("Library")
        .toolbar { AccountButton() }
    }

    private func link(_ title: String, _ icon: String, _ route: Route) -> some View {
        NavigationLink(value: route) {
            Label {
                Text(title)
            } icon: {
                Image(systemName: icon).foregroundStyle(Color.accentColor)
            }
        }
    }
}

struct SearchScreen: View {
    @EnvironmentObject var model: Model
    @Binding var query: String
    @State private var filter = 0
    @State private var searched = ""

    private var typing: Bool { !query.trimmingCharacters(in: .whitespaces).isEmpty }

    var body: some View {
        Group {
            if model.offline {
                OfflineSearch(query: query)
            } else if typing {
                results
            } else {
                GenreGrid { query = $0 }
            }
        }
        .barInset()
        .navigationTitle("Search")
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Artists, songs and more")
        .autocorrectionDisabled()
        // Pressing Search puts the keyboard away, and so does scrolling the results.
        .onSubmit(of: .search) { hideKeyboard() }
        .scrollDismissesKeyboard(.immediately)
        .task(id: "\(filter)|\(query)") {
            let wanted = "\(filter)|\(query)"
            guard wanted != searched, !model.offline else { return }
            // Wait for the typing to pause.
            try? await Task.sleep(nanoseconds: 400_000_000)
            guard !Task.isCancelled else { return }
            searched = wanted
            model.core.search.run(query: query, filter: Int32(filter))
        }
    }

    private var results: some View {
        let search = model.core.search
        return List {
            Picker("Kind", selection: $filter) {
                Text("Songs").tag(0)
                Text("Albums").tag(1)
                Text("Artists").tag(2)
                Text("Playlists").tag(3)
            }
            .pickerStyle(.segmented)
            .listRowSeparator(.hidden)
            // Rows left to the list's own colour show up as a black band over the chosen background.
            .listRowBackground(Color.clear)
            if search.busy {
                OxideLoader(size: 36).frame(maxWidth: .infinity).listRowSeparator(.hidden).listRowBackground(Color.clear)
            }
            if let status = search.status {
                Text(status).foregroundStyle(.secondary).listRowSeparator(.hidden).listRowBackground(Color.clear)
            }
            ForEach(Array(search.results.enumerated()), id: \.offset) { _, item in
                result(item)
            }
        }
        .listStyle(.plain)
    }

    @ViewBuilder private func result(_ item: Item) -> some View {
        if let song = item.song {
            SongRow(song: song) { model.playback.start(song: song) }
        } else if let browseId = item.browseId {
            NavigationLink(value: Route.online(browseId: browseId, title: item.title)) { CollectionRow(item: item) }
        }
    }
}

/// Favourites, downloads, history and the playlists kept on the phone.
struct SongsScreen: View {
    @EnvironmentObject var model: Model
    @Environment(\.dismiss) private var dismiss
    let route: Route

    private var playlist: Playlist? {
        guard case let .mine(key) = route else { return nil }
        return model.library.data.playlists.first { $0.key == key }
    }

    private var title: String {
        switch route {
        case .liked: return "Favourite Songs"
        case .history: return "Recently Played"
        case .downloads: return "Downloaded"
        case .cached: return "Cached"
        default: return playlist?.name ?? ""
        }
    }

    private var songs: [Song] {
        switch route {
        case .liked: return model.library.data.liked
        case .history: return model.library.data.history
        case .downloads: return model.library.data.downloads
        case .cached: return model.library.cachedSongs()
        default: return playlist?.songs ?? []
        }
    }

    var body: some View {
        let list = songs
        List {
            PlayButtons(songs: list)
            if !list.isEmpty && route != .downloads { DownloadButton(songs: list) }
            if list.isEmpty {
                Text("Nothing here yet").foregroundStyle(.secondary).listRowSeparator(.hidden)
            }
            ForEach(Array(list.enumerated()), id: \.offset) { index, song in
                SongRow(song: song, remove: removal(song)) {
                    model.playback.playAll(songs: list, from: Int32(index))
                }
            }
        }
        .listStyle(.plain)
        .barInset()
        .navigationTitle(title)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                if let playlist {
                    Menu {
                        Button(role: .destructive) {
                            dismiss()
                            model.library.deletePlaylist(key: playlist.key)
                        } label: { Label("Delete Playlist", systemImage: "trash") }
                    } label: { Image(systemName: "ellipsis.circle") }
                }
            }
        }
    }

    private func removal(_ song: Song) -> (() -> Void)? {
        guard let key = playlist?.key else { return nil }
        return { model.library.removeFromPlaylist(key: key, song: song) }
    }
}

struct PlaylistsScreen: View {
    @EnvironmentObject var model: Model
    @State private var creating = false
    @State private var name = ""

    var body: some View {
        List {
            Button { creating = true } label: { Label("New Playlist", systemImage: "plus") }
            ForEach(Array(model.library.data.playlists.enumerated()), id: \.offset) { _, playlist in
                NavigationLink(value: Route.mine(key: playlist.key)) {
                    HStack(spacing: 12) {
                        Artwork(url: playlist.songs.first?.artwork, radius: 6, shines: false).frame(width: 48, height: 48)
                        VStack(alignment: .leading) {
                            Text(playlist.name)
                            Text("\(playlist.songs.count) songs").font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .barInset()
        .navigationTitle("Playlists")
        .alert("New Playlist", isPresented: $creating) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) { name = "" }
            Button("Create") {
                let wanted = name.trimmingCharacters(in: .whitespaces)
                if !wanted.isEmpty { model.library.createPlaylist(name: wanted, first: nil) }
                name = ""
            }
        }
    }
}

/// An album, playlist or artist from YouTube Music.
struct OnlineScreen: View {
    @EnvironmentObject var model: Model
    let browseId: String
    let title: String
    @State private var load: PageLoad?

    var body: some View {
        List {
            if let page = load?.page {
                content(page)
            } else if let error = load?.error {
                Text(model.friendly(error)).foregroundStyle(.secondary).listRowBackground(Color.clear)
                Button("Try Again") { load?.reload() }.listRowBackground(Color.clear)
            } else {
                OxideLoader(size: 36).frame(maxWidth: .infinity).listRowSeparator(.hidden).listRowBackground(Color.clear)
            }
        }
        .listStyle(.plain)
        .barInset()
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if load == nil { load = model.core.page(browseId: browseId) } }
    }

    @ViewBuilder private func content(_ page: Page) -> some View {
        let songs = allSongs(page)
        header(page)
        if !songs.isEmpty {
            PlayButtons(songs: songs)
            DownloadButton(songs: songs, keepAs: page.title.isEmpty ? title : page.title)
        }
        ForEach(Array(page.shelves.enumerated()), id: \.offset) { _, shelf in
            shelfView(shelf, titled: page.shelves.count > 1, songs: songs)
        }
    }

    private func header(_ page: Page) -> some View {
        VStack(spacing: 8) {
            if page.artwork != nil {
                Artwork(url: page.artwork, radius: 12).frame(width: 230, height: 230)
                    .shadow(color: .black.opacity(0.35), radius: 18, y: 10)
            }
            Text(page.title.isEmpty ? title : page.title).font(.title2.bold()).multilineTextAlignment(.center)
            Text(page.subtitle).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .listRowSeparator(.hidden)
    }

    @ViewBuilder private func shelfView(_ shelf: Shelf, titled: Bool, songs: [Song]) -> some View {
        // Songs are listed; albums and artists are shown as cards.
        if !shelf.grid && shelf.items.allSatisfy({ $0.song == nil }) {
            ShelfRow(title: shelf.title, items: shelf.items)
                .listRowInsets(EdgeInsets(top: 12, leading: 0, bottom: 12, trailing: 0))
                .listRowSeparator(.hidden)
        } else {
            if titled {
                Text(shelf.title).font(.title3.bold()).listRowSeparator(.hidden)
            }
            ForEach(Array(shelf.items.enumerated()), id: \.offset) { _, item in
                row(item, songs)
            }
        }
    }

    @ViewBuilder private func row(_ item: Item, _ songs: [Song]) -> some View {
        if let song = item.song {
            SongRow(song: song) {
                let index = songs.firstIndex { $0.key == song.key } ?? 0
                model.playback.playAll(songs: songs, from: Int32(index))
            }
        } else if let browseId = item.browseId {
            NavigationLink(value: Route.online(browseId: browseId, title: item.title)) { CollectionRow(item: item) }
        }
    }

    private func allSongs(_ page: Page) -> [Song] {
        var seen = Set<String>()
        var songs: [Song] = []
        for shelf in page.shelves {
            for item in shelf.items {
                if let song = item.song, seen.insert(song.key).inserted { songs.append(song) }
            }
        }
        return songs
    }
}
