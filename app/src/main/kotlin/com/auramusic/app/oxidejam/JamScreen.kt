package com.auramusic.app.oxidejam

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.navigation.NavController
import com.auramusic.app.LocalPlayerAwareWindowInsets
import com.auramusic.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamScreen(navController: NavController) {
    val jam by JamController.state.collectAsState()
    val pending by JamController.pendingJoin.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        TopAppBar(
            title = { Text(stringResource(R.string.jam_title)) },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Rows arriving and leaving slide instead of jumping.
                .animateContentSize()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                !JamController.available -> Text(stringResource(R.string.jam_unavailable))
                !jam.active -> Lobby()
                else -> Room(jam)
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    // A link can come from anyone, so opening one only asks.
    pending?.let { link -> ConfirmJoin(link) }
}

@Composable
private fun ConfirmJoin(link: String) {
    val relay = android.net.Uri.parse(link).getQueryParameter("relay")
    val jam by JamController.state.collectAsState()
    val asks = if (relay == null) stringResource(R.string.jam_confirm_text)
    else stringResource(R.string.jam_confirm_relay, relay)
    // Joining another Jam ends the one in progress, so say that first.
    val leaves = when {
        !jam.active -> null
        jam.host -> stringResource(R.string.jam_confirm_ends_yours)
        else -> stringResource(R.string.jam_confirm_leaves)
    }
    AlertDialog(
        onDismissRequest = { JamController.pendingJoin.value = null },
        title = { Text(stringResource(R.string.jam_confirm_title)) },
        text = { Text(listOfNotNull(asks, leaves).joinToString("\n\n")) },
        confirmButton = {
            TextButton(onClick = {
                JamController.pendingJoin.value = null
                JamController.join(link)
            }) { Text(stringResource(R.string.jam_join)) }
        },
        dismissButton = {
            TextButton(onClick = { JamController.pendingJoin.value = null }) { Text(stringResource(R.string.jam_cancel)) }
        },
    )
}


/** A rounded panel, the same shape the home screen's cards use. */
@Composable
private fun JamCard(
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(tint)
            .padding(18.dp),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun Lobby() {
    var code by rememberSaveable { mutableStateOf("") }
    JamCard(tint = MaterialTheme.colorScheme.primaryContainer) {
        Icon(
            painterResource(R.drawable.group),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(36.dp),
        )
        Text(
            stringResource(R.string.jam_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Button(onClick = { JamController.host() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.jam_start))
        }
    }
    JamCard {
        CardTitle(stringResource(R.string.jam_join))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text(stringResource(R.string.jam_code_label)) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        FilledTonalButton(
            onClick = { JamController.join(code.trim()) },
            enabled = code.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.jam_join))
        }
    }
    JamCard { PairedComputer() }
}

@Composable
private fun Room(jam: JamState) {
    val context = LocalContext.current
    val copied = stringResource(R.string.jam_copied)

    JamCard(tint = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            if (jam.host) stringResource(R.string.jam_you_host) else stringResource(R.string.jam_you_guest, jam.name),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (jam.connecting) Text(stringResource(R.string.jam_connecting), color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
        Text(
            jam.code,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Jam code", jam.code))
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.jam_copy_code)) }
            FilledTonalButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.jam_invite_text, webInvite(jam.link), jam.code))
                context.startActivity(Intent.createChooser(send, null))
            }) { Text(stringResource(R.string.jam_share)) }
        }
        if (jam.link.isNotEmpty()) {
            var showCode by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { showCode = !showCode }) {
                Text(stringResource(if (showCode) R.string.jam_hide_qr else R.string.jam_show_qr))
            }
            // The app link itself: any camera can open it with Oxide installed.
            AnimatedVisibility(visible = showCode) { QrCode(jam.link) }
        }
    }

    if (jam.members.isNotEmpty()) {
        JamCard {
            CardTitle(stringResource(R.string.jam_people))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                jam.members.forEach { name ->
                    Text(
                        name,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    if (jam.queue.isNotEmpty()) {
        JamCard {
            CardTitle(stringResource(R.string.jam_queue))
            jam.queue.forEachIndexed { index, track -> QueueRow(jam, index, track) }
        }
    }

    if (jam.host) {
        JamCard {
            Toggle(stringResource(R.string.jam_everyone_controls), jam.everyoneControls) {
                JamController.setRules(it, jam.guestsAdd)
            }
            Toggle(stringResource(R.string.jam_guests_add), jam.guestsAdd) {
                JamController.setRules(jam.everyoneControls, it)
            }
        }
    }

    OutlinedButton(
        onClick = { JamController.leave() },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.jam_leave))
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { change(!on) },
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = change)
    }
}

@Composable
private fun QueueRow(jam: JamState, index: Int, track: JamTrack) {
    val song = JamController.details(track.id)?.mediaMetadata
    val artist = song?.artist?.toString()?.takeIf { it.isNotBlank() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            // The host taps a song to play it now.
            .clickable(enabled = jam.host) { JamController.playQueued(index) }
            .padding(vertical = 4.dp),
    ) {
        AsyncImage(
            model = song?.artworkUri ?: "https://i.ytimg.com/vi/${track.id}/mqdefault.jpg",
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title.ifBlank { song?.title?.toString() ?: track.id },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(artist, stringResource(R.string.jam_added_by, track.by)).joinToString(" \u2022 "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (jam.host) {
            if (index > 0) {
                IconButton(onClick = { JamController.toFront(index) }) {
                    Icon(painterResource(R.drawable.playlist_play), contentDescription = stringResource(R.string.jam_play_next))
                }
            }
            IconButton(onClick = { JamController.remove(index) }) {
                Icon(painterResource(R.drawable.close), contentDescription = stringResource(R.string.jam_remove))
            }
        }
    }
}
