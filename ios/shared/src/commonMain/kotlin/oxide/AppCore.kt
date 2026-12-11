package oxide

import kotlin.properties.Delegates
import kotlin.properties.ReadWriteProperty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Told whenever something the screens show has changed. */
interface ChangeListener {
    fun changed()
}

private var listener: ChangeListener? = null

/** A property whose changes the screens hear about. */
internal fun <T> observed(initial: T): ReadWriteProperty<Any?, T> =
    Delegates.observable(initial) { _, old, new -> if (old != new) listener?.changed() }

/** Everything behind the screens. Use from the main thread. */
class Core internal constructor(
    private val youtube: YouTube,
    audio: AudioPlayer,
    device: Device,
    jam: JamBridge,
    private val scope: CoroutineScope,
) {
    val library = Library(device)
    val playback = Playback(youtube, audio, device, library, scope)
    val account = Account(youtube, device, library, scope)
    val together = Together(jam, playback, youtube, library, account, scope)
    val search = Search(youtube, scope)

    private val lyricsSource = Lyrics()
    private var homeLoad: PageLoad? = null
    private var homeSignedIn = false

    fun listen(changes: ChangeListener) {
        listener = changes
    }

    /** The home feed, fetched again after signing in or out. */
    fun home(): PageLoad {
        homeLoad?.takeIf { homeSignedIn == account.signedIn }?.let { return it }
        homeSignedIn = account.signedIn
        return page(YouTube.HOME).also { homeLoad = it }
    }

    /** An album, playlist or artist. */
    fun page(browseId: String) = PageLoad(youtube, scope, browseId)

    fun lyrics(song: Song) = LyricsLoad(lyricsSource, scope, song)
}

class PageLoad internal constructor(
    private val youtube: YouTube,
    private val scope: CoroutineScope,
    private val browseId: String,
) {
    var page by observed<Page?>(null)
        private set
    var error by observed<String?>(null)
        private set
    private var job: Job? = null

    init {
        reload()
    }

    fun reload() {
        error = null
        job?.cancel()
        job = scope.launch {
            try {
                page = youtube.page(browseId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not load"
            }
        }
    }
}

class Search internal constructor(private val youtube: YouTube, private val scope: CoroutineScope) {
    var results by observed(emptyList<Item>())
        private set
    var status by observed<String?>(null)
        private set
    var busy by observed(false)
        private set
    private var job: Job? = null

    /** [filter] is 0 for songs, 1 albums, 2 artists, 3 playlists. */
    fun run(query: String, filter: Int) {
        job?.cancel()
        results = emptyList()
        status = null
        busy = query.isNotBlank()
        if (!busy) return
        job = scope.launch {
            try {
                results = youtube.search(query, Filter.entries[filter])
                if (results.isEmpty()) status = "No results"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Search failed"
            }
            busy = false
        }
    }
}

class LyricsLoad internal constructor(source: Lyrics, scope: CoroutineScope, song: Song) {
    /** Null while loading. */
    var lines by observed<List<Line>?>(null)
        private set

    init {
        scope.launch {
            lines = try {
                source.find(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}
