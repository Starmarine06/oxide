/**
 * AuraMusic Project (C) 2026
 * Licensed under GPL-3.0. See LICENSE file for details.
 */

package com.auramusic.app.ui.screens.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.auramusic.app.LocalPlayerAwareWindowInsets
import com.auramusic.app.R
import com.auramusic.app.constants.DarkModeKey
import com.auramusic.app.constants.DynamicThemeKey
import com.auramusic.app.constants.PureBlackKey
import com.auramusic.app.constants.PureBlackMiniPlayerKey
import com.auramusic.app.constants.SelectedThemeColorKey
import com.auramusic.app.ui.theme.DefaultThemeColor
import com.auramusic.app.utils.rememberEnumPreference
import com.auramusic.app.utils.rememberPreference

/** Where the app takes its colours from. */
private enum class ColorSource { WALLPAPER, ARTWORK, CUSTOM }

private val Swatches = listOf(
    0xFFEC5464, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1, 0xFF3949AB, 0xFF1E88E5, 0xFF00ACC1,
    0xFF00897B, 0xFF43A047, 0xFFC0CA33, 0xFFFFB300, 0xFFFB8C00, 0xFFF4511E, 0xFF757575,
).map { Color(it) }

private val Rainbow = List(7) { Color.hsv((it * 60f) % 360f, 0.75f, 0.9f) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeScreen(navController: NavController) {
    val (darkMode, onDarkModeChange) = rememberEnumPreference(DarkModeKey, DarkMode.AUTO)
    val (pureBlack, onPureBlackChange) = rememberPreference(PureBlackKey, false)
    val (_, onPureBlackMiniPlayerChange) = rememberPreference(PureBlackMiniPlayerKey, false)
    val (colorInt, onColorChange) = rememberPreference(SelectedThemeColorKey, DefaultThemeColor.toArgb())
    val (fromArtwork, onFromArtworkChange) = rememberPreference(DynamicThemeKey, true)

    // The default colour stands for "no colour of my own", which means the wallpaper's.
    val color = Color(colorInt)
    val source = when {
        fromArtwork -> ColorSource.ARTWORK
        color == DefaultThemeColor -> ColorSource.WALLPAPER
        else -> ColorSource.CUSTOM
    }

    fun choose(next: ColorSource) {
        onFromArtworkChange(next == ColorSource.ARTWORK)
        onColorChange(
            when {
                next != ColorSource.CUSTOM -> DefaultThemeColor
                color == DefaultThemeColor -> Swatches[5]
                else -> color
            }.toArgb(),
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        TopAppBar(
            title = { Text(stringResource(R.string.theme)) },
            navigationIcon = {
                IconButton(onClick = { navController.navigateUp() }) {
                    Icon(painterResource(R.drawable.arrow_back), contentDescription = stringResource(R.string.cd_back))
                }
            },
        )
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Heading(R.string.theme_colour_source)
            SourceRow(
                title = R.string.theme_material_you,
                hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) R.string.theme_material_you_hint else R.string.theme_material_you_old,
                selected = source == ColorSource.WALLPAPER,
                onClick = { choose(ColorSource.WALLPAPER) },
            )
            SourceRow(R.string.theme_song_art, R.string.theme_song_art_hint, source == ColorSource.ARTWORK) {
                choose(ColorSource.ARTWORK)
            }
            SourceRow(R.string.theme_custom, R.string.theme_custom_hint, source == ColorSource.CUSTOM) {
                choose(ColorSource.CUSTOM)
            }

            AnimatedVisibility(source == ColorSource.CUSTOM) {
                Column(Modifier.padding(top = 12.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Swatches.forEachIndexed { index, swatch ->
                            val label = stringResource(R.string.theme_colour_number, index + 1)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .semantics { contentDescription = label }
                                    .clickable { onColorChange(swatch.toArgb()) },
                            ) {
                                if (swatch == color) {
                                    Icon(painterResource(R.drawable.check), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.theme_any_colour), style = MaterialTheme.typography.bodyMedium)
                    HueSlider(color, onColorChange)
                }
            }

            Heading(R.string.theme_light_dark)
            val modes = listOf(
                DarkMode.AUTO to R.string.theme_follow_system,
                DarkMode.OFF to R.string.theme_light,
                DarkMode.ON to R.string.theme_dark,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = darkMode == mode,
                        onClick = { onDarkModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }

            fun setPureBlack(on: Boolean) {
                onPureBlackChange(on)
                onPureBlackMiniPlayerChange(on)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { setPureBlack(!pureBlack) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.theme_pure_black), modifier = Modifier.weight(1f))
                Switch(checked = pureBlack, onCheckedChange = ::setPureBlack)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Heading(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SourceRow(title: Int, hint: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(start = 4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Any hue at all. The colour is saved when the finger lifts, so the app is not repainted mid-drag. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HueSlider(color: Color, onColorChange: (Int) -> Unit) {
    var hue by remember(color) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        mutableFloatStateOf(hsv[0])
    }
    Slider(
        value = hue,
        onValueChange = { hue = it },
        onValueChangeFinished = { onColorChange(Color.hsv(hue, 0.75f, 0.9f).toArgb()) },
        valueRange = 0f..359f,
        thumb = {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.hsv(hue, 0.75f, 0.9f))
                    .border(3.dp, Color.White, CircleShape),
            )
        },
        track = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(Rainbow)),
            )
        },
        colors = SliderDefaults.colors(),
    )
}
