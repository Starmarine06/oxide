package oxide

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.MainScope

fun makeCore(audio: AudioPlayer, device: Device, jam: JamBridge): Core {
    // Cookies are sent by hand, so the system's own store must stay out of the way.
    val http = HttpClient(Darwin) {
        engine {
            configureSession {
                HTTPShouldSetCookies = false
                HTTPCookieStorage = null
            }
        }
    }
    return Core(YouTube(http, device.region()), audio, device, jam, MainScope())
}
