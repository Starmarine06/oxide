package oxide

import androidx.compose.ui.window.ComposeUIViewController
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.MainScope
import platform.UIKit.UIViewController

fun mainViewController(audio: AudioPlayer, device: Device): UIViewController {
    // Cookies are sent by hand, so the system's own store must stay out of the way.
    val http = HttpClient(Darwin) {
        engine {
            configureSession {
                HTTPShouldSetCookies = false
                HTTPCookieStorage = null
            }
        }
    }
    val youtube = YouTube(http, device.region())
    val library = Library(device)
    val scope = MainScope()
    val playback = Playback(youtube, audio, device, library, scope)
    val app = Oxide(youtube, playback, library, Lyrics(), Account(youtube, device, library, scope))
    return ComposeUIViewController { App(app) }
}
