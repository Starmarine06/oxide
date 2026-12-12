package oxide

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The YouTube Music account, when there is one. */
class Account internal constructor(
    private val youtube: YouTube,
    private val device: Device,
    private val library: Library,
    private val scope: CoroutineScope,
) {
    var signedIn by observed(false)
        private set
    var playlists by observed(emptyList<Item>())
        private set
    /** Address of the profile picture, once known. */
    var avatar by observed<String?>(null)
        private set

    init {
        youtube.sha1 = device::sha1
        youtube.cookie = device.secret()
        signedIn = youtube.cookie != null
        if (signedIn) loadAvatar()
    }

    private fun loadAvatar() = quietly { avatar = youtube.avatar() }

    fun signIn() = device.signIn(object : SignInCallback {
        override fun finished(cookie: String) {
            device.setSecret(cookie)
            youtube.cookie = cookie
            signedIn = true
            loadAvatar()
        }
    })

    fun signOut() {
        device.setSecret(null)
        youtube.cookie = null
        signedIn = false
        avatar = null
        playlists = emptyList()
    }

    /** Likes on the phone, and on the account too when signed in. */
    fun toggleLike(song: Song) {
        library.toggleLike(song)
        val liked = library.isLiked(song)
        if (signedIn) quietly { youtube.like(song.id, liked) }
    }

    fun loadPlaylists() {
        if (!signedIn) return
        quietly {
            playlists = youtube.page("FEmusic_liked_playlists").shelves.flatMap { it.items }
                .filter { it.browseId != null }
        }
    }

    fun addToPlaylist(browseId: String, song: Song) = quietly { youtube.addToPlaylist(browseId, song.id) }

    /** Account changes are extras; a failure must not interrupt listening. */
    private fun quietly(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Oxide account: ${e.message}")
            }
        }
    }
}
