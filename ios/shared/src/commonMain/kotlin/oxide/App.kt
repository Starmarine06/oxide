package oxide

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.materialkolor.rememberDynamicColorScheme

class Oxide(
    val youtube: YouTube,
    val playback: Playback,
    val library: Library,
    val lyrics: Lyrics,
    val account: Account,
    val device: Device,
    val together: Together,
)

/** A screen opened on top of a tab. */
sealed interface Route {
    data class Online(val browseId: String, val title: String = "") : Route
    data object Liked : Route
    data object History : Route
    data object Downloads : Route
    data object Jam : Route
    data object Devices : Route
    data class Mine(val playlistId: String) : Route
}

private enum class Tab(val label: String) { HOME("Home"), SEARCH("Search"), LIBRARY("Library"), SETTINGS("Settings") }

@Composable
fun App(app: Oxide) {
    val saved = app.library.data
    val scheme = rememberDynamicColorScheme(seedColor = Color(saved.themeColor), isDark = saved.darkTheme)
    MaterialTheme(
        colorScheme = if (saved.darkTheme && saved.pureBlack) {
            scheme.copy(background = Color.Black, surface = Color.Black)
        } else {
            scheme
        },
    ) {
        Surface(Modifier.fillMaxSize()) {
            var tab by remember { mutableStateOf(Tab.HOME) }
            var routes by remember { mutableStateOf(emptyList<Route>()) }
            var expanded by remember { mutableStateOf(false) }
            val open: (Route) -> Unit = { routes = routes + it }
            // Kept here so that switching tabs does not lose them.
            // Signing in or out changes what the home feed holds.
            val home = remember(app.account.signedIn) { HomeState() }
            val search = remember { SearchState() }

            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.weight(1f)) {
                    val route = routes.lastOrNull()
                    if (route != null) {
                        key(routes.size) { RouteScreen(app, route, open) { routes = routes.dropLast(1) } }
                    } else {
                        when (tab) {
                            Tab.HOME -> HomeScreen(app, home, open)
                            Tab.SEARCH -> SearchScreen(app, search, open)
                            Tab.LIBRARY -> LibraryScreen(app, open)
                            Tab.SETTINGS -> SettingsScreen(app)
                        }
                    }
                }
                TogetherBanner(app)
                MiniPlayer(app) { expanded = true }
                NavigationBar(windowInsets = WindowInsets(0)) {
                    Tab.entries.forEach { entry ->
                        NavigationBarItem(
                            selected = tab == entry,
                            onClick = {
                                tab = entry
                                routes = emptyList()
                            },
                            label = { Text(entry.label) },
                            icon = {
                                Icon(
                                    when (entry) {
                                        Tab.HOME -> Icons.Rounded.Home
                                        Tab.SEARCH -> Icons.Rounded.Search
                                        Tab.LIBRARY -> Icons.Rounded.LibraryMusic
                                        Tab.SETTINGS -> Icons.Rounded.Settings
                                    },
                                    entry.label,
                                )
                            },
                        )
                    }
                }
            }
            if (expanded) PlayerScreen(app) { expanded = false }
        }
    }
}
