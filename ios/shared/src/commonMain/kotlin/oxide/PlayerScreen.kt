package oxide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException

@Composable
fun MiniPlayer(app: Oxide, onOpen: () -> Unit) {
    val playback = app.playback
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
                PlayPause(playback)
                Control(Icons.Rounded.SkipNext, "Next") { playback.onNext() }
            }
        }
    }
}

@Composable
fun PlayerScreen(app: Oxide, onClose: () -> Unit) {
    val playback = app.playback
    val song = playback.current ?: return
    var showLyrics by remember { mutableStateOf(false) }
    // The surface also stops taps reaching the screen underneath.
    Surface(Modifier.fillMaxSize().clickable(enabled = false) {}) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Control(Icons.Rounded.KeyboardArrowDown, "Close", onClose)
                Spacer(Modifier.weight(1f))
                SleepButton(playback)
                TextButton({ showLyrics = !showLyrics }) { Text(if (showLyrics) "Queue" else "Lyrics") }
            }
            if (showLyrics) {
                LyricsView(app, song, Modifier.weight(1f))
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Titles(song.title, song.artist, Modifier.fillMaxWidth())
                    Controls(app, song)
                }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                            AsyncImage(
                                model = song.artwork,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            )
                            Titles(song.title, song.artist, Modifier.fillMaxWidth().padding(top = 24.dp))
                            Controls(app, song)
                            Text("Queue", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    itemsIndexed(playback.queue) { position, queued ->
                        val remove: (() -> Unit)? =
                            if (position == playback.index) null else ({ playback.remove(position) })
                        SongRow(app, queued, onRemove = remove) { playback.select(position) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Controls(app: Oxide, song: Song) {
    val playback = app.playback
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toDouble() ?: playback.position
    Column(Modifier.fillMaxWidth()) {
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
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Control(Icons.Rounded.Shuffle, "Shuffle what is next") { playback.shuffleUpcoming() }
            Control(Icons.Rounded.SkipPrevious, "Previous") { playback.onPrevious() }
            PlayPause(playback)
            Control(Icons.Rounded.SkipNext, "Next") { playback.onNext() }
            Toggled(
                if (playback.repeat == Repeat.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                "Repeat",
                playback.repeat != Repeat.OFF,
            ) { playback.repeat = Repeat.entries[(playback.repeat.ordinal + 1) % Repeat.entries.size] }
        }
        val liked = app.library.isLiked(song.id)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Toggled(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                "Like",
                liked,
            ) { app.account.toggleLike(song) }
            Toggled(
                Icons.Rounded.Download,
                "Download",
                app.library.data.downloads.any { it.id == song.id } || song.id in playback.downloading,
            ) { playback.download(song) }
            TextButton({ playback.watch() }) { Text("Video") }
        }
        playback.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun LyricsView(app: Oxide, song: Song, modifier: Modifier) {
    var lines by remember(song.id) { mutableStateOf<List<Line>?>(null) }
    LaunchedEffect(song.id, song.duration > 0) {
        lines = try {
            app.lyrics.find(song)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
    val found = lines
    if (found.isNullOrEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (found == null) CircularProgressIndicator() else Text("No lyrics found")
        }
        return
    }
    val active = found.indexOfLast { it.time >= 0 && it.time <= app.playback.position + 0.3 }
    val state = rememberLazyListState()
    LaunchedEffect(active) {
        if (active >= 0) state.animateScrollToItem((active - 3).coerceAtLeast(0))
    }
    LazyColumn(modifier.fillMaxWidth(), state) {
        itemsIndexed(found) { position, line ->
            Text(
                line.text,
                Modifier.fillMaxWidth()
                    .clickable(enabled = line.time >= 0) { app.playback.seek(line.time) }
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                textAlign = TextAlign.Center,
                style = if (line.time >= 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                color = if (position == active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun SleepButton(playback: Playback) {
    var menu by remember { mutableStateOf(false) }
    Box {
        TextButton({ menu = true }) {
            Text(if (playback.sleepMinutes > 0) "Sleep: ${playback.sleepMinutes} min" else "Sleep timer")
        }
        DropdownMenu(menu, { menu = false }) {
            listOf(0, 15, 30, 60).forEach { minutes ->
                DropdownMenuItem(
                    text = { Text(if (minutes == 0) "Off" else "$minutes minutes") },
                    onClick = {
                        menu = false
                        playback.sleep(minutes)
                    },
                )
            }
        }
    }
}

@Composable
private fun PlayPause(playback: Playback) {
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
private fun Toggled(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    IconButton(onClick) {
        Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun time(seconds: Double): String {
    val total = seconds.toInt()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
