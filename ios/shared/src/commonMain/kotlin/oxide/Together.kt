package oxide

import kotlin.math.abs
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** The Rust Jam library, the same one the Android app uses. Implemented in Swift. */
interface JamBridge {
    fun call(request: String)
    /** Delivers every event on the main thread. */
    fun listen(listener: JamListener)
}

interface JamListener {
    fun event(json: String)
}

data class JamTrack(val id: String, val title: String, val by: String)

data class JamState(
    val active: Boolean = false,
    val host: Boolean = false,
    val connecting: Boolean = false,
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

data class ContinueOffer(val from: String, val title: String)

data class OtherDevice(val id: String, val name: String)

private const val JAM_PAGE = "https://starmarine06.github.io/oxide/jam/#"
private const val PAIR_PAGE = "https://starmarine06.github.io/oxide/pair/#"

/** The app's own form of an invite, whether the web page's address or the link itself. */
internal fun appLink(text: String): String? {
    val link = text.trim()
    val own = when {
        link.startsWith(JAM_PAGE) -> "oxide://join/" + link.removePrefix(JAM_PAGE)
        link.startsWith(PAIR_PAGE) -> "oxide://pair/" + link.removePrefix(PAIR_PAGE)
        link.startsWith("oxide-") -> "oxide://join/$link"
        else -> link
    }
    return own.takeIf { it.startsWith("oxide://join/") || it.startsWith("oxide://pair/") }
}

internal fun webInvite(link: String) = JAM_PAGE + link.removePrefix("oxide://join/")

private const val ACCOUNT_PLAYLIST = "Oxide sync (keep private)"
private const val UPCOMING = 20

/** Oxide Jam and "continue on another device": connects the Rust library to the player. */
class Together internal constructor(
    private val bridge: JamBridge,
    private val playback: Playback,
    private val youtube: YouTube,
    private val library: Library,
    private val account: Account,
    private val scope: CoroutineScope,
) : JamListener {
    var jam by observed(JamState())
        private set
    var paired by observed(false)
        private set
    var offer by observed<ContinueOffer?>(null)
        private set
    var devices by observed(emptyList<OtherDevice>())
        private set
    var notice by observed<String?>(null)

    /** A link someone opened, waiting for the user to say yes. */
    var openedLink by observed<String?>(null)
        private set
    val openedLinkPairs: Boolean get() = openedLink?.startsWith("oxide://pair/") == true

    /** The web address that invites someone to this Jam. */
    val invite: String get() = webInvite(jam.link)

    /** Takes an invite or pairing link, or a Jam code. False if it is neither. */
    fun open(text: String): Boolean {
        openedLink = appLink(text)
        return openedLink != null
    }

    fun acceptLink() {
        val link = openedLink ?: return
        openedLink = null
        if (link.startsWith("oxide://pair/")) pair(link) else join(link)
    }

    fun declineLink() {
        openedLink = null
    }

    fun clearNotice() {
        notice = null
    }

    private val songs = mutableMapOf<String, Song>()

    /** A song the Jam asked for, and where it should be once it has loaded. */
    private class Target(val id: String, val seconds: Double, val paused: Boolean) {
        val since = TimeSource.Monotonic.markNow()
    }

    private var target: Target? = null
    private var mirrored = emptyList<String>()
    private var sentUpNext = emptyList<String>()
    private var lookup: Job? = null

    private var lastId: String? = null
    private var lastIndex = 0
    private var lastPaused = true
    private var lastPosition = 0.0

    init {
        bridge.listen(this)
        playback.guestAdd = ::addAsGuest
        playback.isGuest = { jam.active && !jam.host }
        scope.launch {
            var ticks = 0
            while (true) {
                delay(500)
                watch()
                if (ticks++ % 2 == 0) report()
            }
        }
        if (library.data.pairLink.isNotEmpty()) startPairing()
        lookInAccount()
    }

    private fun send(op: String, fill: JsonObjectBuilder.() -> Unit = {}) {
        bridge.call(buildJsonObject {
            put("op", op)
            fill()
        }.toString())
    }

    // Jam requests from the screens.

    fun host() {
        mirrored = emptyList()
        sentUpNext = emptyList()
        tellPlayer("player", seeked = false)
        send("host")
    }

    fun join(code: String) {
        tellPlayer("player", seeked = false)
        send("join") { put("code", code) }
    }

    fun leave() = send("leave")

    fun add(song: Song) {
        songs[song.id] = song
        send("add") {
            put("v", song.id)
            put("title", song.title)
        }
    }

    fun remove(index: Int) = send("remove") { put("index", index) }

    fun playQueued(index: Int) = send("play_queued") { put("index", index) }

    fun setRules(everyoneControls: Boolean, guestsAdd: Boolean) = send("rules") {
        put("control_all", everyoneControls)
        put("guests_add", guestsAdd)
    }

    /** For a guest, "play next" and "add to queue" mean the host's queue. */
    private fun addAsGuest(song: Song): Boolean {
        if (!jam.active || jam.host) return false
        add(song)
        notice = "Added to the Jam queue"
        return true
    }

    // What the player does.

    private fun watch() {
        val id = playback.current?.id ?: return
        settle()
        if (playback.loading) return
        val paused = !playback.playing
        val position = playback.position
        val changed = id != lastId
        // Half a second passes between looks, so a bigger jump was a seek.
        val seeked = !changed && abs(position - lastPosition - if (paused) 0.0 else 0.5) > 2.5
        if (changed || paused != lastPaused || seeked) {
            val guestStrayed = changed && jam.active && !jam.host && jam.hostSong != null &&
                id != jam.hostSong && target == null && !playback.advancedByItself
            if (guestStrayed) send(if (playback.index == lastIndex + 1) "skip" else "strayed")
            val byPhone = paused && playback.pausedByPhone
            tellPlayer(if (byPhone) "interrupted" else "player", seeked)
            if (changed) {
                mirrored = mirrored - id
                follow()
            }
        }
        lastId = id
        lastIndex = playback.index
        lastPaused = paused
        lastPosition = position
        if (jam.active && jam.host) upNext()
    }

    private fun tellPlayer(op: String, seeked: Boolean) {
        val id = playback.current?.id ?: return
        if (!jam.active && op != "player") return
        send(op) {
            put("v", id)
            put("elapsed", playback.position)
            put("duration", playback.duration)
            put("paused", !playback.playing)
            put("seeked", seeked)
        }
    }

    private fun upNext() {
        val ids = playback.queue.drop(playback.index + 1).take(5).map { it.id }
        if (ids == sentUpNext) return
        sentUpNext = ids
        send("up_next") { putJsonArray("ids") { ids.forEach { add(it) } } }
    }

    // What the Jam asks of the player.

    override fun event(json: String) {
        val event = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return
        val kind = event.text("do")
        if (kind.startsWith("pair_")) return pairing(kind, event)
        when (kind) {
            "view" -> show(event)
            "toast" -> notice = event.text("text")
            "play" -> load(event.text("v"), event.number("t"), event.flag("paused"))
            "pause" -> playback.pause()
            "resume" -> playback.resume()
            "seek" -> playback.seek(event.number("t"))
            "next" -> playback.onNext()
        }
    }

    private fun load(id: String, seconds: Double, paused: Boolean) {
        val loading = target
        target = Target(id, seconds, paused)
        val queued = playback.queue.indexOfFirst { it.id == id }
        when {
            playback.current?.id == id && playback.duration > 0 -> settle()
            queued >= 0 -> playback.select(queued)
            loading?.id != id -> scope.launch {
                lookUp(listOf(id))
                songs[id]?.let { playback.playAll(listOf(it)) }
            }
        }
    }

    /** Once the wanted song is ready, put it where the host's is by now. */
    private fun settle() {
        val wanted = target ?: return
        val waited = wanted.since.elapsedNow().inWholeMilliseconds / 1000.0
        if (waited > 20) {
            target = null
            return
        }
        if (playback.current?.id != wanted.id || playback.loading || !playback.loaded) return
        if (!wanted.paused && !playback.playing) return playback.resume()
        target = null
        val position = wanted.seconds + if (wanted.paused) 0.0 else waited
        if (abs(playback.position - position) > 1.5) playback.seek(position)
        if (wanted.paused) playback.pause()
    }

    private fun show(view: JsonObject) {
        val rules = view["rules"] as? JsonObject
        jam = if (!view.flag("active")) {
            JamState()
        } else {
            JamState(
                active = true,
                host = view.flag("host"),
                connecting = view.flag("connecting"),
                link = view.text("link"),
                name = view.text("name"),
                members = view.list("members").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                queue = view.list("queue").mapNotNull { it as? JsonObject }
                    .map { JamTrack(it.text("v"), it.text("title"), it.text("by")) },
                everyoneControls = rules?.text("control") == "all",
                guestsAdd = rules?.flag("guests_add") ?: true,
                hostSong = view.text("song").ifEmpty { null },
                upcoming = view.list("next").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }
        if (jam.active) {
            follow()
        } else {
            target = null
            mirrored = emptyList()
            sentUpNext = emptyList()
        }
    }

    /**
     * The host keeps the Jam queue right after the current song. For a guest,
     * everything after it is the host's: the Jam queue, then the host's own.
     */
    private fun follow() {
        if (!jam.active) return
        lookup?.cancel()
        lookup = scope.launch {
            val wanted = jam.queue.map { it.id } + if (jam.host) emptyList() else jam.upcoming
            lookUp(wanted.filterNot { it in songs }.distinct())
            val items = wanted.mapNotNull { songs[it] }
            if (playback.current == null) return@launch
            if (jam.host) {
                val others = playback.queue.drop(playback.index + 1).toMutableList()
                mirrored.forEach { old ->
                    val at = others.indexOfFirst { it.id == old }
                    if (at >= 0) others.removeAt(at)
                }
                playback.replaceUpcoming(items + others)
                mirrored = items.map { it.id }
            } else if (playback.current?.id == jam.hostSong) {
                playback.replaceUpcoming(items.distinctBy { it.id }.filter { it.id != jam.hostSong })
            }
        }
    }

    private suspend fun lookUp(ids: List<String>) {
        if (ids.isEmpty()) return
        quietly { youtube.songs(ids).forEach { songs[it.id] = it } }
        // One bad id fails a whole request, so ask again one at a time.
        ids.filterNot { it in songs }.forEach { id ->
            quietly { youtube.songs(listOf(id)).forEach { songs[it.id] = it } }
        }
    }

    // Continue on another device.

    fun take() = send("pair_take")

    fun dismiss() {
        offer = null
        send("pair_dismiss")
    }

    /** Moves the music to another device. It plays on here until that one starts. */
    fun sendTo(device: OtherDevice) {
        send("pair_send") { put("to", device.id) }
        notice = "Moving the music"
    }

    fun pair(link: String) {
        library.update { copy(pairLink = link, pairSeen = 0) }
        startPairing()
    }

    fun unpair() {
        send("pair_stop")
        forget()
    }

    private fun startPairing() {
        if (library.data.pairDevice.isEmpty()) {
            val id = List(32) { "0123456789abcdef".random() }.joinToString("")
            library.update { copy(pairDevice = id) }
        }
        paired = true
        send("pair_start") {
            put("link", library.data.pairLink)
            put("device", library.data.pairDevice)
            put("seen", library.data.pairSeen)
        }
    }

    /** Also stops the account from pairing it straight back. */
    private fun forget() {
        library.update { copy(pairLink = "", pairSeen = 0, pairSync = "off") }
        paired = false
        offer = null
        devices = emptyList()
    }

    private var reported: String? = null

    private fun report() {
        if (!paired) return
        val song = playback.current
        val now = song?.let {
            buildJsonObject {
                put("v", it.id)
                put("title", it.title)
                put("artist", it.artist)
                put("t", playback.position)
                put("d", playback.duration)
                put("p", !playback.playing)
                put("at", 0)
                putJsonArray("q") {
                    playback.queue.drop(playback.index + 1).take(UPCOMING).forEach { next -> add(next.id) }
                }
            }
        }
        send("pair_report") { now?.let { put("now", it) } }
    }

    /** Pairs through the signed-in account, as the Android and desktop apps do. */
    fun lookInAccount(asked: Boolean = false) {
        if (asked) library.update { copy(pairSync = "on") }
        if (library.data.pairSync == "off" || (!asked && library.data.pairSync != "on")) return
        if (!account.signedIn) {
            if (asked) notice = "Sign in to YouTube Music first"
            return
        }
        scope.launch {
            try {
                val found = youtube.ownPlaylists(ACCOUNT_PLAYLIST)
                send("pair_account") {
                    putJsonArray("found") {
                        found.forEach {
                            addJsonObject {
                                put("id", it.id)
                                put("description", it.description)
                                put("privacy", it.privacy)
                            }
                        }
                    }
                    put("current", library.data.pairLink)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (asked) notice = "Could not read your YouTube library"
            }
        }
    }

    private fun pairing(kind: String, event: JsonObject) {
        if (kind == "pair_account") {
            if (library.data.pairSync != "on") return
            val link = event.text("link")
            if (event.text("plan") == "use") {
                pair(link)
                notice = "Synced through your account"
            } else {
                scope.launch {
                    quietly {
                        youtube.createPrivatePlaylist(ACCOUNT_PLAYLIST, event.text("description"))
                        pair(link)
                        notice = "Added to your account"
                    }
                }
            }
            return
        }
        if (!paired) return
        when (kind) {
            "pair_offer" -> offer = (event["offer"] as? JsonObject)?.let { ContinueOffer(it.text("from"), it.text("title")) }
            "pair_devices" -> devices = event.list("devices").mapNotNull { it as? JsonObject }
                .map { OtherDevice(it.text("id"), it.text("name")) }
            "pair_seen" -> library.update { copy(pairSeen = event.number("seen").toLong()) }
            "pair_unanswered" -> notice = "The other device did not answer"
            "pair_nothing" -> notice = "Nothing to continue"
            "pair_pause" -> {
                playback.pause()
                notice = "Carried on elsewhere"
            }
            "pair_gone" -> {
                forget()
                notice = "Unpaired"
            }
            "pair_bad" -> {
                forget()
                notice = "That pairing link does not work"
            }
            "pair_play" -> {
                val ids = listOf(event.text("v")) + event.list("q").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                val seconds = event.number("t")
                scope.launch {
                    lookUp(ids)
                    val found = ids.mapNotNull { songs[it] }
                    if (found.isEmpty()) return@launch
                    target = Target(found.first().id, seconds, false)
                    playback.playAll(found)
                }
            }
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("Oxide together: ${e.message}")
        }
    }
}

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0

private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

private fun JsonObject.list(key: String) = (this[key] as? JsonArray).orEmpty()
