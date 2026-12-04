package com.auramusic.app.ui.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.auramusic.app.LocalDatabase
import com.auramusic.app.LocalPlayerConnection
import com.auramusic.app.R
import com.auramusic.app.db.entities.SpeedDialItem
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.models.MediaMetadata
import com.auramusic.innertube.models.Artist
import com.auramusic.innertube.models.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What holding a quick pick offers: pin it, or put it in the queue. */
@Composable
fun QuickPickMenu(song: MediaMetadata, onDismiss: () -> Unit) {
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val pinned by remember(song.id) { database.speedDialDao.isPinned(song.id) }.collectAsState(initial = false)

    Column {
        ListItem(
            headlineContent = { Text(song.title, maxLines = 1) },
            supportingContent = { Text(song.artists.joinToString { it.name }, maxLines = 1) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        Choice(R.drawable.ic_push_pin, if (pinned) R.string.quick_unpin else R.string.quick_pin) {
            val item = SongItem(
                id = song.id,
                title = song.title,
                artists = song.artists.map { Artist(name = it.name, id = it.id) },
                thumbnail = song.thumbnailUrl.orEmpty(),
                explicit = song.explicit,
            )
            // Outlives the menu, which closes right away.
            CoroutineScope(Dispatchers.IO).launch {
                if (pinned) database.speedDialDao.delete(song.id)
                else database.speedDialDao.insert(SpeedDialItem.fromYTItem(item))
            }
            onDismiss()
        }
        Choice(R.drawable.queue_music, R.string.quick_queue) {
            playerConnection?.addToQueue(song.toMediaItem())
            onDismiss()
        }
    }
}

@Composable
private fun Choice(icon: Int, label: Int, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        headlineContent = { Text(stringResource(label)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
