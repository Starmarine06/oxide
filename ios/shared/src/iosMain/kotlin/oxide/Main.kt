package oxide

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.MainScope
import platform.UIKit.UIViewController

fun mainViewController(audio: AudioPlayer): UIViewController {
    val youtube = YouTube()
    val playback = Playback(youtube, audio, MainScope())
    return ComposeUIViewController { App(youtube, playback) }
}
