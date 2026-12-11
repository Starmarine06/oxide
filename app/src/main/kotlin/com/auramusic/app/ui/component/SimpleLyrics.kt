package com.auramusic.app.ui.component

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.alpha
import com.auramusic.app.lyrics.LyricsEntry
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

private class Word(val text: String, val start: Long, val end: Long)

/** The words of a line with their times: real ones if the lyrics have them, else spread over the line. */
private fun wordsOf(entry: LyricsEntry, lineEnd: Long): List<Word> {
    entry.words?.takeIf { it.isNotEmpty() }?.let { w ->
        return w.map { Word(it.text, (it.startTime * 1000).toLong(), (it.endTime * 1000).toLong()) }
    }
    val parts = entry.text.split(' ').filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList()
    val span = (lineEnd - entry.time).coerceIn(600L, 8_000L)
    val weights = parts.map { it.length + 1 }
    val total = weights.sum().toFloat()
    var at = entry.time.toFloat()
    return parts.mapIndexed { i, p ->
        val d = span * weights[i] / total
        Word(p, at.toLong(), (at + d).toLong()).also { at += d }
    }
}

/**
 * Lyrics, centred. The line being sung is larger and fills in word by word, the lines around it
 * are smaller and fade with distance, and the list drifts along while the line is sung.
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
    val lines: List<LyricsEntry> = remember(text) {
        when {
            text == null || text == LyricsEntity.LYRICS_NOT_FOUND -> emptyList()
            synced -> parseLyrics(text)
            else -> text.lines().map { LyricsEntry(-1L, it) }
        }
    }

    var position by remember { mutableLongStateOf(0L) }
    val slider by rememberUpdatedState(sliderPositionProvider)
    LaunchedEffect(showLyrics, synced) {
        while (showLyrics && synced) {
            position = slider() ?: playerConnection.player.currentPosition
            delay(40)
        }
    }
    val now = position + offset
    val current = if (synced) lines.indexOfLast { it.time <= now } else -1

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            text == null -> CircularProgressIndicator(color = bright)
            lines.isEmpty() -> Text(stringResource(R.string.lyrics_not_found), fontSize = 16.sp, color = bright.copy(alpha = 0.5f))
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                // Keeps the current line a bit above the middle.
                val lead = with(LocalDensity.current) { (maxHeight * 0.38f).roundToPx() }
                val drift = with(LocalDensity.current) { 36.dp.roundToPx() }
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
                // How far through the current line we are, in twentieths, so the scroll moves a
                // little at a time as the words are sung.
                val current0 = lines.getOrNull(current)
                val lineEnd = lines.getOrNull(current + 1)?.time ?: ((current0?.time ?: 0L) + 4_000L)
                val step = if (current0 == null) 0 else
                    (((now - current0.time).toFloat() / (lineEnd - current0.time).coerceAtLeast(1L)).coerceIn(0f, 1f) * 20).toInt()
                LaunchedEffect(current, step, leftAlone, lines) {
                    if (!leftAlone && current >= 0) {
                        list.animateScrollToItem(current, -lead + drift * step / 20)
                    }
                }

                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(top = maxHeight / 6, bottom = maxHeight / 2),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(lines) { index, entry ->
                        val active = !synced || index == current
                        val distance = if (synced) kotlin.math.abs(index - current) else 0
                        val scale by animateFloatAsState(
                            targetValue = if (active) 1f else 0.72f,
                            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
                            label = "lyricScale",
                        )
                        val fade by animateFloatAsState(
                            targetValue = when {
                                active -> 1f
                                distance == 1 -> 0.5f
                                distance == 2 -> 0.35f
                                else -> 0.22f
                            },
                            animationSpec = tween(400),
                            label = "lyricFade",
                        )
                        val words = remember(entry, lineEnd) { if (active && synced) wordsOf(entry, lines.getOrNull(index + 1)?.time ?: (entry.time + 4_000L)) else emptyList() }
                        val shown: AnnotatedString = if (active && synced && words.isNotEmpty()) {
                            buildAnnotatedString {
                                words.forEachIndexed { i, w ->
                                    val fill = ((now - w.start).toFloat() / (w.end - w.start).coerceAtLeast(1L)).coerceIn(0f, 1f)
                                    withStyle(SpanStyle(color = lerp(bright.copy(alpha = 0.38f), bright, fill))) { append(w.text) }
                                    if (i < words.lastIndex) append(" ")
                                }
                            }
                        } else {
                            AnnotatedString(entry.text.ifBlank { if (synced) "♪" else "" })
                        }
                        Text(
                            text = shown,
                            color = bright,
                            fontSize = if (synced) 30.sp else 18.sp,
                            lineHeight = if (synced) 38.sp else 25.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = fade
                                }
                                .clickable(
                                    enabled = tapToSeek && entry.time >= 0,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { playerConnection.seekTo((entry.time - offset).coerceAtLeast(0)) }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
