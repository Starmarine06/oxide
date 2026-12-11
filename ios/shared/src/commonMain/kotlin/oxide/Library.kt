package oxide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Playlist(val id: String, val name: String, val songs: List<Song> = emptyList())

@Serializable
data class Saved(
    val liked: List<Song> = emptyList(),
    val history: List<Song> = emptyList(),
    val downloads: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    val themeColor: Long = 0xFFED5564,
    val pureBlack: Boolean = false,
    val darkTheme: Boolean = true,
    val pairLink: String = "",
    val pairDevice: String = "",
    val pairSeen: Long = 0,
    /** "on" to pair through the account, "off" never to, empty until asked. */
    val pairSync: String = "",
)

/** Everything kept between launches, in one JSON file. */
class Library(private val device: Device) {
    private val json = Json { ignoreUnknownKeys = true }

    var data by mutableStateOf(load())
        private set

    private fun load(): Saved = device.read(FILE)
        ?.let { runCatching { json.decodeFromString<Saved>(it) }.getOrNull() }
        ?: Saved()

    fun update(change: Saved.() -> Saved) {
        data = data.change()
        device.write(FILE, json.encodeToString(Saved.serializer(), data))
    }

    fun isLiked(id: String) = data.liked.any { it.id == id }

    fun toggleLike(song: Song) = update {
        copy(liked = if (liked.any { it.id == song.id }) liked.filter { it.id != song.id } else listOf(song) + liked)
    }

    fun played(song: Song) = update {
        copy(history = (listOf(song) + history.filter { it.id != song.id }).take(200))
    }

    fun createPlaylist(name: String, first: Song?) = update {
        val id = ((playlists.maxOfOrNull { it.id.toInt() } ?: 0) + 1).toString()
        copy(playlists = playlists + Playlist(id, name, listOfNotNull(first)))
    }

    fun deletePlaylist(id: String) = update { copy(playlists = playlists.filter { it.id != id }) }

    fun addToPlaylist(id: String, song: Song) = editPlaylist(id) { songs -> songs.filter { it.id != song.id } + song }

    fun removeFromPlaylist(id: String, songId: String) = editPlaylist(id) { songs -> songs.filter { it.id != songId } }

    private fun editPlaylist(id: String, edit: (List<Song>) -> List<Song>) = update {
        copy(playlists = playlists.map { if (it.id == id) it.copy(songs = edit(it.songs)) else it })
    }

    private companion object {
        const val FILE = "library.json"
    }
}
