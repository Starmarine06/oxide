package com.auramusic.app.offline

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import com.auramusic.app.LocalDatabase
import com.auramusic.app.LocalDownloadUtil

/**
 * Sits on a playlist's cover while its songs are coming down. It turns red if
 * it stops with some missing. [playlist] is the saved id or the YouTube one.
 */
@Composable
fun PlaylistDownloadBar(playlist: String, modifier: Modifier = Modifier) {
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val songs by remember(playlist) { database.playlistSongIds(playlist) }.collectAsState(initial = emptyList())
    val downloads by downloadUtil.downloads.collectAsState()

    val states = songs.map { downloads[it]?.state }
    val done = states.count { it == Download.STATE_COMPLETED }
    val running = states.any {
        it == Download.STATE_QUEUED || it == Download.STATE_DOWNLOADING || it == Download.STATE_RESTARTING
    }
    val failed = !running && states.any { it == Download.STATE_FAILED }
    val progress by animateFloatAsState(if (songs.isEmpty()) 0f else done.toFloat() / songs.size, label = "playlistDownload")

    AnimatedVisibility(visible = running || failed, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        LinearProgressIndicator(
            progress = { progress },
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trackColor = Color.Black.copy(alpha = 0.55f),
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .height(5.dp)
                .clip(CircleShape),
        )
    }
}
