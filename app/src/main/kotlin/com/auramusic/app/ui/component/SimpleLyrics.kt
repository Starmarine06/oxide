package com.auramusic.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.auramusic.app.LocalPlayerConnection
import com.auramusic.app.R
import com.auramusic.app.constants.LyricsClickKey
import com.auramusic.app.constants.PlayerBackgroundStyle
import com.auramusic.app.constants.PlayerBackgroundStyleKey
import com.auramusic.app.db.entities.LyricsEntity
import com.auramusic.app.lyrics.LyricsUtils.parseLyrics
import com.auramusic.app.utils.rememberEnumPreference
import com.auramusic.app.utils.rememberPreference
import kotlinx.coroutines.delay

/** How long after a swipe the list waits before it follows the song again. */
private const val LEFT_ALONE_MS = 3_000L

/**
 * Plain lyrics: lines to the left, the one being sung bright and the rest dim.
 * Tap a line to jump to it.
 */
@Composable
fun SimpleLyrics(
    sliderPositionProvider: () -> Long?,
    modifier: Modifier = Modifier,
    showLyrics: Boolean,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val entity by playerConnection.currentLyrics.collectAsStateWithLifecycle(initialValue = null)
    val song by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val tapToSeek by rememberPreference(LyricsClickKey, true)
    val background by rememberEnumPreference(PlayerBackgroundStyleKey, PlayerBackgroundStyle.DEFAULT)
    val bright = if (background == PlayerBackgroundStyle.DEFAULT) MaterialTheme.colorScheme.onBackground else Color.White
    val offset = song?.song?.lyricsOffset ?: 0

    val text = entity?.lyrics?.trim()
    val synced = text?.startsWith("[") == true
    val lines = remember(text) {
        when {
            text == null || text == LyricsEntity.LYRICS_NOT_FOUND -> emptyList()
            synced -> parseLyrics(text).map { it.time to it.text }
            else -> text.lines().map { -1L to it }
        }
    }

    var position by remember { mutableLongStateOf(0L) }
    val slider by rememberUpdatedState(sliderPositionProvider)
    LaunchedEffect(showLyrics, synced) {
        while (showLyrics && synced) {
            position = slider() ?: playerConnection.player.currentPosition
            delay(200)
        }
    }
    val current = if (synced) lines.indexOfLast { it.first <= position + offset } else -1

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            text == null -> CircularProgressIndicator(color = bright)
            lines.isEmpty() -> Text(stringResource(R.string.lyrics_not_found), fontSize = 16.sp, color = bright.copy(alpha = 0.5f))
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                // Keeps the current line a third of the way down.
                val lead = with(LocalDensity.current) { (maxHeight / 3).roundToPx() }
                // A new song starts from its first line.
                val list = remember(lines) { LazyListState() }
                val dragged by list.interactionSource.collectIsDraggedAsState()
                var leftAlone by remember { mutableStateOf(false) }
                LaunchedEffect(dragged) {
                    if (dragged) {
                        leftAlone = true
                    } else if (leftAlone) {
                        delay(LEFT_ALONE_MS)
                        leftAlone = false
                    }
                }
                LaunchedEffect(current, leftAlone, lines) {
                    if (!leftAlone && current >= 0) list.animateScrollToItem(current, -lead)
                }

                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(top = maxHeight / 8, bottom = maxHeight / 2),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(lines) { index, (time, line) ->
                        val color by animateColorAsState(
                            targetValue = when {
                                !synced || index == current -> bright
                                index < current -> bright.copy(alpha = 0.55f)
                                else -> bright.copy(alpha = 0.3f)
                            },
                            label = "lyricColor",
                        )
                        Text(
                            text = line.ifBlank { if (synced) "♪" else "" },
                            color = color,
                            fontSize = if (synced) 21.sp else 17.sp,
                            lineHeight = if (synced) 27.sp else 24.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Start,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    enabled = tapToSeek && time >= 0,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { playerConnection.seekTo((time - offset).coerceAtLeast(0)) }
                                .padding(horizontal = 24.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
