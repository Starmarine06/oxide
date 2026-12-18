package oxide

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Playlist(@SerialName("id") val key: String, val name: String, val songs: List<Song> = emptyList())

@Serializable
data class Saved(
    val liked: List<Song> = emptyList(),
    val history: List<Song> = emptyList(),
    val downloads: List<Song> = emptyList(),
    /** Songs kept while listening, the latest first. */
    val cache: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    val pairLink: String = "",
    val pairDevice: String = "",
    val pairSeen: Long = 0,
    /** "on" to pair through the account, "off" never to, empty until asked. */
    val pairSync: String = "",
)

/** Everything kept between launches, in one JSON file. */
class Library internal constructor(private val device: Device) {
    private val json = Json { ignoreUnknownKeys = true }

    var data by observed(load())
        private set

    private fun load(): Saved = device.read(FILE)
        ?.let { runCatching { json.decodeFromString<Saved>(it) }.getOrNull() }
        ?: Saved()

    internal fun update(change: Saved.() -> Saved) {
        data = data.change()
        device.write(FILE, json.encodeToString(Saved.serializer(), data))
    }

    fun isLiked(song: Song) = data.liked.any { it.id == song.id }

    fun isDownloaded(song: Song) = data.downloads.any { it.id == song.id }

    /** The cached songs whose file is still there; the system may clear the folder. */
    fun cachedSongs(): List<Song> = data.cache.filter { device.cached(it.id) != null }

    fun clearCache() {
        data.cache.forEach { device.deleteCached(it.id) }
        update { copy(cache = emptyList()) }
    }

    fun toggleLike(song: Song) = update {
        copy(liked = if (liked.any { it.id == song.id }) liked.filter { it.id != song.id } else listOf(song) + liked)
    }

    internal fun played(song: Song) = update {
        copy(history = (listOf(song) + history.filter { it.id != song.id }).take(200))
    }

    fun clearHistory() = update { copy(history = emptyList()) }

    fun createPlaylist(name: String, first: Song?) = update {
        val key = ((playlists.maxOfOrNull { it.key.toInt() } ?: 0) + 1).toString()
        copy(playlists = playlists + Playlist(key, name, listOfNotNull(first)))
    }

    /** Keeps a downloaded album or playlist on the phone, to find it without a connection. */
    fun keepPlaylist(name: String, songs: List<Song>) {
        val old = data.playlists.find { it.name == name }
        if (old == null) createPlaylist(name, null)
        val key = data.playlists.first { it.name == name }.key
        editPlaylist(key) { kept -> (kept + songs).distinctBy { it.id } }
    }

    fun deletePlaylist(key: String) = update { copy(playlists = playlists.filter { it.key != key }) }

    fun addToPlaylist(key: String, song: Song) = editPlaylist(key) { songs -> songs.filter { it.id != song.id } + song }

    fun removeFromPlaylist(key: String, song: Song) = editPlaylist(key) { songs -> songs.filter { it.id != song.id } }

    private fun editPlaylist(key: String, edit: (List<Song>) -> List<Song>) = update {
        copy(playlists = playlists.map { if (it.key == key) it.copy(songs = edit(it.songs)) else it })
    }

    private companion object {
        const val FILE = "library.json"
    }
}
