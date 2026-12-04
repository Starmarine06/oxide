package com.auramusic.app.ui.screens

import com.auramusic.innertube.models.PlaylistItem
import com.auramusic.innertube.models.YTItem
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.pages.HomePage

fun isQuickPicks(title: String) = title.contains("quick picks", ignoreCase = true)

/** Playlist ids YouTube Music builds for one listener. */
private val MIX_IDS = listOf("RDTMAK", "RDMM", "RDEM", "RDAMVM")

/**
 * What comes under Speed dial: what's trending for you, then the mixes, then
 * the rest in the order YouTube sent it. Titles are matched in English; the
 * mixes are also known by their ids. [spareMixes] stand in when the account's
 * feed has no mixes shelf of its own.
 */
fun arrangeHomeFeed(
    sections: List<HomePage.Section>,
    spareMixes: List<YTItem>,
    spareTitle: String,
): List<HomePage.Section> {
    fun HomePage.Section.named(word: String) = title.contains(word, ignoreCase = true)

    val trending = sections.filter { it.named("trending") }.let { found ->
        found.firstOrNull { it.named("for you") }
            ?: found.firstOrNull { section -> section.items.all { it is SongItem } }
    }
    val mixes = sections.filter { section ->
        section !== trending && (
            section.title.split(' ').any { it.startsWith("mix", ignoreCase = true) } ||
                section.items.count { item ->
                    item is PlaylistItem && MIX_IDS.any { item.id.startsWith(it) }
                } * 2 > section.items.size
            )
    }.ifEmpty {
        if (spareMixes.isEmpty()) emptyList()
        else listOf(HomePage.Section(spareTitle, null, null, null, spareMixes))
    }

    val quick = sections.firstOrNull { isQuickPicks(it.title) }
    val first = listOfNotNull(quick, trending) + mixes.filter { it !== quick }
    return first + sections.filter { section -> first.none { it === section } }
}
