package oxide

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Calls the real YouTube Music service, so it needs a network connection. */
class YouTubeTest {
    @Test
    fun searchRadioAndStream() = runBlocking {
        val youtube = YouTube()
        val songs = youtube.search("hello adele")
        assertTrue(songs.isNotEmpty(), "no search results")
        println(songs.first())
        val radio = youtube.radio(songs.first().id)
        assertTrue(radio.size > 1, "radio returned ${radio.size}")
        println(radio[1])
        println(youtube.stream(radio[1].id).url.take(40))
    }
}
