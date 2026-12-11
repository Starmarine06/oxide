package oxide

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
private fun Top(title: String, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Control(Icons.AutoMirrored.Rounded.ArrowBack, "Back", back)
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun LinkField(label: String, action: String, onLink: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(label) }, singleLine = true)
        Button({ appLink(text)?.let(onLink) }, enabled = appLink(text) != null) { Text(action) }
    }
}

@Composable
fun JamScreen(app: Oxide, back: () -> Unit) {
    val together = app.together
    val jam = together.jam
    LazyColumn(Modifier.fillMaxSize()) {
        item { Top("Oxide Jam", back) }
        if (!jam.active) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Listen together, in time, with people on Oxide for iPhone, Android or desktop.")
                    Button({ together.host() }) { Text("Start a Jam") }
                }
            }
            item { LinkField("Paste an invite link or code", "Join") { openedLink = it } }
        } else {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        when {
                            jam.connecting -> "Connecting"
                            jam.host -> "You are hosting"
                            else -> "You are listening along"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (jam.members.isNotEmpty()) Text(jam.members.joinToString())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ app.device.share(webInvite(jam.link)) }) { Text("Invite") }
                        FilledTonalButton({ together.leave() }) { Text(if (jam.host) "End Jam" else "Leave") }
                    }
                }
            }
            if (jam.host) {
                item {
                    Rule("Everyone can control playback", jam.everyoneControls) { together.setRules(it, jam.guestsAdd) }
                    Rule("Guests can add songs", jam.guestsAdd) { together.setRules(jam.everyoneControls, it) }
                }
            }
            item { Heading("Jam queue") }
            if (jam.queue.isEmpty()) item { Text("Add songs from any song's menu.", Modifier.padding(horizontal = 16.dp)) }
            itemsIndexed(jam.queue) { position, track ->
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Titles(track.title.ifEmpty { track.id }, track.by, Modifier.weight(1f))
                    if (jam.host) {
                        TextButton({ together.playQueued(position) }) { Text("Play") }
                        Control(Icons.Rounded.Close, "Remove") { together.remove(position) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Rule(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun DevicesScreen(app: Oxide, back: () -> Unit) {
    val together = app.together
    LazyColumn(Modifier.fillMaxSize()) {
        item { Top("Continue on other devices", back) }
        if (!together.paired) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Pair through your YouTube account, or paste the pairing link shown by Oxide on your computer.")
                    Button({ together.lookInAccount(asked = true) }) { Text("Sync through my account") }
                }
            }
            item { LinkField("Paste a pairing link", "Pair") { openedLink = it } }
        } else {
            item { Heading("Your devices") }
            if (together.devices.isEmpty()) item { Text("No other device seen yet.", Modifier.padding(horizontal = 16.dp)) }
            items(together.devices.size) { position ->
                val device = together.devices[position]
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(device.name, Modifier.weight(1f))
                    TextButton({ together.sendTo(device.id) }) { Text("Play there") }
                }
            }
            item {
                Row(Modifier.padding(8.dp)) {
                    TextButton({ together.take() }) { Text("Continue here") }
                    TextButton({ together.unpair() }) { Text("Unpair") }
                }
            }
        }
    }
}

/** Offers, messages and opened links, wherever the user is. */
@Composable
fun TogetherBanner(app: Oxide) {
    val together = app.together
    together.offer?.let { offer ->
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Titles(offer.title, "Playing on ${offer.from}", Modifier.weight(1f))
            TextButton({ together.take() }) { Text("Continue here") }
            Control(Icons.Rounded.Close, "Dismiss") { together.dismiss() }
        }
    }
    together.notice?.let { notice ->
        LaunchedEffect(notice) {
            delay(4000)
            together.notice = null
        }
        Surface(color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.fillMaxWidth()) {
            Text(notice, Modifier.padding(12.dp))
        }
    }
    openedLink?.let { link ->
        val pairing = link.startsWith("oxide://pair/")
        AlertDialog(
            onDismissRequest = { openedLink = null },
            title = { Text(if (pairing) "Pair with this device?" else "Join this Jam?") },
            text = {
                Text(
                    if (pairing) "The two can then pick up each other's music. Only accept your own devices."
                    else "Your player will follow the host.",
                )
            },
            confirmButton = {
                TextButton({
                    openedLink = null
                    if (pairing) together.pair(link) else together.join(link)
                }) { Text("Yes") }
            },
            dismissButton = { TextButton({ openedLink = null }) { Text("No") } },
        )
    }
}
