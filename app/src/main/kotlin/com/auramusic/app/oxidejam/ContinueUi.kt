package com.auramusic.app.oxidejam

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import coil3.compose.AsyncImage
import com.auramusic.app.LocalPlayerAwareWindowInsets
import com.auramusic.app.R

/** The "continue from your PC" card, and the question before pairing. */
@Composable
fun ContinuePrompts() {
    PairQuestion()
    SyncQuestion()
    OfferCard()
}

@Composable
private fun SyncQuestion() {
    if (!ContinueController.askSync.collectAsState().value) return
    AlertDialog(
        onDismissRequest = { ContinueController.askSync.value = false },
        title = { Text(stringResource(R.string.continue_sync_title)) },
        text = { Text(stringResource(R.string.continue_sync_text)) },
        confirmButton = {
            TextButton(onClick = { ContinueController.syncWithAccount() }) { Text(stringResource(R.string.continue_sync_yes)) }
        },
        dismissButton = {
            TextButton(onClick = { ContinueController.noSync() }) { Text(stringResource(R.string.continue_sync_no)) }
        },
    )
}

@Composable
private fun PairQuestion() {
    val context = LocalContext.current
    val link = ContinueController.pendingPair.collectAsState().value ?: return
    val close = { ContinueController.pendingPair.value = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.continue_pair_title)) },
        text = {
            val relay = link.substringAfter("?relay=", "")
            Column {
                Text(stringResource(R.string.continue_pair_text))
                // Someone else's relay would see this phone's address.
                if (relay.isNotEmpty()) {
                    Text(stringResource(R.string.continue_pair_relay, android.net.Uri.decode(relay)))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ContinueController.pair(context, link)
                close()
            }) { Text(stringResource(R.string.continue_pair_yes)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.jam_cancel)) } },
    )
}

@Composable
private fun OfferCard() {
    val offer = ContinueController.offer.collectAsState().value ?: return
    // Above the tabs and the mini player.
    val above = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    val offset = with(LocalDensity.current) { -(above + 8.dp).roundToPx() }
    Popup(alignment = Alignment.BottomCenter, offset = IntOffset(0, offset)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp,
            modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
            ) {
                AsyncImage(
                    model = "https://i.ytimg.com/vi/${offer.id}/default.jpg",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                )
                Column(Modifier.weight(1f)) {
                    val seconds = offer.seconds.toInt()
                    Text(
                        stringResource(R.string.continue_from, offer.from, "%d:%02d".format(seconds / 60, seconds % 60)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        offer.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(onClick = { ContinueController.take() }) { Text(stringResource(R.string.continue_here)) }
                IconButton(onClick = { ContinueController.dismiss() }) {
                    Icon(painterResource(R.drawable.close), stringResource(R.string.jam_cancel))
                }
            }
        }
    }
}

/** In the devices sheet: this phone and the others, to move the music between. */
@Composable
fun YourDevices(done: () -> Unit) {
    val paired by ContinueController.paired.collectAsState()
    val devices by ContinueController.devices.collectAsState()
    val offer by ContinueController.offer.collectAsState()
    Text(stringResource(R.string.continue_devices), style = MaterialTheme.typography.titleLarge)
    if (!paired) {
        TextButton(onClick = {
            ContinueController.syncWithAccount()
            done()
        }) { Text(stringResource(R.string.continue_sync_account)) }
        return
    }
    DeviceRow(
        name = stringResource(R.string.continue_this_phone),
        note = offer?.let { stringResource(R.string.continue_play_here) }.orEmpty(),
        enabled = offer != null,
    ) {
        ContinueController.take()
        done()
    }
    // Not heard from lately: still listed, and whichever answers takes it.
    devices.ifEmpty { listOf(OtherDevice("", "PC")) }.forEach { device ->
        DeviceRow(device.name, stringResource(R.string.continue_play_there), enabled = true) {
            ContinueController.sendTo(device.id)
            done()
        }
    }
}

@Composable
private fun DeviceRow(name: String, note: String, enabled: Boolean, pick: () -> Unit) {
    Surface(
        onClick = pick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            Text(name, fontWeight = FontWeight.SemiBold)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** On the Jam screen: whether a computer is paired, and how to undo it. */
@Composable
fun PairedComputer() {
    val context = LocalContext.current
    val paired by ContinueController.paired.collectAsState()
    if (paired) {
        TextButton(onClick = { ContinueController.unpair(context) }) { Text(stringResource(R.string.continue_unpair)) }
    } else {
        TextButton(onClick = { ContinueController.syncWithAccount() }) { Text(stringResource(R.string.continue_sync_account)) }
        Text(
            stringResource(R.string.continue_how),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
