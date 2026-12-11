package oxide

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.MainScope
import platform.UIKit.UIViewController

fun mainViewController(audio: AudioPlayer, device: Device): UIViewController {
    val youtube = YouTube(region = device.region())
    val library = Library(device)
    val playback = Playback(youtube, audio, device, library, MainScope())
    val app = Oxide(youtube, playback, library, Lyrics())
    return ComposeUIViewController { App(app) }
}
