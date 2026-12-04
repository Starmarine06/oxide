package com.auramusic.app.lockscreen

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.auramusic.app.R

/** Opens the lock screen player right away and keeps the screen on while it is up. */
@Composable
fun StayAwakeButton(tint: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    IconButton(
        onClick = { context.startActivity(LockScreenPlayerActivity.intent(context, manual = true)) },
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.stay_awake),
            contentDescription = stringResource(R.string.stay_awake_player),
            tint = tint,
        )
    }
}
