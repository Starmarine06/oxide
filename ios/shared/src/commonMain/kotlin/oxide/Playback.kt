package oxide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Implemented in Swift on top of AVPlayer. */
interface AudioPlayer {
    var listener: AudioListener?
    fun load(url: String, userAgent: String, title: String, artist: String, artwork: String?)
    fun play()
    fun pause()
    fun stop()
    fun seek(seconds: Double)
}

interface AudioListener {
    fun onProgress(position: Double, duration: Double, playing: Boolean)
    fun onEnded()
    fun onNext()
    fun onPrevious()
    fun onError(message: String)
}

/** The queue and what the screens show about it. Use from the main thread. */
class Playback(
    private val youtube: YouTube,
    private val audio: AudioPlayer,
    private val scope: CoroutineScope,
) : AudioListener {
    var queue by mutableStateOf(emptyList<Song>())
        private set
    var index by mutableStateOf(0)
        private set
    var position by mutableStateOf(0.0)
        private set
    var duration by mutableStateOf(0.0)
        private set
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val current: Song? get() = queue.getOrNull(index)

    private var loadJob: Job? = null
    private var radioJob: Job? = null

    init {
        audio.listener = this
    }

    /** Plays [song] now and queues songs like it. */
    fun start(song: Song) {
        queue = listOf(song)
        select(0)
        radioJob?.cancel()
        radioJob = scope.launch {
            attempt {
                val more = youtube.radio(song.id).filter { it.id != song.id }
                queue = listOf(song) + more
            }
        }
    }

    fun select(target: Int) {
        val song = queue.getOrNull(target) ?: return
        index = target
        position = 0.0
        duration = 0.0
        loading = true
        message = null
        audio.stop()
        loadJob?.cancel()
        loadJob = scope.launch {
            attempt {
                val stream = youtube.stream(song.id)
                audio.load(stream.url, stream.userAgent, song.title, song.artist, song.artwork)
            }
            loading = false
        }
    }

    fun toggle() {
        if (playing) audio.pause() else audio.play()
    }

    fun seek(seconds: Double) {
        position = seconds
        audio.seek(seconds)
    }

    override fun onNext() = select(index + 1)

    /** Restarts the song unless it has only just begun. */
    override fun onPrevious() {
        if (position > 3 || index == 0) seek(0.0) else select(index - 1)
    }

    override fun onEnded() = onNext()

    override fun onProgress(position: Double, duration: Double, playing: Boolean) {
        this.position = position
        this.duration = duration
        this.playing = playing
    }

    override fun onError(message: String) {
        this.message = message
    }

    private suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "Something went wrong"
        }
    }
}
