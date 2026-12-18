package oxide

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Implemented in Swift on top of AVPlayer. */
interface AudioPlayer {
    var listener: AudioListener?

    /** [duration] is in seconds, 0 when unknown. */
    fun load(url: String, userAgent: String, title: String, artist: String, artwork: String?, duration: Double)
    fun play()
    fun pause()
    fun stop()
    fun seek(seconds: Double)
    /** Shows the picture of what is loaded, full screen. */
    fun showVideo()
}

interface AudioListener {
    fun onProgress(position: Double, duration: Double, playing: Boolean)
    fun onEnded()
    fun onNext()
    fun onPrevious()
    fun onError(message: String)
    /** The phone paused the music itself. */
    fun onInterrupted()
}

internal enum class Repeat { OFF, ALL, ONE }

/** The queue and what the screens show about it. Use from the main thread. */
class Playback internal constructor(
    private val youtube: YouTube,
    private val audio: AudioPlayer,
    private val device: Device,
    private val library: Library,
    private val scope: CoroutineScope,
) : AudioListener {
    var queue by observed(library.data.queue)
        private set
    var index by observed(library.data.index)
        private set
    /** Not announced: the screens read it on a timer. */
    var position = 0.0
        private set
    var duration = 0.0
        private set
    var playing by observed(false)
        private set
    var loading by observed(false)
        private set
    var message by observed<String?>(null)
        private set
    private var repeatMode by observed(Repeat.OFF)
    val repeating: Boolean get() = repeatMode != Repeat.OFF
    val repeatingOne: Boolean get() = repeatMode == Repeat.ONE
    var sleepMinutes by observed(0)
        private set
    var downloading by observed(emptySet<String>())
        private set

    /** The listener chose offline mode: only downloaded songs are played. */
    var offlineMode = false

    private var failedLoad = false
    /** Automatic retries since the last thing that worked; the listener never has to ask. */
    private var retries = 0
    private var retryJob: Job? = null
    private var cacheJob: Job? = null
    private val caching = mutableSetOf<String>()
    private var lastPosition = -1.0
    private var stuckTicks = 0

    /** Playing, but the sound has not moved for a few seconds. */
    private val stuck: Boolean get() = stuckTicks >= 6

    /** Takes the song when this phone is a guest in a Jam. */
    internal var guestAdd: ((Song) -> Boolean)? = null

    /** True while this phone follows someone else's Jam queue. */
    internal var isGuest: () -> Boolean = { false }

    /** The current song followed the last one without anyone asking. */
    var advancedByItself = false
        private set

    /** A call or unplugged headphones stopped the music, not the listener. */
    var pausedByPhone = false
        private set

    val current: Song? get() = queue.getOrNull(index)

    /** False after a restart, until the restored song is loaded into the player. */
    var loaded = false
        private set
    private var loadJob: Job? = null
    private var radioJob: Job? = null
    private var sleepJob: Job? = null

    init {
        audio.listener = this
    }

    /** Plays [song] now; songs like it follow on their own. */
    fun start(song: Song) = playAll(listOf(song), 0)

    /** Keeps music coming: when the queue is nearly used up, adds songs like [song]. */
    private fun autoplay(song: Song) {
        if (isGuest() || radioJob?.isActive == true) return
        radioJob = scope.launch {
            if (offlineMode) {
                val heard = queue.map { it.id }.toSet()
                val own = (library.data.downloads + library.cachedSongs()).distinctBy { it.id }
                    .filter { it.id !in heard }.shuffled()
                if (own.isNotEmpty()) {
                    queue = queue + own
                    remember()
                }
                return@launch
            }
            for (tryNo in 1..2) {
                try {
                    val heard = queue.map { youtube.sameSong(it) }.toSet()
                    val more = youtube.radio(song.id).filter { youtube.sameSong(it) !in heard }
                    if (more.isNotEmpty()) {
                        queue = queue + more.filter { new -> queue.none { it.id == new.id } }
                        remember()
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    delay(1500)
                }
            }
        }
    }

    /** Plays a list such as an album or playlist. */
    fun playAll(songs: List<Song>, from: Int = 0) {
        if (songs.isEmpty()) return
        radioJob?.cancel()
        radioJob = null
        queue = songs
        select(from)
    }

    fun shuffleAll(songs: List<Song>) = playAll(songs.shuffled())

    fun cycleRepeat() {
        repeatMode = Repeat.entries[(repeatMode.ordinal + 1) % Repeat.entries.size]
    }

    val hasDownloads: Boolean get() = downloading.isNotEmpty()

    fun isCurrent(song: Song) = current?.id == song.id

    fun isDownloading(song: Song) = song.id in downloading

    /** Moves a queued song so that it ends up at [to]. */
    fun move(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val next = queue.toMutableList()
        next.add(to, next.removeAt(from))
        // The current song keeps playing wherever it lands.
        index = when {
            from == index -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        queue = next
        remember()
    }

    /** Shuffles what comes after the current song. */
    fun shuffleUpcoming() {
        queue = queue.take(index + 1) + queue.drop(index + 1).shuffled()
        remember()
    }

    fun playNext(song: Song) = insert(song, index + 1)

    fun addToQueue(song: Song) = insert(song, queue.size)

    /** Replaces everything after the current song. */
    fun replaceUpcoming(songs: List<Song>) {
        val next = queue.take(index + 1) + songs
        if (next.map { it.id } == queue.map { it.id }) return
        queue = next
        remember()
    }

    fun pause() = audio.pause()

    fun resume() {
        if (loaded) audio.play() else select(index)
    }

    private fun insert(song: Song, at: Int) {
        if (guestAdd?.invoke(song) == true) return
        if (queue.isEmpty()) return playAll(listOf(song))
        queue = queue.toMutableList().apply { add(at.coerceAtMost(size), song) }
        remember()
    }

    fun remove(target: Int) {
        if (target == index || target !in queue.indices) return
        queue = queue.filterIndexed { i, _ -> i != target }
        if (target < index) index--
        remember()
    }

    fun select(target: Int) {
        retries = 0
        open(target, 0.0)
    }

    /** Loads the current song again where it stopped. For when the connection came back. */
    fun refresh() {
        if (current == null) return
        open(index, position)
    }

    /** The connection is back: carries on from where a failed or stalled song stopped. */
    fun recover() {
        if (!loaded || current == null) return
        // What was learnt on the old connection is no good on the new one, and a load that
        // began on it may never finish.
        youtube.resetSession()
        retries = 0
        if (loading || failedLoad || stuck) refresh() else if (playing) audio.play()
    }

    /** After a failure, loads the song again a few times, a little later each time. */
    private fun retryLater() {
        if (offlineMode || current == null || retries >= MAX_RETRIES) return
        val wait = 1500L * (1 shl retries)
        retries++
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            if (failedLoad && !loading) {
                youtube.resetSession()
                refresh()
            }
        }
    }

    private fun open(target: Int, from: Double) {
        val song = queue.getOrNull(target) ?: return
        advancedByItself = false
        failedLoad = false
        retryJob?.cancel()
        stuckTicks = 0
        index = target
        position = from
        duration = song.duration
        loading = true
        loaded = true
        message = null
        remember()
        if (target >= queue.size - 2) autoplay(song)
        audio.stop()
        loadJob?.cancel()
        loadJob = scope.launch {
            attempt {
                val file = device.downloaded(song.id) ?: device.cached(song.id)
                if (file != null) {
                    // The queued copy may not know the length; the download record does.
                    val seconds = (library.data.downloads + library.data.cache).find { it.id == song.id }?.duration
                        ?: song.duration
                    audio.load(file, "", song.title, song.artist, song.artwork, seconds)
                    if (from > 0) audio.seek(from)
                    if (from == 0.0) library.played(song.copy(duration = seconds))
                } else {
                    val stream = youtube.stream(song.id)
                    val seconds = seconds(stream.url).takeIf { it > 0 } ?: song.duration
                    val known = song.copy(duration = seconds)
                    queue = queue.map { if (it.id == song.id) known else it }
                    audio.load(stream.url, stream.userAgent, song.title, song.artist, song.artwork, seconds)
                    if (from > 0) audio.seek(from)
                    if (from == 0.0) library.played(known)
                    keepInCache(known, stream)
                }
            }
            failedLoad = message != null
            loading = false
            if (failedLoad) retryLater()
        }
    }

    /** Switches the current song to its video, from the same point. */
    fun watch() {
        val song = current ?: return
        val from = position
        loading = true
        loaded = true
        message = null
        loadJob?.cancel()
        loadJob = scope.launch {
            attempt {
                val stream = youtube.video(song.id)
                audio.load(stream.url, stream.userAgent, song.title, song.artist, song.artwork, song.duration)
                audio.seek(from)
                audio.showVideo()
            }
            loading = false
        }
    }

    fun toggle() {
        when {
            !loaded -> select(index)
            failedLoad || stuck -> refresh()
            playing -> audio.pause()
            else -> audio.play()
        }
    }

    fun seek(seconds: Double) {
        position = seconds
        audio.seek(seconds)
    }

    fun sleep(minutes: Int) {
        sleepJob?.cancel()
        sleepMinutes = minutes
        if (minutes > 0) {
            sleepJob = scope.launch {
                delay(minutes * 60_000L)
                audio.pause()
                sleepMinutes = 0
            }
        }
    }

    fun download(song: Song) = downloadAll(listOf(song))

    private val waiting = ArrayDeque<Song>()
    private var downloadJob: Job? = null

    /** Saves songs one after another, skipping those already here or on the way. */
    fun downloadAll(songs: List<Song>) {
        // YouTube refuses the audio to signed-out requests, so a download could only fail.
        if (youtube.cookie == null) {
            message = "Sign in to download"
            return
        }
        val wanted = songs.distinctBy { it.id }.filter { it.id !in downloading && device.downloaded(it.id) == null }
        if (wanted.isEmpty()) return
        downloading = downloading + wanted.map { it.id }
        waiting.addAll(wanted)
        if (downloadJob?.isActive != true) {
            downloadJob = scope.launch { while (waiting.isNotEmpty()) fetch(waiting.removeFirst()) }
        }
    }

    /** Drops the songs still waiting. The one being saved finishes. */
    fun cancelDownloads(songs: List<Song>) {
        val ids = songs.map { it.id }.toSet()
        val dropped = waiting.filter { it.id in ids }.map { it.id }.toSet()
        waiting.removeAll { it.id in dropped }
        downloading = downloading - dropped
    }

    private suspend fun fetch(song: Song) {
        try {
            val stream = youtube.stream(song.id)
            val known = song.copy(duration = seconds(stream.url).takeIf { it > 0 } ?: song.duration)
            val done = CompletableDeferred<String?>()
            device.download(song.id, stream.url, stream.userAgent, object : DownloadCallback {
                override fun finished(error: String?) {
                    done.complete(error)
                }
            })
            val error = done.await()
            if (error != null) {
                message = error
            } else {
                library.update { copy(downloads = listOf(known) + downloads.filter { it.id != song.id }) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "Download failed"
        }
        downloading = downloading - song.id
    }

    fun deleteDownload(song: Song) {
        device.deleteDownload(song.id)
        library.update { copy(downloads = downloads.filter { it.id != song.id }) }
    }

    override fun onNext() {
        nextIndex()?.let { select(it) }
    }

    /** The song after this one; offline, the next one that is on the phone. */
    private fun nextIndex(): Int? {
        val usable = { i: Int ->
            !offlineMode || device.downloaded(queue[i].id) != null || device.cached(queue[i].id) != null
        }
        (index + 1 until queue.size).firstOrNull(usable)?.let { return it }
        return if (repeatMode == Repeat.ALL) queue.indices.firstOrNull(usable) else null
    }

    /** Restarts the song unless it has only just begun. */
    override fun onPrevious() {
        if (position > 3 || index == 0) seek(0.0) else select(index - 1)
    }

    override fun onEnded() {
        if (repeatMode == Repeat.ONE) select(index) else onNext()
        advancedByItself = true
    }

    override fun onInterrupted() {
        pausedByPhone = true
    }

    override fun onProgress(position: Double, duration: Double, playing: Boolean) {
        this.playing = playing
        if (playing) pausedByPhone = false
        // While a song is loading the player is empty and has nothing to say about it.
        if (loading) return
        stuckTicks = if (playing && position == lastPosition) stuckTicks + 1 else 0
        if (playing && position > lastPosition && lastPosition >= 0) retries = 0
        // Sound that stopped moving is a stream that died; load it again by itself.
        if (stuckTicks == STUCK_RETRY_TICKS && !failedLoad) {
            failedLoad = true
            retryLater()
        }
        lastPosition = position
        this.position = position
        if (duration > 0) this.duration = duration
    }

    override fun onError(message: String) {
        failedLoad = true
        this.message = message
        retryLater()
    }

    /**
     * Saves the song being streamed, so it plays again with no connection. One at a time,
     * and never what is already on the phone; the oldest go when there are too many.
     */
    private fun keepInCache(song: Song, stream: Stream) {
        if (offlineMode || song.id in caching || device.downloaded(song.id) != null || device.cached(song.id) != null) return
        caching.add(song.id)
        val before = cacheJob
        cacheJob = scope.launch {
            before?.join()
            val done = CompletableDeferred<String?>()
            device.cache(song.id, stream.url, stream.userAgent, object : DownloadCallback {
                override fun finished(error: String?) {
                    done.complete(error)
                }
            })
            if (done.await() == null) {
                library.update { copy(cache = listOf(song) + cache.filter { it.id != song.id }) }
                library.data.cache.drop(CACHE_LIMIT).forEach { device.deleteCached(it.id) }
                library.update { copy(cache = cache.take(CACHE_LIMIT)) }
            }
            caching.remove(song.id)
        }
    }

    private companion object {
        const val MAX_RETRIES = 4
        const val STUCK_RETRY_TICKS = 12
        /** About 4 MB a song. */
        const val CACHE_LIMIT = 150
    }

    private fun remember() = library.update { copy(queue = this@Playback.queue, index = this@Playback.index) }

    /** Stream links state the song's length. */
    private fun seconds(url: String) =
        Regex("[?&]dur=([0-9.]+)").find(url)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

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
