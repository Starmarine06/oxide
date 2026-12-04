package com.auramusic.app.oxidejam

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.auramusic.app.R
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.MusicService
import com.auramusic.app.playback.queues.YouTubeQueue
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.WatchEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import kotlin.concurrent.thread

data class JamTrack(val id: String, val title: String, val by: String)

data class JamState(
    val active: Boolean = false,
    val host: Boolean = false,
    val connecting: Boolean = false,
    val code: String = "",
    val link: String = "",
    val name: String = "",
    val members: List<String> = emptyList(),
    val queue: List<JamTrack> = emptyList(),
    val everyoneControls: Boolean = false,
    val guestsAdd: Boolean = true,
    /** For a guest: what the host is playing. */
    val hostSong: String? = null,
    /** The host's next songs, after the Jam queue. */
    val upcoming: List<String> = emptyList(),
)

/**
 * Connects the Rust Jam to the player. It belongs to the playback service, not
 * to a screen, so a Jam carries on with the phone locked. Everything that
 * touches the player runs on the main thread.
 */
object JamController {
    private const val TAG = "OxideJam"

    /** Each added song is a post, and the relay limits how many we may send. */
    private const val MOST_ADDED_AT_ONCE = 5

    /** How long a song may take to load before we stop waiting to seek it. */
    private const val LOAD_LIMIT_MS = 20_000L

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val _state = MutableStateFlow(JamState())
    val state: StateFlow<JamState> = _state.asStateFlow()

    /** A link someone opened, waiting for the user to say yes. */
    val pendingJoin = MutableStateFlow<String?>(null)

    /** One at a time, so requests arrive in the order they were made. */
    private val sending = Dispatchers.IO.limitedParallelism(1)
    private var service: MusicService? = null
    private var player: Player? = null
    private var watching: Job? = null
    private var listening = false

    /** A song we asked for, and where it should be once it has loaded. */
    private data class Target(val id: String, val seconds: Double, val paused: Boolean, val since: Long)

    private var target: Target? = null
    private var readySong: String? = null

    /** From a playback error until a song plays again. */
    private var failing = false

    /** The Jam songs we put after the current one in the host's queue. */
    private var mirrored: List<String> = emptyList()
    private var mirrorJob: Job? = null
    private var upNextJob: Job? = null
    private var sentUpNext: List<String> = emptyList()
    private val songs = mutableStateMapOf<String, MediaItem>()

    val available: Boolean get() = OxideJam.available

    val isGuest: Boolean get() = _state.value.let { it.active && !it.host }

    // ---- requests from the screens ---------------------------------------

    private fun send(op: String, fill: JSONObject.() -> Unit = {}) {
        if (!OxideJam.available) return
        val request = JSONObject().put("op", op).apply(fill).toString()
        // The Rust side may be busy posting, so never call it on the main thread.
        scope.launch(sending) { OxideJam.call(request) }
    }

    fun host() {
        sentUpNext = emptyList()
        mirrored = emptyList()
        report(seeked = false)
        send("host")
    }

    fun join(code: String) {
        report(seeked = false)
        send("join") { put("code", code) }
    }

    fun leave() = send("leave")

    fun add(id: String, title: String) = send("add") {
        put("v", id)
        put("title", title)
    }

    /**
     * For a guest, "Play next" and "Add to queue" mean the host's queue.
     * False when this phone isn't a guest, so the caller carries on as usual.
     */
    fun addAsGuest(items: List<MediaItem>): Boolean {
        if (!_state.value.let { it.active && !it.host }) return false
        val shareable = items.filter { it.mediaId.length == 11 }
        if (shareable.isEmpty()) {
            toast(R.string.jam_song_unavailable)
            return true
        }
        shareable.take(MOST_ADDED_AT_ONCE).forEach {
            add(it.mediaId, it.mediaMetadata.title?.toString().orEmpty())
        }
        return true
    }

    fun remove(index: Int) = send("remove") { put("index", index) }

    fun toFront(index: Int) = send("to_front") { put("index", index) }

    /** What we know about a queued song, once it has been looked up. */
    fun details(id: String): MediaItem? = songs[id]

    fun playQueued(index: Int) = send("play_queued") { put("index", index) }

    fun setRules(everyoneControls: Boolean, guestsAdd: Boolean) = send("rules") {
        put("control_all", everyoneControls)
        put("guests_add", guestsAdd)
    }

    // ---- the service -----------------------------------------------------

    fun attach(service: MusicService) {
        this.service = service
        watching?.cancel()
        // The service swaps players (crossfade), so follow whichever is live.
        watching = scope.launch {
            service.playerFlow.collect { live ->
                player?.removeListener(listener)
                player = live
                live?.addListener(listener)
                report(seeked = false)
            }
        }
        listen()
    }

    fun detach(service: MusicService) {
        if (this.service !== service) return
        leave()
        watching?.cancel()
        player?.removeListener(listener)
        player = null
        this.service = null
    }

    private fun listen() {
        if (listening || !OxideJam.available) return
        listening = true
        thread(name = "oxide-jam", isDaemon = true) {
            while (true) {
                val event = OxideJam.next(60_000) ?: continue
                scope.launch {
                    runCatching { handle(JSONObject(event)) }
                        .onFailure { Timber.tag(TAG).e(it, "bad event $event") }
                }
            }
        }
    }

    // ---- what the Jam asks of us -----------------------------------------

    private fun handle(event: JSONObject) {
        // "Continue here" shares the library and its events.
        if (event.getString("do").startsWith("pair_")) {
            ContinueController.handle(event)
            return
        }
        Timber.tag(TAG).d("%s", event)
        val player = player
        when (event.getString("do")) {
            "view" -> show(event)
            "toast" -> service?.let { Toast.makeText(it, event.getString("text"), Toast.LENGTH_SHORT).show() }
            "play" -> load(event.getString("v"), event.getDouble("t"), event.getBoolean("paused"))
            "pause" -> player?.pause()
            "resume" -> player?.let {
                if (it.playbackState == Player.STATE_IDLE) it.prepare()
                it.play()
            }
            "seek" -> player?.seekTo((event.getDouble("t") * 1000).toLong())
            // Skipping starts the next song, even if this one was paused.
            "next" -> player?.let {
                it.seekToNext()
                it.play()
            }
        }
    }

    private fun load(id: String, seconds: Double, paused: Boolean) {
        val service = service ?: return
        val loading = target
        val now = SystemClock.elapsedRealtime()
        target = Target(id, seconds, paused, now)
        val player = player
        // Often the song is already in the queue we copied from the host.
        val queued = player?.let { p ->
            (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == id }
        }
        if (player?.currentMediaItem?.mediaId == id) {
            settle()
        } else if (player != null && queued != null && player.playbackState != Player.STATE_IDLE) {
            player.seekTo(queued, (seconds * 1000).toLong())
            player.playWhenReady = !paused
            settle()
        } else if (loading?.id != id || now - loading.since > LOAD_LIMIT_MS) {
            service.playQueue(YouTubeQueue(WatchEndpoint(videoId = id)), playWhenReady = !paused)
        }
    }

    /** Once the wanted song is ready, put it where the host's is by now. */
    private fun settle() {
        val player = player ?: return
        val wanted = target ?: return
        if (SystemClock.elapsedRealtime() - wanted.since > LOAD_LIMIT_MS) {
            target = null
            return
        }
        if (player.currentMediaItem?.mediaId != wanted.id || player.playbackState != Player.STATE_READY) return
        target = null
        val waited = if (wanted.paused) 0.0 else (SystemClock.elapsedRealtime() - wanted.since) / 1000.0
        val position = ((wanted.seconds + waited) * 1000).toLong()
        if (kotlin.math.abs(player.currentPosition - position) > 1500) player.seekTo(position)
        player.playWhenReady = !wanted.paused
    }

    private fun show(view: JSONObject) {
        val before = _state.value
        val now = if (!view.optBoolean("active")) {
            JamState()
        } else {
            val rules = view.getJSONObject("rules")
            JamState(
                active = true,
                host = view.getBoolean("host"),
                connecting = view.optBoolean("connecting"),
                code = view.getString("code"),
                link = view.getString("link"),
                name = view.getString("name"),
                members = view.getJSONArray("members").strings(),
                queue = view.getJSONArray("queue").let { q ->
                    (0 until q.length()).map { i ->
                        q.getJSONObject(i).let { JamTrack(it.getString("v"), it.optString("title"), it.optString("by")) }
                    }
                },
                everyoneControls = rules.getString("control") == "all",
                guestsAdd = rules.getBoolean("guests_add"),
                hostSong = view.optString("song").takeIf { it.isNotEmpty() && !view.isNull("song") },
                upcoming = view.optJSONArray("next")?.strings().orEmpty(),
            )
        }
        _state.value = now
        if (now.active && now.host) {
            mirror()
            if (!before.active) upNextSoon()
        } else if (now.active) {
            followQueue()
        } else {
            target = null
            mirrored = emptyList()
            sentUpNext = emptyList()
        }
    }

    private fun toast(text: Int) {
        service?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() }
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    // ---- the host's queue ------------------------------------------------

    /** Keep the Jam queue right after the current song, so it plays next. */
    private fun mirror() {
        val wanted = _state.value.queue.map { it.id }
        if (wanted == mirrored) return
        mirrorJob?.cancel()
        mirrorJob = scope.launch {
            val missing = wanted.filterNot { it in songs }.distinct()
            if (missing.isNotEmpty()) lookUp(missing)
            val player = player ?: return@launch
            if (player.mediaItemCount == 0) return@launch
            // Take out what we put in before, then insert the queue as it is now.
            val after = player.currentMediaItemIndex + 1
            val old = mirrored.toMutableList()
            var i = after
            while (i < player.mediaItemCount && old.isNotEmpty()) {
                if (old.remove(player.getMediaItemAt(i).mediaId)) player.removeMediaItem(i) else i++
            }
            val items = wanted.mapNotNull { songs[it] }
            if (items.isNotEmpty()) player.addMediaItems(player.currentMediaItemIndex + 1, items)
            mirrored = items.map { it.mediaId }
        }
    }

    /**
     * For a guest, everything after the current song is the host's: the Jam
     * queue, then what the host's player has next.
     */
    private fun followQueue() {
        val jam = _state.value
        if (!jam.active || jam.host || jam.hostSong == null) return
        if (mirrorJob?.isActive == true) return
        mirrorJob = scope.launch {
            fun wanted() = _state.value.let { s -> (s.queue.map { it.id } + s.upcoming).distinct() - setOfNotNull(s.hostSong) }
            val missing = wanted().filterNot { it in songs }
            if (missing.isNotEmpty()) lookUp(missing)
            val player = player ?: return@launch
            val now = _state.value
            // While another song is still loading, this runs again once it has.
            if (!now.active || now.host || player.currentMediaItem?.mediaId != now.hostSong) return@launch
            val items = wanted().mapNotNull { songs[it] }
            val first = player.currentMediaItemIndex + 1
            val have = (first until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
            // Also stops our own change from setting this off forever.
            if (have == items.map { it.mediaId }) return@launch
            player.shuffleModeEnabled = false
            player.replaceMediaItems(first, player.mediaItemCount, items)
        }
    }

    /**
     * Find the songs' details. One bad id fails a whole request, so after a
     * failure they are asked for one at a time. Songs YouTube doesn't know are
     * taken out of the queue, where they would otherwise block it.
     */
    private suspend fun lookUp(ids: List<String>) {
        suspend fun ask(batch: List<String>) = withContext(Dispatchers.IO) { YouTube.queue(videoIds = batch) }
        val together = ask(ids)
        together.onSuccess { found -> found.forEach { songs[it.id] = it.toMediaItem() } }
        val unknown = mutableListOf<String>()
        for (id in ids.filterNot { it in songs }) {
            val alone = if (ids.size == 1) together else ask(listOf(id))
            alone.onSuccess { found ->
                found.forEach { songs[it.id] = it.toMediaItem() }
                if (id !in songs) unknown += id
            }.onFailure {
                Timber.tag(TAG).w(it, "can't look up %s", id)
                // No connection says nothing about the song: try again later.
                if (it !is IOException) unknown += id
            }
        }
        if (unknown.isEmpty()) return
        toast(R.string.jam_song_unavailable)
        // Only the host can take songs out of the queue.
        if (!_state.value.host) return
        // From the end, so the earlier positions stay right.
        _state.value.queue.indices.reversed()
            .filter { _state.value.queue[it].id in unknown }
            .forEach { remove(it) }
    }

    /** Tell guests what is coming, so they can be ready for it. */
    private fun upNextSoon() {
        upNextJob?.cancel()
        upNextJob = scope.launch {
            delay(1500)
            val player = player ?: return@launch
            if (!_state.value.let { it.active && it.host }) return@launch
            val first = player.currentMediaItemIndex + 1
            val ids = (first until minOf(first + 5, player.mediaItemCount)).map { player.getMediaItemAt(it).mediaId }
            if (ids != sentUpNext) {
                sentUpNext = ids
                send("up_next") { put("ids", JSONArray(ids)) }
            }
        }
    }

    // ---- what the player does ---------------------------------------------

    private fun report(seeked: Boolean, byPhone: Boolean = false) {
        val player = player ?: return
        val id = player.currentMediaItem?.mediaId ?: return
        // Local files have other ids and can't be shared.
        if (id.length != 11) return
        // A guest's retries and pauses after an error are nobody's wishes.
        val quiet = byPhone || (failing && isGuest)
        send(if (quiet) "interrupted" else "player") {
            put("v", id)
            put("elapsed", player.currentPosition.coerceAtLeast(0) / 1000.0)
            put("duration", player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 } ?: 0.0)
            put("paused", !player.playWhenReady)
            put("seeked", seeked)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            failing = true
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId ?: return
            readySong = null
            val jam = _state.value
            // A guest chose something else: the host's queue decides what plays.
            if (jam.active && !jam.host && !failing && target == null && jam.hostSong != null && id != jam.hostSong) {
                when (reason) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> send("skip")
                    Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> send("strayed")
                }
            }
            if (jam.active && jam.host) {
                // A new queue threw away what we had inserted.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) mirrored = emptyList()
                else mirrored = mirrored - id
                upNextSoon()
            }
            report(seeked = false)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = report(
            seeked = false,
            // Not something the listener asked for.
            byPhone = !playWhenReady && (
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    service?.pausedByAnotherSound == true
                ),
        )

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                report(seeked = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_READY) return
            failing = false
            settle()
            followQueue()
            val id = player?.currentMediaItem?.mediaId ?: return
            if (readySong != id) {
                readySong = id
                // Now the length and position are known. A host posts them again;
                // a guest only records them, so it can't be mistaken for a seek.
                report(seeked = _state.value.let { it.active && it.host })
                if (_state.value.host) mirror()
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (_state.value.let { it.active && it.host }) upNextSoon() else followQueue()
        }
    }
}
