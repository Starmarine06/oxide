package oxide

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Calls the real services, so it needs a network connection. */
class YouTubeTest {
    private val youtube = YouTube()

    @Test
    fun searchRadioStreamAndLyrics() = runBlocking {
        val song = youtube.search("hello adele").first().song!!
        val radio = youtube.radio(song.id)
        assertTrue(radio.size > 1, "radio returned ${radio.size}")
        println("OUT " + youtube.stream(radio[1].id).url.take(40))
        val lines = Lyrics().find(song)
        println("OUT lyrics ${lines.size} ${lines.firstOrNull()}")
        assertTrue(lines.isNotEmpty())
    }

    @Test
    fun video() = runBlocking {
        println("OUT video " + youtube.video("dQw4w9WgXcQ").url.take(60))
    }

    @Test
    fun homeAndCollections() = runBlocking {
        val home = youtube.page(YouTube.HOME)
        home.shelves.forEach { println("OUT HOME ${it.title}: ${it.items.size} ${it.items.first()}") }
        assertTrue(home.shelves.isNotEmpty())
        for (filter in listOf(Filter.ALBUMS, Filter.ARTISTS, Filter.PLAYLISTS)) {
            val found = youtube.search("adele", filter)
            assertTrue(found.isNotEmpty(), "no $filter")
            val page = youtube.page(found.first().browseId!!)
            println("OUT $filter ${found.first().title} -> '${page.title}' / '${page.subtitle}' art=${page.artwork != null}")
            page.shelves.forEach { println("OUT    ${it.title}: ${it.items.size} ${it.items.first()}") }
            assertTrue(page.shelves.isNotEmpty(), "$filter page empty")
        }
    }
}
