package oxide

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.serialization.Serializable
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.*

@Serializable
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val artwork: String?,
    /** Seconds; 0 until the song has been resolved once. */
    val duration: Double = 0.0,
) {
    val link: String get() = "https://music.youtube.com/watch?v=$id"

    /** [id] under a name Swift can use. */
    val key: String get() = id
}

/** Something on a page: a [song], or a collection opened with [browseId]. */
data class Item(
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val song: Song? = null,
    val browseId: String? = null,
)

/** [grid] shelves are collections to list rather than a row of suggestions. */
data class Shelf(val title: String, val items: List<Item>, val grid: Boolean = false)

data class Page(val title: String, val subtitle: String, val artwork: String?, val shelves: List<Shelf>)

internal enum class Filter(val label: String, val params: String) {
    SONGS("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    ALBUMS("Albums", "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
    PLAYLISTS("Playlists", "EgeKAQQoAEABaggQABADEAQQCg%3D%3D"),
}

internal data class Stream(val url: String, val userAgent: String)

/** Client values mirror innertube/.../models/YouTubeClient.kt */
internal class YouTube(private val http: HttpClient = HttpClient(), private val region: String = "US") {
    private class Client(val userAgent: String, val fields: Map<String, String>)

    /** YouTube answers "Sign in to confirm you're not a bot" to player requests without one. */
    private var visitorData: String? = null

    /** The signed-in account's cookies, and a SHA-1 to sign requests with them. */
    var cookie: String? = null
    var sha1: (String) -> String = { "" }

    /** The signed-in account's profile picture, if YouTube Music gives one. */
    suspend fun avatar(): String? {
        val menu = post("account/account_menu", WEB) { put("deviceTheme", "DEVICE_THEME_SELECTED") }
        val photo = menu.all("activeAccountHeaderRenderer").firstOrNull().path("accountPhoto", "thumbnails")
            .array().lastOrNull().path("url").string()
        if (photo != null) return photo
        // The top bar of any page carries the same picture.
        val top = post("browse", WEB) { put("browseId", HOME) }
        return top.all("topbarMenuButtonRenderer").firstOrNull().path("avatar", "thumbnails")
            .array().lastOrNull().path("url").string()
    }

    suspend fun like(videoId: String, liked: Boolean) {
        post(if (liked) "like/like" else "like/removelike", WEB) {
            putJsonObject("target") { put("videoId", videoId) }
        }
    }

    suspend fun addToPlaylist(browseId: String, videoId: String) {
        post("browse/edit_playlist", WEB) {
            put("playlistId", browseId.removePrefix("VL"))
            putJsonArray("actions") {
                addJsonObject {
                    put("action", "ACTION_ADD_VIDEO")
                    put("addedVideoId", videoId)
                }
            }
        }
    }

    /** A link with picture and sound: HLS where there is one, otherwise 360p MP4. */
    suspend fun video(videoId: String): Stream {
        if (visitorData == null) post("search", WEB) { put("query", "music") }
        for (client in listOf(VISIONOS, IPADOS, VR)) {
            val data = post("player", client) { put("videoId", videoId) }["streamingData"]
            val url = data.path("hlsManifestUrl").string()
                ?: data.path("formats").array().firstOrNull { it.path("itag").string() == "18" }.path("url").string()
            if (url != null && answers(url, client.userAgent)) return Stream(url, client.userAgent)
        }
        error("No video for this song")
    }

    suspend fun search(query: String, filter: Filter = Filter.SONGS): List<Item> {
        val json = post("search", WEB) {
            put("query", query)
            put("params", filter.params)
        }
        return json.all("musicResponsiveListItemRenderer").mapNotNull(::listItem)
    }

    /** The home feed, an album, a playlist or an artist. */
    suspend fun page(browseId: String): Page {
        var json = post("browse", WEB) { put("browseId", browseId) }
        val header = (json.all("musicResponsiveHeaderRenderer") + json.all("musicImmersiveHeaderRenderer") +
            json.all("musicDetailHeaderRenderer")).firstOrNull()
        val title = header?.get("title").runs()
        val subtitle = header?.get("straplineTextOne").runs().ifEmpty { header?.get("subtitle").runs() }
        val art = artwork(header.path("thumbnail", "musicThumbnailRenderer", "thumbnail"))
        val shelves = shelves(json, title, subtitle, art).toMutableList()
        // Long playlists continue in further requests.
        var more = json.all("continuationItemRenderer").firstOrNull().token()
        var rounds = 0
        while (more != null && shelves.isNotEmpty() && rounds++ < 20) {
            val next = post("browse", WEB) { put("continuation", more!!) }
            val rows = next.all("musicResponsiveListItemRenderer").mapNotNull(::listItem)
            if (rows.isEmpty()) break
            val last = shelves.last()
            shelves[shelves.lastIndex] = last.copy(items = last.items + rows)
            more = next.all("continuationItemRenderer").firstOrNull().token()
        }
        // The home feed arrives a few shelves at a time.
        if (browseId == HOME) {
            for (round in 1..3) {
                val token = json.all("nextContinuationData").firstOrNull()?.get("continuation").string() ?: break
                json = post("browse", WEB, "&ctoken=$token&continuation=$token&type=next") {}
                shelves += shelves(json, title, subtitle, art)
            }
        }
        return Page(title, subtitle, art, shelves)
    }

    private fun shelves(json: JsonObject, title: String, subtitle: String, art: String?): List<Shelf> =
        json.shelfRenderers().mapNotNull { (kind, shelf) ->
            val heading = if (kind == "musicCarouselShelfRenderer") {
                shelf.path("header", "musicCarouselShelfBasicHeaderRenderer", "title").runs()
            } else {
                shelf["title"].runs()
            }
            val grid = kind == "gridRenderer"
            val items = shelf[if (grid) "items" else "contents"].array().mapNotNull { content ->
                val node = content as? JsonObject ?: return@mapNotNull null
                (node["musicResponsiveListItemRenderer"] as? JsonObject)?.let { row ->
                    // Album rows carry neither artwork nor artist; take them from the header.
                    listItem(row)?.let { item ->
                        item.copy(
                            artwork = item.artwork ?: art,
                            song = item.song?.let {
                                it.copy(artwork = it.artwork ?: art, artist = it.artist.ifEmpty { subtitle })
                            },
                        )
                    }
                } ?: (node["musicTwoRowItemRenderer"] as? JsonObject)?.let(::card)
            }
            if (items.isEmpty()) null else Shelf(heading.ifEmpty { title }, items, grid)
        }

    private fun listItem(item: JsonObject): Item? {
        val columns = item["flexColumns"].array().map {
            it.path("musicResponsiveListItemFlexColumnRenderer", "text")
        }
        val title = columns.getOrNull(0).runs().ifEmpty { return null }
        val subtitle = columns.getOrNull(1).runs()
        val art = artwork(item.path("thumbnail", "musicThumbnailRenderer", "thumbnail"))
        val id = item.path("playlistItemData", "videoId").string()
        if (id != null) {
            val artist = columns.getOrNull(1).path("runs").array().firstOrNull().path("text").string().orEmpty()
            return Item(title, subtitle.ifEmpty { artist }, art, song = Song(id, title, artist, art))
        }
        val browseId = item.path("navigationEndpoint", "browseEndpoint", "browseId").string() ?: return null
        return Item(title, subtitle, art, browseId = browseId)
    }

    private fun card(item: JsonObject): Item? {
        val title = item["title"].runs().ifEmpty { return null }
        val subtitle = item["subtitle"].runs()
        val art = artwork(item.path("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail"))
        val id = item.path("navigationEndpoint", "watchEndpoint", "videoId").string()
        if (id != null) {
            val artist = item.path("subtitle", "runs").array().map { it.path("text").string().orEmpty() }
                .firstOrNull { it.isNotBlank() && it.trim() !in listOf("Song", "Video", "•") }.orEmpty()
            return Item(title, subtitle, art, song = Song(id, title, artist, art))
        }
        val browseId = item.path("navigationEndpoint", "browseEndpoint", "browseId").string() ?: return null
        return Item(title, subtitle, art, browseId = browseId)
    }

    /** Details for songs known only by id. */
    suspend fun songs(ids: List<String>): List<Song> = panel(post("music/get_queue", WEB) {
        putJsonArray("videoIds") { ids.forEach { add(it) } }
    })

    data class OwnPlaylist(val id: String, val description: String, val privacy: String)

    /** The signed-in account's own playlists called [title]. */
    suspend fun ownPlaylists(title: String): List<OwnPlaylist> {
        val ids = page("FEmusic_liked_playlists").shelves.flatMap { it.items }
            .filter { it.title == title }.mapNotNull { it.browseId }.distinct()
        return ids.take(5).map { id ->
            // Only the owner of a playlist is sent its edit header.
            val header = post("browse", WEB) { put("browseId", id) }.all("musicPlaylistEditHeaderRenderer").firstOrNull()
            OwnPlaylist(id, header?.get("description").runs(), header?.get("privacy").string().orEmpty())
        }
    }

    suspend fun createPrivatePlaylist(title: String, description: String) {
        post("playlist/create", WEB) {
            put("title", title)
            put("description", description)
            put("privacyStatus", "PRIVATE")
        }
    }

    /** Songs YouTube Music would play after [videoId], starting with it. */
    suspend fun radio(videoId: String): List<Song> {
        val json = post("next", WEB) {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
        }
        // Each song also lists its video twin under another id; keep one of the two.
        return panel(json).distinctBy { sameSong(it) }
    }

    internal fun sameSong(song: Song) =
        song.title.lowercase().filter { it.isLetterOrDigit() } + "|" + song.artist.lowercase().filter { it.isLetterOrDigit() }

    private fun panel(json: JsonObject): List<Song> =
        json.all("playlistPanelVideoRenderer").mapNotNull { item ->
            Song(
                id = item["videoId"].string() ?: return@mapNotNull null,
                title = item.path("title", "runs").array().firstOrNull().path("text").string()
                    ?: return@mapNotNull null,
                artist = item.path("longBylineText", "runs").array().firstOrNull().path("text").string().orEmpty(),
                artwork = artwork(item["thumbnail"]),
            )
        }.distinctBy { it.id }

    /** Direct AAC link (itag 140). AVPlayer cannot play the Opus/WebM formats. */
    suspend fun stream(videoId: String): Stream {
        var reason: String? = null
        var failure: Exception? = null
        // The second round starts from a new visitor ID: after a lost connection the old one
        // is often refused, and only a restart used to get rid of it.
        for (round in 1..2) {
            // Search normally supplies the visitor ID; fetch one if nothing has yet.
            if (visitorData == null) post("search", WEB) { put("query", "music") }
            for (client in listOf(VISIONOS, IPADOS)) {
                try {
                    val json = post("player", client) { put("videoId", videoId) }
                    val url = json.path("streamingData", "adaptiveFormats").array()
                        .firstOrNull { it.path("itag").string() == "140" }
                        .path("url").string()
                    if (url != null && playable(url, client.userAgent)) return Stream(url, client.userAgent)
                    reason = json.path("playabilityStatus", "reason").string() ?: reason
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One client failing to answer must not stop the other being tried.
                    failure = e
                }
            }
            visitorData = null
        }
        if (reason == null && failure != null) throw failure
        error(reason ?: "No audio link")
    }

    /** Forgets what was learnt on a connection that has gone, so the next request starts clean. */
    fun resetSession() {
        visitorData = null
    }

    /** A playlist answers 200 whatever range is asked for. */
    private suspend fun answers(url: String, userAgent: String) = http.get(url) {
        header("User-Agent", userAgent)
        header("Range", "bytes=0-1")
    }.status.value in 200..206

    /** Some clients return links that answer 403. */
    private suspend fun playable(url: String, userAgent: String) = http.get(url) {
        header("User-Agent", userAgent)
        header("Range", "bytes=0-1")
    }.status.value == 206

    private suspend fun post(
        endpoint: String,
        client: Client,
        query: String = "",
        extra: JsonObjectBuilder.() -> Unit,
    ): JsonObject {
        val visitor = visitorData
        val body = buildJsonObject {
            extra()
            putJsonObject("context") {
                putJsonObject("client") {
                    client.fields.forEach { (key, value) -> put(key, value) }
                    put("hl", "en")
                    put("gl", region)
                    visitor?.let { put("visitorData", it) }
                }
            }
        }
        // Only the web client takes a sign-in; the streaming clients are anonymous.
        val account = cookie?.takeIf { client === WEB }
        val text = http.post("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false$query") {
            header("Content-Type", "application/json")
            header("User-Agent", client.userAgent)
            header("Origin", "https://music.youtube.com")
            visitor?.let { header("X-Goog-Visitor-Id", it) }
            account?.let { signIn(it) }
            setBody(body.toString())
        }.bodyAsText()
        val json = Json.parseToJsonElement(text).jsonObject
        if (visitorData == null) visitorData = json.path("responseContext", "visitorData").string()
        return json
    }

    @OptIn(ExperimentalTime::class)
    private fun HttpRequestBuilder.signIn(cookies: String) {
        val key = cookies.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") }?.substringAfter('=') ?: return
        val origin = "https://music.youtube.com"
        val time = Clock.System.now().epochSeconds
        header("Cookie", cookies)
        header("X-Origin", origin)
        header("X-Goog-AuthUser", "0")
        header("Authorization", "SAPISIDHASH ${time}_${sha1("$time $key $origin")}")
    }

    private fun artwork(thumbnail: JsonElement?): String? =
        thumbnail.path("thumbnails").array().lastOrNull().path("url").string()
            ?.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")

    companion object {
        const val HOME = "FEmusic_home"

        private const val SAFARI = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
        private val WEB = Client(SAFARI, mapOf("clientName" to "WEB_REMIX", "clientVersion" to "1.20260315.01.00"))
        private val VISIONOS = Client(
            SAFARI,
            mapOf(
                "clientName" to "VISIONOS", "clientVersion" to "0.1",
                "osName" to "visionOS", "osVersion" to "1.3.21O771",
                "deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1",
            ),
        )
        private val VR = Client(
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf(
                "clientName" to "ANDROID_VR", "clientVersion" to "1.65.10",
                "osName" to "Android", "osVersion" to "12L",
                "deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to "32",
            ),
        )
        private val IPADOS = Client(
            "com.google.ios.youtube/21.03.3 (iPad7,6; U; CPU iPadOS 17_7_10 like Mac OS X; en-US)",
            mapOf(
                "clientName" to "IOS", "clientVersion" to "21.03.3",
                "osName" to "iPadOS", "osVersion" to "17.7.10.21H450",
                "deviceMake" to "Apple", "deviceModel" to "iPad7,6",
            ),
        )
    }
}

private fun JsonElement?.path(vararg keys: String): JsonElement? =
    keys.fold(this) { node, key -> (node as? JsonObject)?.get(key) }

private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull

private fun JsonElement?.array(): List<JsonElement> = (this as? JsonArray).orEmpty()

private fun JsonElement?.runs(): String = path("runs").array().joinToString("") { it.path("text").string().orEmpty() }

private fun JsonElement?.token(): String? =
    path("continuationEndpoint", "continuationCommand", "token").string()

private val SHELVES = setOf("gridRenderer", "musicCarouselShelfRenderer", "musicShelfRenderer", "musicPlaylistShelfRenderer")

private fun JsonElement.shelfRenderers(): List<Pair<String, JsonObject>> = when (this) {
    is JsonObject -> entries.flatMap { (name, value) ->
        if (name in SHELVES && value is JsonObject) listOf(name to value) else value.shelfRenderers()
    }
    is JsonArray -> flatMap { it.shelfRenderers() }
    else -> emptyList()
}

/** Every object stored under [key], at any depth, in document order. */
private fun JsonElement.all(key: String): List<JsonObject> = when (this) {
    is JsonObject -> entries.flatMap { (name, value) ->
        if (name == key && value is JsonObject) listOf(value) else value.all(key)
    }
    is JsonArray -> flatMap { it.all(key) }
    else -> emptyList()
}
