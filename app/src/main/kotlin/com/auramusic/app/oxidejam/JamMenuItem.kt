package com.auramusic.app.oxidejam

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.auramusic.app.R
import com.auramusic.app.ui.component.Material3MenuItemData

/** "Add to Jam" for a song menu; null when there is no Jam to add to. */
@Composable
fun jamMenuItem(id: String, title: String, onDismiss: () -> Unit): Material3MenuItemData? {
    val jam by JamController.state.collectAsState()
    // Songs from the phone's own files can't be shared.
    if (!jam.active || id.length != 11 || (!jam.host && !jam.guestsAdd)) return null
    return Material3MenuItemData(
        title = { Text(text = stringResource(R.string.jam_add)) },
        description = { Text(text = stringResource(R.string.jam_add_desc)) },
        icon = { Icon(painter = painterResource(R.drawable.group), contentDescription = null) },
        onClick = {
            JamController.add(id, title)
            onDismiss()
        },
    )
}
