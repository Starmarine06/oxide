package com.auramusic.app.oxidejam

import android.content.Context
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import com.auramusic.app.R
import com.auramusic.app.extensions.toMediaItem
import com.auramusic.app.playback.MusicService
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.innertube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.UUID

/** Carry on from the other device. */
data class ContinueOffer(val from: String, val id: String, val title: String, val seconds: Double)

/** Another device in the pairing. */
data class OtherDevice(val id: String, val name: String)

/**
 * "Continue here": connects the Rust pairing to the player. The pairing is
 * kept on this phone only. Everything here runs on the main thread.
 */
object ContinueController {
    private const val PREFS = "continue"
    private const val UPCOMING = 20

    /** The account's playlist holding the pairing. Same name as in Rust. */
    private const val ACCOUNT_PLAYLIST = "Oxide sync (keep private)"
    private const val LOOK_EVERY_MS = 10 * 60 * 1000L
    private var lookedAt = 0L

    /** Whether to ask about syncing through the account. */
    val askSync = MutableStateFlow(false)

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val sending = Dispatchers.IO.limitedParallelism(1)

    private val _offer = MutableStateFlow<ContinueOffer?>(null)
    val offer: StateFlow<ContinueOffer?> = _offer.asStateFlow()

    private val _paired = MutableStateFlow(false)
    val paired: StateFlow<Boolean> = _paired.asStateFlow()

    private val _devices = MutableStateFlow<List<OtherDevice>>(emptyList())
    val devices: StateFlow<List<OtherDevice>> = _devices.asStateFlow()

    /** Move the music to another device. It plays on here until that one starts. */
    fun sendTo(id: String) {
        send("pair_send") { put("to", id) }
        toast(R.string.continue_moving)
    }

    /** A pairing link someone opened, waiting for the user to say yes. */
    val pendingPair = MutableStateFlow<String?>(null)

    private var service: MusicService? = null
    private var reporting: Job? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun send(op: String, fill: JSONObject.() -> Unit = {}) {
        if (!OxideJam.available) return
        val request = JSONObject().put("op", op).apply(fill).toString()
        scope.launch(sending) { OxideJam.call(request) }
    }

    fun attach(service: MusicService) {
        this.service = service
        if (prefs(service).contains("link")) start(service)
        // The sign-in is read from disk just after the service starts.
        scope.launch {
            delay(5000)
            lookInAccount()
        }
    }

    private val signedIn: Boolean get() = YouTube.cookie?.contains("SAPISID") == true

    private fun syncing(context: Context) = prefs(context).getString("sync", null)

    /** See whether another device on this account has left its pairing there. */
    fun lookInAccount(asked: Boolean = false) {
        val context = service ?: return
        if (!OxideJam.available || syncing(context) == "off") return
        if (!signedIn) {
            if (asked) toast(R.string.continue_sign_in)
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!asked && lookedAt != 0L && now - lookedAt < LOOK_EVERY_MS) return
        lookedAt = now
        scope.launch {
            val found = withContext(Dispatchers.IO) { YouTube.ownPlaylistsNamed(ACCOUNT_PLAYLIST) }
                .onFailure {
                    Timber.tag("OxideJam").w(it, "can't read the library")
                    lookedAt = 0L
                    if (asked) toast(R.string.continue_sync_failed)
                }
                .getOrNull() ?: return@launch
            send("pair_account") {
                put(
                    "found",
                    JSONArray(
                        found.map {
                            JSONObject().put("id", it.id).put("description", it.description).put("privacy", it.privacy)
                        },
                    ),
                )
                put("current", prefs(context).getString("link", "").orEmpty())
            }
        }
    }

    fun syncWithAccount() {
        val context = service ?: return
        askSync.value = false
        prefs(context).edit().putString("sync", "on").apply()
        lookInAccount(asked = true)
    }

    fun noSync() {
        askSync.value = false
        service?.let { prefs(it).edit().putString("sync", "off").apply() }
    }

    private fun account(context: MusicService, event: JSONObject) {
        val sync = syncing(context)
        if (sync == "off") return
        val link = event.getString("link")
        if (event.getString("plan") == "use") {
            pair(context, link)
            prefs(context).edit().putString("sync", "on").apply()
            toast(R.string.continue_synced)
        } else if (sync == "on") {
            scope.launch {
                withContext(Dispatchers.IO) {
                    YouTube.createPrivatePlaylist(ACCOUNT_PLAYLIST, event.getString("description"))
                }.onSuccess {
                    pair(context, link)
                    toast(R.string.continue_added)
                }.onFailure {
                    Timber.tag("OxideJam").w(it, "can't add the playlist")
                    toast(R.string.continue_sync_failed)
                }
            }
        } else if (!_paired.value) {
            askSync.value = true
        }
    }

    fun detach(service: MusicService) {
        if (this.service !== service) return
        reporting?.cancel()
        this.service = null
        _offer.value = null
    }

    fun pair(context: Context, link: String) {
        val prefs = prefs(context)
        val device = prefs.getString("device", null) ?: UUID.randomUUID().toString()
        prefs.edit().remove("seen").putString("link", link).putString("device", device).apply()
        start(context)
    }

    private fun start(context: Context) {
        val prefs = prefs(context)
        _paired.value = true
        send("pair_start") {
            put("link", prefs.getString("link", ""))
            put("device", prefs.getString("device", ""))
            put("seen", prefs.getLong("seen", 0))
        }
        reporting?.cancel()
        reporting = scope.launch {
            while (isActive) {
                report()
                delay(1000)
            }
        }
    }

    fun unpair(context: Context) {
        send("pair_stop")
        forget(context)
        // Or the account would pair it again straight away.
        prefs(context).edit().putString("sync", "off").apply()
    }

    private fun forget(context: Context) {
        reporting?.cancel()
        prefs(context).edit().remove("link").remove("seen").apply()
        _paired.value = false
        _offer.value = null
        _devices.value = emptyList()
    }

    fun take() = send("pair_take")

    fun dismiss() {
        _offer.value = null
        send("pair_dismiss")
    }

    /** The app came forward: get the computer's position exactly. */
    fun look() {
        if (_paired.value) send("pair_look")
        lookInAccount()
    }

    private fun report() {
        val player = service?.player
        val item = player?.currentMediaItem
        send("pair_report") {
            // Local files have other ids and can't be carried over.
            if (player == null || item == null || item.mediaId.length != 11) return@send
            val playing = player.playWhenReady &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            val next = player.currentMediaItemIndex + 1
            val upcoming = (next until minOf(next + UPCOMING, player.mediaItemCount))
                .map { player.getMediaItemAt(it).mediaId }
                .filter { it.length == 11 }
            put(
                "now",
                JSONObject()
                    .put("v", item.mediaId)
                    .put("title", item.mediaMetadata.title?.toString().orEmpty())
                    .put("artist", item.mediaMetadata.artist?.toString().orEmpty())
                    .put("t", player.currentPosition.coerceAtLeast(0) / 1000.0)
                    .put("d", player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 } ?: 0.0)
                    .put("p", !playing)
                    // Filled in by the Rust side.
                    .put("at", 0)
                    .put("q", JSONArray(upcoming)),
            )
        }
    }

    /** A `pair_*` event from the Rust library. */
    fun handle(event: JSONObject) {
        val service = service ?: return
        if (event.getString("do") == "pair_account") {
            account(service, event)
            return
        }
        // Left over from before unpairing.
        if (!_paired.value) return
        when (event.getString("do")) {
            "pair_offer" -> _offer.value = event.optJSONObject("offer")?.let {
                ContinueOffer(it.getString("from"), it.getString("v"), it.optString("title"), it.getDouble("t"))
            }
            "pair_devices" -> event.getJSONArray("devices").let { list ->
                _devices.value = (0 until list.length()).map {
                    list.getJSONObject(it).let { d -> OtherDevice(d.getString("id"), d.getString("name")) }
                }
            }
            "pair_unanswered" -> toast(R.string.continue_unanswered)
            "pair_nothing" -> toast(R.string.continue_nothing)
            "pair_seen" -> prefs(service).edit().putLong("seen", event.getLong("seen")).apply()
            "pair_pause" -> {
                service.player.pause()
                toast(R.string.continue_taken)
            }
            "pair_gone" -> {
                forget(service)
                // Or the account would pair it again straight away.
                prefs(service).edit().putString("sync", "off").apply()
                toast(R.string.continue_unpaired)
            }
            "pair_bad" -> {
                forget(service)
                toast(R.string.continue_bad_link)
            }
            "pair_play" -> {
                val queue = event.getJSONArray("q")
                play(
                    listOf(event.getString("v")) + (0 until queue.length()).map { queue.getString(it) },
                    event.getDouble("t"),
                )
            }
        }
    }

    private fun play(ids: List<String>, seconds: Double) {
        scope.launch {
            suspend fun ask(wanted: List<String>) =
                withContext(Dispatchers.IO) { YouTube.queue(videoIds = wanted).getOrNull().orEmpty() }
            var songs = ask(ids)
            // One bad id fails the whole request; the song itself matters most.
            if (songs.none { it.id == ids.first() }) songs = ask(ids.take(1))
            if (songs.isEmpty()) {
                toast(R.string.jam_song_unavailable)
                return@launch
            }
            service?.playQueue(
                ListQueue(items = songs.map { it.toMediaItem() }, position = (seconds * 1000).toLong()),
            )
        }
    }

    private fun toast(text: Int) {
        service?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() }
    }
}
