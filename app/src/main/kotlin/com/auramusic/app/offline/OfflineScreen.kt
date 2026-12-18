package com.auramusic.app.offline

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.auramusic.app.ui.component.pressScale
import com.auramusic.app.ui.component.NavigationTitle
import com.auramusic.app.constants.ListItemHeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.height
import androidx.compose.animation.AnimatedVisibility
import android.widget.Toast
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.Spacer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.auramusic.app.LocalDatabase
import com.auramusic.app.LocalPlayerAwareWindowInsets
import com.auramusic.app.LocalPlayerConnection
import com.auramusic.app.R
import com.auramusic.app.db.entities.Song
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.ui.component.LocalMenuState
import com.auramusic.app.ui.component.SongListItem
import com.auramusic.app.ui.menu.SongMenu
import com.auramusic.app.viewmodels.CachePlaylistViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything that plays with no connection: downloads and imported files. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineScreen(navController: NavController) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.offline_title)) },
        )
        OfflineContent(
            navController,
            LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom).asPaddingValues(),
        )
    }
}

/** A song's place in a saved playlist or album. */
data class OfflineMember(val groupId: String, val name: String, val songId: String)

private const val CACHED_ID = "cached_songs"

private data class Group(val id: String, val name: String, val songs: List<Song>)

private fun groups(members: List<OfflineMember>, byId: Map<String, Song>) =
    members.groupBy { it.groupId }.mapNotNull { (id, rows) ->
        val songs = rows.mapNotNull { byId[it.songId] }
        if (songs.isEmpty()) null else Group(id, rows.first().name, songs)
    }

/** The offline home, also shown in place of Home when the internet is gone. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OfflineContent(
    navController: NavController,
    contentPadding: PaddingValues,
    cacheModel: CachePlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val menuState = LocalMenuState.current
    val scope = rememberCoroutineScope()

    val saved by remember { database.offlineSongs() }.collectAsState(initial = emptyList())
    // Songs kept by the player's cache while listening also play with no connection.
    val cached by cacheModel.cachedSongs.collectAsState()
    val all = remember(saved, cached) { saved + cached.filter { c -> saved.none { it.id == c.id } } }
    val cachedIds = remember(cached) { cached.map { it.id }.toSet() }
    // 0 everything, 1 downloads, 2 imported, 3 cached
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val playlistRows by remember { database.offlinePlaylists() }.collectAsState(initial = emptyList())
    val albumRows by remember { database.offlineAlbums() }.collectAsState(initial = emptyList())
    val recentIds by remember { database.offlineRecentIds() }.collectAsState(initial = emptyList())
    val byId = remember(all) { all.associateBy { it.id } }
    val cachedName = stringResource(R.string.cached_playlist)
    // The songs kept by listening get a card of their own, first on the shelf.
    val cachedOnly = remember(cached, saved) {
        val kept = saved.map { it.id }.toSet()
        cached.filter { it.id !in kept }
    }
    val playlists = remember(playlistRows, byId, cachedOnly, cachedName) {
        val own = groups(playlistRows, byId)
        if (cachedOnly.isEmpty()) own else listOf(Group(CACHED_ID, cachedName, cachedOnly)) + own
    }
    val albums = remember(albumRows, byId) { groups(albumRows, byId) }
    val recent = remember(recentIds, byId) { recentIds.mapNotNull { byId[it] } }
    val liked = remember(all) { all.filter { it.song.liked } }

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    // 0 title, 1 artist, 2 newest
    var sort by rememberSaveable { mutableIntStateOf(0) }
    // The playlist or album being looked at.
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = (playlists + albums).firstOrNull { it.id == openId }
    val songs = remember(all, open, filter, query, sort) {
        val base = (open?.songs ?: all)
            .filter {
                when (filter) {
                    1 -> !it.song.isLocal && it.song.isDownloaded
                    2 -> it.song.isLocal
                    3 -> it.id in cachedIds && !it.song.isDownloaded
                    else -> true
                }
            }
            .filter { song ->
                query.isBlank() || song.song.title.contains(query.trim(), ignoreCase = true) ||
                    song.artists.any { it.name.contains(query.trim(), ignoreCase = true) }
            }
        when {
            sort == 1 -> base.sortedBy { it.artists.firstOrNull()?.name?.lowercase().orEmpty() }
            sort == 2 -> base.sortedByDescending { it.song.dateDownload }
            // A playlist or album keeps its own order.
            else -> base
        }
    }
    val picks = remember(all.map { it.id }) { all.shuffled().take(20) }
    val rowWidth = (LocalConfiguration.current.screenWidthDp * 0.9f).dp
    // Rows to browse by get out of the way while searching.
    val browsing = open == null && query.isBlank()
    BackHandler(enabled = openId != null) { openId = null }
    var importing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Song?>(null) }

    fun bringIn(find: () -> List<android.net.Uri>) {
        importing = true
        scope.launch {
            val failed = withContext(Dispatchers.IO) {
                runCatching { OfflineLibrary.import(context, database, find()) }.getOrDefault(1)
            }
            importing = false
            if (failed > 0) {
                Toast.makeText(context, context.getString(R.string.offline_import_failed, failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isNotEmpty()) bringIn { files }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) bringIn { OfflineLibrary.audioIn(context, folder) }
    }

    fun play(list: List<Song>, from: Int) {
        playerConnection?.playQueue(
            ListQueue(
                title = context.getString(R.string.offline_title),
                items = list.map { it.toMediaItem() },
                startIndex = from,
            ),
        )
    }

    val gone by remember { Connection.offline(context) }.collectAsState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            item(key = "actions") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    // Chips on the left, like the moods online.
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(R.string.offline_all, R.string.offline_downloads, R.string.offline_imported, R.string.cached_playlist)
                                .forEachIndexed { index, label ->
                                    FilterChip(
                                        selected = filter == index,
                                        onClick = { filter = index },
                                        label = { Text(stringResource(label)) },
                                    )
                                }
                        }
                        IconButton(onClick = {
                            searching = !searching
                            query = ""
                        }) {
                            Icon(
                                painterResource(if (searching) R.drawable.close else R.drawable.search),
                                contentDescription = stringResource(R.string.offline_search),
                            )
                        }
                        Box {
                            IconButton(onClick = { choosing = true }) {
                                Icon(painterResource(R.drawable.more_vert), contentDescription = stringResource(R.string.offline_options))
                            }
                            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                                @Composable
                                fun choice(label: Int, chosen: Boolean, pick: () -> Unit) = DropdownMenuItem(
                                    text = { Text(stringResource(label)) },
                                    trailingIcon = if (chosen) {
                                        { Icon(painterResource(R.drawable.check), contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        choosing = false
                                        pick()
                                    },
                                )
                                choice(R.string.offline_sort_title, sort == 0) { sort = 0 }
                                choice(R.string.offline_sort_artist, sort == 1) { sort = 1 }
                                choice(R.string.offline_sort_new, sort == 2) { sort = 2 }
                                HorizontalDivider()
                                choice(R.string.offline_import, false) { picker.launch(arrayOf("audio/*")) }
                                choice(R.string.offline_folder, false) { folderPicker.launch(null) }
                            }
                        }
                    }
                    if (importing) Text(stringResource(R.string.offline_importing))
                    AnimatedVisibility(visible = searching) {
                        val focus = remember { FocusRequester() }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    }
                    if (songs.isEmpty()) {
                        Text(
                            stringResource(R.string.offline_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }
            if (browsing && all.isNotEmpty()) {
                item(key = "quick") {
                    Column(Modifier.animateItem()) {
                        NavigationTitle(
                            title = stringResource(R.string.offline_quick),
                            onPlayAllClick = { play(picks, 0) },
                        )
                        LazyHorizontalGrid(
                            rows = GridCells.Fixed(minOf(4, picks.size)),
                            modifier = Modifier.fillMaxWidth().height(ListItemHeight * minOf(4, picks.size)),
                        ) {
                            items(count = picks.size, key = { picks[it].id }) { index ->
                                SongListItem(
                                    song = picks[index],
                                    showDownloadIcon = false,
                                    isSwipeable = false,
                                    modifier = Modifier.width(rowWidth).clickable { play(picks, index) },
                                )
                            }
                        }
                    }
                }
                if (recent.isNotEmpty()) {
                    item(key = "recent") { Shelf(R.string.offline_again) { Tiles(recent) { play(recent, it) } } }
                }
                if (playlists.isNotEmpty()) {
                    item(key = "playlists") { Shelf(R.string.offline_playlists) { Cards(playlists) { openId = it.id } } }
                }
                if (albums.isNotEmpty()) {
                    item(key = "albums") { Shelf(R.string.offline_albums) { Cards(albums) { openId = it.id } } }
                }
                if (liked.isNotEmpty()) {
                    item(key = "liked") { Shelf(R.string.offline_liked) { Tiles(liked) { play(liked, it) } } }
                }
                item(key = "all") { NavigationTitle(title = stringResource(R.string.offline_songs)) }
            }
            if (open != null) {
                item(key = "heading") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    ) {
                        IconButton(onClick = { openId = null }) {
                            Icon(painterResource(R.drawable.arrow_back), contentDescription = stringResource(R.string.offline_show_all))
                        }
                        Heading(open.name, Modifier.weight(1f))
                        IconButton(onClick = { play(songs, 0) }) {
                            Icon(painterResource(R.drawable.play), contentDescription = stringResource(R.string.offline_play))
                        }
                    }
                }
            }
            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                // An imported file has only what we can do with it ourselves.
                val more = {
                    if (song.song.isLocal) {
                        removing = song
                    } else {
                        menuState.show {
                            SongMenu(originalSong = song, navController = navController, onDismiss = menuState::dismiss)
                        }
                    }
                }
                SongListItem(
                    song = song,
                    showDownloadIcon = false,
                    isSwipeable = false,
                    trailingContent = {
                        IconButton(onClick = more) {
                            Icon(
                                painterResource(if (song.song.isLocal) R.drawable.close else R.drawable.more_vert),
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .combinedClickable(onClick = { play(songs, index) }, onLongClick = more),
                )
            }
    }

    AnimatedVisibility(
        visible = gone,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
            Text(
                stringResource(R.string.offline_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
            )
        }
    }
    }

    removing?.let { song ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.offline_remove_title)) },
            text = { Text(stringResource(R.string.offline_remove_text, song.song.title)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch(Dispatchers.IO) { OfflineLibrary.remove(context, database, song.song) }
                }) { Text(stringResource(R.string.offline_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.jam_cancel)) }
            },
        )
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun Tile(cover: String?, title: String, subtitle: String?, playlist: String? = null, onClick: () -> Unit) {
    Column(Modifier.pressScale().width(140.dp).clickable(onClick = onClick)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Icon(painterResource(R.drawable.music_note), contentDescription = null)
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (playlist != null) PlaylistDownloadBar(playlist, Modifier.align(Alignment.BottomCenter))
        }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (!subtitle.isNullOrEmpty()) Text(
            subtitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Cards(groups: List<Group>, onOpen: (Group) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(groups, key = { it.id }) { group ->
            // A saved song's cover is on the phone; the playlist's own may not be.
            Tile(group.songs.first().song.thumbnailUrl, group.name, null, group.id) { onOpen(group) }
        }
    }
}

@Composable
private fun Tiles(songs: List<Song>, onPlay: (Int) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
            Tile(song.song.thumbnailUrl, song.song.title, song.artists.joinToString { it.name }) { onPlay(index) }
        }
    }
}

@Composable
private fun Shelf(title: Int, content: @Composable () -> Unit) {
    Column {
        NavigationTitle(title = stringResource(title))
        content()
    }
}
