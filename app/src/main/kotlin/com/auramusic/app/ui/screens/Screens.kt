/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.screens

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.auramusic.app.R

@Immutable
sealed class Screens(
    @StringRes val titleId: Int,
    @DrawableRes val iconIdInactive: Int,
    @DrawableRes val iconIdActive: Int,
    val route: String,
) {
    object Home : Screens(
        titleId = R.string.home,
        iconIdInactive = R.drawable.home_outlined,
        iconIdActive = R.drawable.home_filled,
        route = "home"
    )

    object Videos : Screens(
        titleId = R.string.videos,
        iconIdInactive = R.drawable.slow_motion_video,
        iconIdActive = R.drawable.slow_motion_video,
        route = "videos"
    )

    object Jam : Screens(
        titleId = R.string.jam_title,
        iconIdInactive = R.drawable.group_outlined,
        iconIdActive = R.drawable.group,
        route = "oxide_jam"
    )

    object Offline : Screens(
        titleId = R.string.offline_title,
        iconIdInactive = R.drawable.offline,
        iconIdActive = R.drawable.offline,
        route = "offline"
    )

    object Library : Screens(
        titleId = R.string.filter_library,
        iconIdInactive = R.drawable.library_music_outlined,
        iconIdActive = R.drawable.library_music_filled,
        route = "library"
    )

    companion object {
        val MainScreens = listOf(Home, Jam, Offline, Library)
    }
}