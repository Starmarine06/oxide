package oxide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.materialkolor.rememberDynamicColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun App(youtube: YouTube, playback: Playback) {
    // Same seed colour as the Android app.
    MaterialTheme(colorScheme = rememberDynamicColorScheme(seedColor = Color(0xFFED5564), isDark = true)) {
        Surface(Modifier.fillMaxSize()) {
            var expanded by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column {
                    Box(Modifier.weight(1f)) { Search(youtube, playback) }
                    MiniPlayer(playback) { expanded = true }
                }
            }
            if (expanded) PlayerScreen(playback) { expanded = false }
        }
    }
}

@Composable
private fun Search(youtube: YouTube, playback: Playback) {
    var query by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var status by remember { mutableStateOf<String?>("Search for a song") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun search() {
        if (query.isBlank()) return
        focus.clearFocus()
        status = "Searching"
        scope.launch {
            try {
                songs = youtube.search(query)
                status = if (songs.isEmpty()) "No songs found" else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Search failed"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(28.dp)),
            placeholder = { Text("Search YouTube Music") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        status?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(songs) { _, song ->
                SongRow(song, song.id == playback.current?.id) {
                    focus.clearFocus()
                    playback.start(song)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(playback: Playback, onOpen: () -> Unit) {
    val song = playback.current ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.clickable(onClick = onOpen)) {
        Column {
            LinearProgressIndicator(
                progress = { if (playback.duration > 0) (playback.position / playback.duration).toFloat() else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artwork, 48.dp)
                Titles(song.title, playback.message ?: song.artist, Modifier.weight(1f).padding(horizontal = 12.dp))
                PlayButton(playback)
                Control(Icons.Rounded.SkipNext, "Next") { playback.onNext() }
            }
        }
    }
}

@Composable
private fun PlayerScreen(playback: Playback, onClose: () -> Unit) {
    val song = playback.current ?: return
    // The surface also stops taps reaching the screen underneath.
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth()) { Control(Icons.Rounded.KeyboardArrowDown, "Close", onClose) }
                    AsyncImage(
                        model = song.artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    Titles(song.title, song.artist, Modifier.fillMaxWidth().padding(top = 24.dp))
                    Seek(playback)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Control(Icons.Rounded.SkipPrevious, "Previous") { playback.onPrevious() }
                        PlayButton(playback)
                        Control(Icons.Rounded.SkipNext, "Next") { playback.onNext() }
                    }
                    playback.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Queue", Modifier.fillMaxWidth().padding(top = 24.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            itemsIndexed(playback.queue) { position, queued ->
                SongRow(queued, position == playback.index) { playback.select(position) }
            }
        }
    }
}

@Composable
private fun Seek(playback: Playback) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toDouble() ?: playback.position
    Slider(
        value = shown.toFloat(),
        onValueChange = { dragged = it },
        onValueChangeFinished = {
            dragged?.let { playback.seek(it.toDouble()) }
            dragged = null
        },
        valueRange = 0f..playback.duration.toFloat().coerceAtLeast(1f),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(time(shown), style = MaterialTheme.typography.labelSmall)
        Text(time(playback.duration), style = MaterialTheme.typography.labelSmall)
    }
}

private fun time(seconds: Double): String {
    val total = seconds.toInt()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

@Composable
private fun SongRow(song: Song, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.artwork, 52.dp)
        Titles(song.title, song.artist, Modifier.weight(1f).padding(start = 12.dp), active)
    }
}

@Composable
private fun Artwork(url: String?, size: Dp) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
private fun Titles(title: String, subtitle: String, modifier: Modifier, active: Boolean = false) {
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
private fun PlayButton(playback: Playback) {
    if (playback.loading) {
        CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
    } else {
        Control(
            if (playback.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (playback.playing) "Pause" else "Play",
        ) { playback.toggle() }
    }
}

@Composable
private fun Control(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label) }
}
