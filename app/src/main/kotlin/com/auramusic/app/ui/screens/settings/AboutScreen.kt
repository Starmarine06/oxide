/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.auramusic.app.BuildConfig
import com.auramusic.app.LocalPlayerAwareWindowInsets
import com.auramusic.app.R
import com.auramusic.app.ui.component.IconButton
import com.auramusic.app.ui.component.Material3SettingsGroup
import com.auramusic.app.ui.component.Material3SettingsItem
import com.auramusic.app.ui.utils.backToMain

private const val WEBSITE = "https://github.com/Starmarine06/oxide"
private const val SOURCE = "https://github.com/Starmarine06/oxide/tree/android-app"
private const val ORIGINAL = "https://github.com/TeamAuraMusic/AuraMusic"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val uriHandler = LocalUriHandler.current

    @Composable
    fun link(icon: Int, title: Int, url: String, description: Int? = null) = Material3SettingsItem(
        icon = painterResource(icon),
        title = { Text(stringResource(title)) },
        description = description?.let { { Text(stringResource(it)) } },
        onClick = { uriHandler.openUri(url) },
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(104.dp).clip(CircleShape).background(Color.Black),
        ) {
            Image(painterResource(R.drawable.oxide_launcher_foreground), contentDescription = null, modifier = Modifier.size(104.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Material3SettingsGroup(
            items = listOf(
                link(R.drawable.link, R.string.about_website, WEBSITE),
                link(R.drawable.info, R.string.about_source, SOURCE),
                link(R.drawable.security, R.string.about_license, "https://github.com/Starmarine06/oxide/blob/android-app/LICENSE"),
            ),
        )
        Spacer(Modifier.height(24.dp))
        // The licence asks for this credit to stay.
        Text(
            stringResource(R.string.about_credit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
        Material3SettingsGroup(items = listOf(link(R.drawable.link, R.string.about_original, ORIGINAL)))
        Spacer(Modifier.height(24.dp))
    }

    TopAppBar(
        title = { Text(stringResource(R.string.about)) },
        navigationIcon = {
            IconButton(onClick = navController::navigateUp, onLongClick = navController::backToMain) {
                Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
            }
        },
    )
}
