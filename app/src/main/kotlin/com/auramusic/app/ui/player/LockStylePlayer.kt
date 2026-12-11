package com.auramusic.app.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import com.auramusic.app.db.entities.LyricsEntity
import com.auramusic.app.ui.component.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.auramusic.app.R
import com.auramusic.app.constants.ShowLyricsKey
import com.auramusic.app.utils.rememberPreference
import com.auramusic.app.extensions.toggleRepeatMode
import com.auramusic.app.lockscreen.ActionChip
import com.auramusic.app.lockscreen.OutputChip
import com.auramusic.app.lockscreen.RoundButton
import com.auramusic.app.lockscreen.ToggleButton
import com.auramusic.app.lockscreen.WaveformSeekBar
import com.auramusic.app.lockscreen.isLandscape
import com.auramusic.app.lockscreen.rememberArtworkAccent
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.ui.component.BottomSheetState
import com.auramusic.app.ui.component.LocalBottomSheetPageState
import com.auramusic.app.ui.component.LocalMenuState
import com.auramusic.app.ui.menu.PlayerMenu
import com.auramusic.app.ui.utils.ShowMediaInfo
import com.auramusic.app.ui.utils.toHighQualityThumbnail

private val Scrim = Color(0xFF0B0B0E)

/**
 * The in-app player, drawn the same way as the lock screen player: a blurred, tinted artwork
 * wash, a big rounded cover with the title laid over it, a waveform seek bar and round
 * transport buttons filled with the artwork's colour.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LockStylePlayerBody(
    connection: PlayerConnection,
    metadata: MediaMetadata,
    navController: NavController,
    state: BottomSheetState,
    bottomPadding: Dp,
    guest: Boolean,
    onShare: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent by animateColorAsState(rememberArtworkAccent(metadata.thumbnailUrl), tween(600), label = "accent")
    val isPlaying by connection.isEffectivelyPlaying.collectAsState()
    val currentSong by connection.currentSong.collectAsState(initial = null)
    val liked = currentSong?.song?.liked == true
    val shuffle by connection.shuffleModeEnabled.collectAsState()
    val repeatMode by connection.repeatMode.collectAsState()
    val menuState = LocalMenuState.current
    val sheetPage = LocalBottomSheetPageState.current
    val title = metadata.title
    val artist = metadata.artists.joinToString { it.name }
    val artwork = metadata.thumbnailUrl?.toHighQualityThumbnail()
    val landscape = isLandscape()
    var showLyrics by rememberPreference(ShowLyricsKey, false)
    val lyrics by connection.currentLyrics.collectAsState(initial = null)
    val lyricsText = remember(lyrics) { lyrics?.lyrics?.trim() }
    val lyricsOn = showLyrics

    Box(modifier.fillMaxSize()) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.6f,
            modifier = Modifier.fillMaxSize().blur(90.dp),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.28f), Scrim.copy(alpha = 0.55f), Scrim.copy(alpha = 0.92f)),
                ),
            ),
        )

        val topBar: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                RoundButton(
                    R.drawable.expand_more,
                    stringResource(R.string.lock_screen_player_collapse),
                    size = 44.dp,
                    container = Color.White.copy(alpha = 0.1f),
                    onClick = state::collapseSoft,
                )
                Text(
                    text = stringResource(R.string.now_playing),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                RoundButton(
                    R.drawable.more_horiz,
                    stringResource(R.string.more_options),
                    size = 44.dp,
                    container = Color.White.copy(alpha = 0.1f),
                    onClick = {
                        menuState.show {
                            PlayerMenu(
                                mediaMetadata = metadata,
                                navController = navController,
                                playerBottomSheetState = state,
                                onShowDetailsDialog = { sheetPage.show { ShowMediaInfo(metadata.id) } },
                                onDismiss = menuState::dismiss,
                            )
                        }
                    },
                )
            }
        }

        val stage: @Composable (Modifier) -> Unit = { m ->
            AnimatedContent(
                targetState = if (!lyricsOn) 0 else if (lyricsText == null) 1 else if (lyricsText == LyricsEntity.LYRICS_NOT_FOUND) 2 else 3,
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) },
                modifier = m,
                label = "stage",
            ) { mode ->
                when (mode) {
                    3 -> ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center, color = Color.White)) {
                        MaterialTheme(colorScheme = darkColorScheme(primary = Color.White)) {
                            Lyrics(
                                sliderPositionProvider = { null },
                                modifier = Modifier.fillMaxSize(),
                                showLyrics = true,
                                disableInteractiveFeatures = true,
                            )
                        }
                    }
                    1 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator(indicatorColor = Color.White, containerColor = Color.White.copy(alpha = 0.12f))
                    }
                    2 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.lyrics_not_found), color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                    }
                    else -> BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(minOf(maxWidth, maxHeight)).clip(RoundedCornerShape(32.dp))) {
                            AsyncImage(model = artwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)),
                                ),
                            )
                            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(artist, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        val controls: @Composable () -> Unit = {
            if (lyricsOn) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    AsyncImage(model = artwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artist, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (!landscape && !lyricsOn) OutputChip(accent)
            WaveformSeekBar(connection = connection, songId = metadata.id, accent = accent, isPlaying = isPlaying)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                ToggleButton(
                    icon = if (shuffle) R.drawable.shuffle_bold else R.drawable.shuffle,
                    description = stringResource(R.string.shuffle),
                    active = shuffle,
                    accent = accent,
                    onClick = { if (!guest) connection.toggleShuffle() },
                )
                RoundButton(
                    R.drawable.skip_previous, stringResource(R.string.previous), size = 60.dp, iconSize = 32.dp,
                    container = Color.White.copy(alpha = 0.12f),
                    onClick = { if (!guest) connection.seekToPrevious() },
                )
                RoundButton(
                    icon = if (isPlaying) R.drawable.pause else R.drawable.play,
                    description = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    size = 78.dp,
                    iconSize = 38.dp,
                    container = accent,
                    tint = if (0.2126f * accent.red + 0.7152f * accent.green + 0.0722f * accent.blue > 0.5f) Color.Black else Color.White,
                    onClick = connection::togglePlayPause,
                )
                RoundButton(
                    R.drawable.skip_next, stringResource(R.string.next), size = 60.dp, iconSize = 32.dp,
                    container = Color.White.copy(alpha = 0.12f),
                    onClick = { if (!guest) connection.seekToNext() },
                )
                ToggleButton(
                    icon = when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> R.drawable.repeat_one_on
                        Player.REPEAT_MODE_ALL -> R.drawable.repeat_on
                        else -> R.drawable.repeat
                    },
                    description = stringResource(R.string.repeat),
                    active = repeatMode != Player.REPEAT_MODE_OFF,
                    accent = accent,
                    onClick = { if (!guest) connection.player.toggleRepeatMode() },
                )
            }
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                ActionChip(
                    icon = if (liked) R.drawable.favorite else R.drawable.favorite_border,
                    label = stringResource(R.string.like),
                    active = liked,
                    accent = accent,
                    onClick = connection::toggleLike,
                )
                ActionChip(
                    icon = R.drawable.lyrics,
                    label = stringResource(R.string.lyrics),
                    active = showLyrics,
                    accent = accent,
                    onClick = { showLyrics = !showLyrics },
                )
                ActionChip(
                    icon = R.drawable.share,
                    label = stringResource(R.string.share),
                    active = false,
                    accent = accent,
                    onClick = onShare,
                )
                ActionChip(
                    icon = R.drawable.queue_music,
                    label = stringResource(R.string.queue),
                    active = false,
                    accent = accent,
                    onClick = onQueue,
                )
            }
        }

        if (landscape) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                stage(Modifier.weight(1f).fillMaxSize())
                Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    topBar()
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    ) { controls() }
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 22.dp)
                    .padding(top = 8.dp, bottom = bottomPadding),
            ) {
                topBar()
                Spacer(Modifier.height(16.dp))
                stage(Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                controls()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
