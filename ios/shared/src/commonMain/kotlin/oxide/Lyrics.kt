package oxide

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** [time] is in seconds, or negative when the lyrics are not timed. */
data class Line(val time: Double, val text: String)

/** Lyrics from LRCLIB, one of the Android app's providers. */
internal class Lyrics(private val http: HttpClient = HttpClient()) {
    @Serializable
    private data class Match(
        val duration: Double? = null,
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun find(song: Song): List<Line> {
        // Video titles carry extras such as "(Official Video)" that LRCLIB does not.
        val title = song.title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").ifBlank { song.title }
        val text = http.get("https://lrclib.net/api/search") {
            header("User-Agent", "Oxide (https://github.com/Starmarine06/oxide)")
            parameter("track_name", title)
            parameter("artist_name", song.artist)
        }.bodyAsText()
        val matches = json.decodeFromString<List<Match>>(text).sortedBy {
            if (song.duration > 0) abs((it.duration ?: 0.0) - song.duration) else 0.0
        }
        matches.firstNotNullOfOrNull { it.syncedLyrics?.ifBlank { null } }?.let { return parse(it) }
        val plain = matches.firstNotNullOfOrNull { it.plainLyrics?.ifBlank { null } } ?: return emptyList()
        return plain.lines().map { Line(-1.0, it) }
    }

    private fun parse(lrc: String): List<Line> {
        val pattern = Regex("""^\[(\d+):(\d+(?:\.\d+)?)](.*)$""")
        return lrc.lines().mapNotNull { line ->
            val (minutes, seconds, text) = pattern.find(line.trim())?.destructured ?: return@mapNotNull null
            Line(minutes.toInt() * 60 + seconds.toDouble(), text.trim())
        }
    }
}
