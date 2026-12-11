package oxide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@Composable
fun SongRow(
    app: Oxide,
    song: Song,
    onRemove: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val downloaded = app.library.data.downloads.any { it.id == song.id }
    val marks = when {
        song.id in app.playback.downloading -> "Downloading • "
        downloaded -> "Downloaded • "
        else -> ""
    }

    @Composable
    fun item(label: String, action: () -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        onClick = {
            menu = false
            action()
        },
    )

    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.artwork, 52.dp)
        Titles(song.title, marks + song.artist, Modifier.weight(1f).padding(start = 12.dp), song.id == app.playback.current?.id)
        Box {
            Control(Icons.Rounded.MoreVert, "More") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                item(if (app.library.isLiked(song.id)) "Unlike" else "Like") { app.account.toggleLike(song) }
                item("Play next") { app.playback.playNext(song) }
                item("Add to queue") { app.playback.addToQueue(song) }
                item("Add to playlist") { picking = true }
                if (downloaded) {
                    item("Remove download") { app.playback.deleteDownload(song.id) }
                } else {
                    item("Download") { app.playback.download(song) }
                }
                onRemove?.let { item("Remove from this list", it) }
            }
        }
    }
    if (picking) PlaylistPicker(app, song) { picking = false }
}

@Composable
private fun PlaylistPicker(app: Oxide, song: Song, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { app.account.loadPlaylists() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add to playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                app.library.data.playlists.forEach { playlist ->
                    Text(
                        playlist.name,
                        Modifier.fillMaxWidth().clickable {
                            app.library.addToPlaylist(playlist.id, song)
                            onClose()
                        }.padding(vertical = 12.dp),
                    )
                }
                app.account.playlists.forEach { playlist ->
                    Text(
                        "${playlist.title} (YouTube)",
                        Modifier.fillMaxWidth().clickable {
                            app.account.addToPlaylist(playlist.browseId!!, song)
                            onClose()
                        }.padding(vertical = 12.dp),
                    )
                }
                OutlinedTextField(name, { name = it }, placeholder = { Text("New playlist") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                app.library.createPlaylist(name.trim(), song)
                onClose()
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

/** An album, playlist or artist in a list. */
@Composable
fun CollectionRow(title: String, subtitle: String, artwork: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artwork, 52.dp)
        Titles(title, subtitle, Modifier.weight(1f).padding(start = 12.dp))
    }
}

@Composable
fun Artwork(url: String?, size: Dp) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
fun Titles(title: String, subtitle: String, modifier: Modifier, active: Boolean = false) {
    Column(modifier) {
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            subtitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun Heading(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun Control(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label) }
}
