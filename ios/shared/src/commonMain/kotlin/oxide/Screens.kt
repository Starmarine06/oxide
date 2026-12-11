package oxide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class HomeState {
    var page by mutableStateOf<Page?>(null)
    var error by mutableStateOf<String?>(null)
}

class SearchState {
    var query by mutableStateOf("")
    var filter by mutableStateOf(Filter.SONGS)
    var results by mutableStateOf(emptyList<Item>())
    var status by mutableStateOf<String?>("Search for music")
}

private suspend fun load(onError: (String) -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e.message ?: "Could not load")
    }
}

@Composable
fun HomeScreen(app: Oxide, state: HomeState, open: (Route) -> Unit) {
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        if (state.page == null) {
            state.error = null
            load({ state.error = it }) { state.page = app.youtube.page(YouTube.HOME) }
        }
    }
    val page = state.page
    LazyColumn(Modifier.fillMaxSize()) {
        item { Text("Oxide", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineMedium) }
        if (page == null) {
            item {
                Column(Modifier.padding(16.dp)) {
                    val error = state.error
                    if (error == null) {
                        CircularProgressIndicator()
                    } else {
                        Text(error)
                        Button({ attempt++ }) { Text("Try again") }
                    }
                }
            }
        }
        val recent = app.library.data.history.take(12)
        if (recent.isNotEmpty()) {
            item { Heading("Listen again") }
            item { Cards(app, recent.map { Item(it.title, it.artist, it.artwork, song = it) }, open) }
        }
        page?.shelves?.forEach { shelf ->
            item { Heading(shelf.title) }
            item { Cards(app, shelf.items, open) }
        }
    }
}

@Composable
private fun Cards(app: Oxide, items: List<Item>, open: (Route) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items) { item ->
            Column(
                Modifier.width(140.dp).clickable {
                    val song = item.song
                    if (song != null) app.playback.start(song) else item.browseId?.let { open(Route.Online(it)) }
                },
            ) {
                AsyncImage(
                    model = item.artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    item.subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun SearchScreen(app: Oxide, state: SearchState, open: (Route) -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun search() {
        val query = state.query
        val filter = state.filter
        if (query.isBlank()) return
        focus.clearFocus()
        state.status = "Searching"
        state.results = emptyList()
        scope.launch {
            load({ state.status = it }) {
                val found = app.youtube.search(query, filter)
                // The filter may have changed while this was loading.
                if (filter == state.filter && query == state.query) {
                    state.results = found
                    state.status = if (found.isEmpty()) "Nothing found" else null
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = state.query,
            onValueChange = { state.query = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(28.dp)),
            placeholder = { Text("Search YouTube Music") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Filter.entries) { filter ->
                FilterChip(
                    selected = state.filter == filter,
                    onClick = {
                        state.filter = filter
                        search()
                    },
                    label = { Text(filter.label) },
                )
            }
        }
        state.status?.let { Text(it, Modifier.padding(16.dp)) }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.results) { item ->
                val song = item.song
                if (song != null) {
                    SongRow(app, song) {
                        focus.clearFocus()
                        app.playback.start(song)
                    }
                } else {
                    CollectionRow(item.title, item.subtitle, item.artwork) { item.browseId?.let { open(Route.Online(it)) } }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(app: Oxide, open: (Route) -> Unit) {
    val data = app.library.data
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Heading("Together") }
        item { CollectionRow("Oxide Jam", "Listen with others", null) { open(Route.Jam) } }
        item { CollectionRow("Continue on other devices", "Move the music between devices", null) { open(Route.Devices) } }
        item { Heading("Library") }
        item { CollectionRow("Liked songs", "${data.liked.size} songs", data.liked.firstOrNull()?.artwork) { open(Route.Liked) } }
        item { CollectionRow("Downloads", "${data.downloads.size} songs", data.downloads.firstOrNull()?.artwork) { open(Route.Downloads) } }
        item { CollectionRow("History", "${data.history.size} songs", data.history.firstOrNull()?.artwork) { open(Route.History) } }
        if (app.account.signedIn) {
            item { Heading("YouTube Music") }
            ACCOUNT_PAGES.forEach { (title, browseId) ->
                item { CollectionRow(title, "From your account", null) { open(Route.Online(browseId, title)) } }
            }
        } else {
            item { TextButton({ app.account.signIn() }, Modifier.padding(8.dp)) { Text("Sign in to YouTube Music") } }
        }
        item { Heading("Playlists") }
        items(data.playlists) { playlist ->
            CollectionRow(playlist.name, "${playlist.songs.size} songs", playlist.songs.firstOrNull()?.artwork) {
                open(Route.Mine(playlist.id))
            }
        }
        item { TextButton({ creating = true }, Modifier.padding(8.dp)) { Text("New playlist") } }
    }
    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New playlist") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    app.library.createPlaylist(name.trim(), null)
                    name = ""
                    creating = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton({ creating = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun RouteScreen(app: Oxide, route: Route, open: (Route) -> Unit, back: () -> Unit) {
    if (route is Route.Online) {
        OnlineScreen(app, route, open, back)
        return
    }
    if (route == Route.Jam) return JamScreen(app, back)
    if (route == Route.Devices) return DevicesScreen(app, back)
    val data = app.library.data
    val playlist = (route as? Route.Mine)?.let { mine -> data.playlists.find { it.id == mine.playlistId } }
    val title = when (route) {
        Route.Liked -> "Liked songs"
        Route.History -> "History"
        Route.Downloads -> "Downloads"
        else -> playlist?.name.orEmpty()
    }
    val songs = when (route) {
        Route.Liked -> data.liked
        Route.History -> data.history
        Route.Downloads -> data.downloads
        else -> playlist?.songs.orEmpty()
    }
    LazyColumn(Modifier.fillMaxSize()) {
        header(title, "${songs.size} songs", null, back)
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayButtons(app, songs)
                playlist?.let {
                    TextButton({
                        back()
                        app.library.deletePlaylist(it.id)
                    }) { Text("Delete") }
                }
            }
        }
        itemsIndexed(songs) { position, song ->
            val remove: (() -> Unit)? = playlist?.let { { app.library.removeFromPlaylist(it.id, song.id) } }
            SongRow(app, song, onRemove = remove) { app.playback.playAll(songs, position) }
        }
    }
}

@Composable
private fun OnlineScreen(app: Oxide, route: Route.Online, open: (Route) -> Unit, back: () -> Unit) {
    var page by remember { mutableStateOf<Page?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(route.browseId) {
        load({ error = it }) { page = app.youtube.page(route.browseId) }
    }
    val shown = page
    val all = shown?.shelves.orEmpty().flatMap { shelf -> shelf.items.mapNotNull { it.song } }.distinctBy { it.id }
    LazyColumn(Modifier.fillMaxSize()) {
        header(shown?.title.orEmpty().ifEmpty { route.title }, shown?.subtitle.orEmpty(), shown?.artwork, back)
        if (shown == null) {
            item {
                Box(Modifier.padding(16.dp)) {
                    val message = error
                    if (message == null) CircularProgressIndicator() else Text(message)
                }
            }
        }
        if (all.isNotEmpty()) item { Row(Modifier.padding(horizontal = 16.dp)) { PlayButtons(app, all) } }
        shown?.shelves?.forEach { shelf ->
            if (shown.shelves.size > 1) item { Heading(shelf.title) }
            // Songs are listed; albums and artists are shown as cards.
            if (!shelf.grid && shelf.items.all { it.song == null }) {
                item { Cards(app, shelf.items, open) }
            } else {
                items(shelf.items) { item ->
                    val song = item.song
                    if (song != null) {
                        SongRow(app, song) { app.playback.playAll(all, all.indexOfFirst { it.id == song.id }) }
                    } else {
                        CollectionRow(item.title, item.subtitle, item.artwork) { item.browseId?.let { open(Route.Online(it)) } }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.header(title: String, subtitle: String, artwork: String?, back: () -> Unit) = item {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth()) { Control(Icons.AutoMirrored.Rounded.ArrowBack, "Back", back) }
        artwork?.let { Artwork(it, 200.dp) }
        Text(title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.headlineSmall)
        Text(
            subtitle,
            Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayButtons(app: Oxide, songs: List<Song>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ app.playback.playAll(songs) }, enabled = songs.isNotEmpty()) { Text("Play") }
        FilledTonalButton({ app.playback.shuffleAll(songs) }, enabled = songs.isNotEmpty()) { Text("Shuffle") }
    }
}

private val ACCOUNT_PAGES = listOf(
    "Liked music" to "VLLM",
    "Your playlists" to "FEmusic_liked_playlists",
    "Your albums" to "FEmusic_liked_albums",
    "Your artists" to "FEmusic_library_corpus_track_artists",
)

private val THEME_COLORS = listOf(0xFFED5564, 0xFFFF8A3D, 0xFFE9C46A, 0xFF4CAF50, 0xFF26A69A, 0xFF42A5F5, 0xFF7E57C2, 0xFFEC407A)

@Composable
fun SettingsScreen(app: Oxide) {
    val data = app.library.data
    LazyColumn(Modifier.fillMaxSize()) {
        item { Heading("Account") }
        item {
            TextButton(
                { if (app.account.signedIn) app.account.signOut() else app.account.signIn() },
                Modifier.padding(8.dp),
            ) { Text(if (app.account.signedIn) "Sign out of YouTube Music" else "Sign in to YouTube Music") }
        }
        item { Heading("Appearance") }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(THEME_COLORS) { color ->
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color(color))
                            .clickable { app.library.update { copy(themeColor = color) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (color == data.themeColor) Icon(Icons.Rounded.Check, "Selected", tint = Color.White)
                    }
                }
            }
        }
        item { Toggle("Dark theme", data.darkTheme) { on -> app.library.update { copy(darkTheme = on) } } }
        item { Toggle("Pure black background", data.pureBlack) { on -> app.library.update { copy(pureBlack = on) } } }
        item { Heading("Data") }
        item { TextButton({ app.library.update { copy(history = emptyList()) } }, Modifier.padding(8.dp)) { Text("Clear history") } }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
