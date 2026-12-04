package com.auramusic.app.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.auramusic.app.R

/** The "Update ready" card, shown whenever a newer version is on offer. */
@Composable
fun UpdatePrompt() {
    val state by AppUpdate.state.collectAsState()
    val release = state.release ?: return
    val context = LocalContext.current
    val progress = state.progress

    AlertDialog(
        onDismissRequest = AppUpdate::dismiss,
        title = { Text(stringResource(R.string.update_ready)) },
        text = {
            Column {
                Text(stringResource(R.string.update_version, release.versionName))
                if (progress != null) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                if (state.failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.update_failed))
                }
            }
        },
        confirmButton = {
            Button(onClick = { AppUpdate.install(context) }, enabled = progress == null) {
                Text(stringResource(R.string.update_now))
            }
        },
        dismissButton = {
            TextButton(onClick = AppUpdate::dismiss, enabled = progress == null) {
                Text(stringResource(R.string.update_later))
            }
        },
    )
}
