package oxide

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.*

data class Song(val id: String, val title: String, val artist: String, val artwork: String?)

data class Stream(val url: String, val userAgent: String)

/** Client values mirror innertube/.../models/YouTubeClient.kt */
class YouTube(private val http: HttpClient = HttpClient()) {
    private class Client(val userAgent: String, val fields: Map<String, String>)

    /** YouTube answers "Sign in to confirm you're not a bot" to player requests without one. */
    private var visitorData: String? = null

    suspend fun search(query: String): List<Song> {
        // The params value limits results to songs.
        val json = post("search", WEB) {
            put("query", query)
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")
        }
        return json.all("musicResponsiveListItemRenderer").mapNotNull { item ->
            val id = item.path("playlistItemData", "videoId").string() ?: return@mapNotNull null
            val columns = item["flexColumns"].array().map {
                it.path("musicResponsiveListItemFlexColumnRenderer", "text", "runs").array()
                    .firstOrNull().path("text").string()
            }
            Song(
                id = id,
                title = columns.getOrNull(0) ?: return@mapNotNull null,
                artist = columns.getOrNull(1).orEmpty(),
                artwork = artwork(item.path("thumbnail", "musicThumbnailRenderer", "thumbnail")),
            )
        }
    }

    /** Songs YouTube Music would play after [videoId], starting with it. */
    suspend fun radio(videoId: String): List<Song> {
        val json = post("next", WEB) {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
        }
        return json.all("playlistPanelVideoRenderer").mapNotNull { item ->
            Song(
                id = item["videoId"].string() ?: return@mapNotNull null,
                title = item.path("title", "runs").array().firstOrNull().path("text").string()
                    ?: return@mapNotNull null,
                artist = item.path("longBylineText", "runs").array().firstOrNull().path("text").string().orEmpty(),
                artwork = artwork(item["thumbnail"]),
            )
        }.distinctBy { it.id }
    }

    /** Direct AAC link (itag 140). AVPlayer cannot play the Opus/WebM formats. */
    suspend fun stream(videoId: String): Stream {
        // Search normally supplies the visitor ID; fetch one if nothing has yet.
        if (visitorData == null) post("search", WEB) { put("query", "music") }
        var reason: String? = null
        for (client in listOf(VISIONOS, IPADOS)) {
            val json = post("player", client) { put("videoId", videoId) }
            val url = json.path("streamingData", "adaptiveFormats").array()
                .firstOrNull { it.path("itag").string() == "140" }
                .path("url").string()
            if (url != null && playable(url, client.userAgent)) return Stream(url, client.userAgent)
            reason = json.path("playabilityStatus", "reason").string() ?: reason
        }
        // A refusal can mean the visitor ID has gone stale; get a new one next time.
        visitorData = null
        error(reason ?: "No audio link")
    }

    /** Some clients return links that answer 403. */
    private suspend fun playable(url: String, userAgent: String) = http.get(url) {
        header("User-Agent", userAgent)
        header("Range", "bytes=0-1")
    }.status.value == 206

    private suspend fun post(endpoint: String, client: Client, extra: JsonObjectBuilder.() -> Unit): JsonObject {
        val visitor = visitorData
        val body = buildJsonObject {
            extra()
            putJsonObject("context") {
                putJsonObject("client") {
                    client.fields.forEach { (key, value) -> put(key, value) }
                    put("hl", "en")
                    put("gl", "US")
                    visitor?.let { put("visitorData", it) }
                }
            }
        }
        val text = http.post("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false") {
            header("Content-Type", "application/json")
            header("User-Agent", client.userAgent)
            header("Origin", "https://music.youtube.com")
            visitor?.let { header("X-Goog-Visitor-Id", it) }
            setBody(body.toString())
        }.bodyAsText()
        val json = Json.parseToJsonElement(text).jsonObject
        if (visitorData == null) visitorData = json.path("responseContext", "visitorData").string()
        return json
    }

    private fun artwork(thumbnail: JsonElement?): String? =
        thumbnail.path("thumbnails").array().lastOrNull().path("url").string()
            ?.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")

    private companion object {
        const val SAFARI = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
        val WEB = Client(SAFARI, mapOf("clientName" to "WEB_REMIX", "clientVersion" to "1.20260315.01.00"))
        val VISIONOS = Client(
            SAFARI,
            mapOf(
                "clientName" to "VISIONOS", "clientVersion" to "0.1",
                "osName" to "visionOS", "osVersion" to "1.3.21O771",
                "deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1",
            ),
        )
        val IPADOS = Client(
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

/** Every object stored under [key], at any depth, in document order. */
private fun JsonElement.all(key: String): List<JsonObject> = when (this) {
    is JsonObject -> entries.flatMap { (name, value) ->
        if (name == key && value is JsonObject) listOf(value) else value.all(key)
    }
    is JsonArray -> flatMap { it.all(key) }
    else -> emptyList()
}
