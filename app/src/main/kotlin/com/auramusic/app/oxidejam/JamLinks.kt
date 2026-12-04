package com.auramusic.app.oxidejam

private val JAM_LINK = Regex("""oxide://join/oxide-[A-Za-z0-9-]{1,34}/?(\?relay=[A-Za-z0-9%._~-]+)?""")

/**
 * Whether a link is worth asking the user about. The Rust side checks the
 * code and relay properly before using them.
 */
fun parsesAsJamLink(link: String) = JAM_LINK.matches(link)

private const val PAIR_PAGE = "https://starmarine06.github.io/oxide/pair/#"
private val PAIR_LINK = Regex("""oxide://pair/oxide-h-[0-9a-f]{24}\.[0-9a-f]{64}(\?relay=[A-Za-z0-9%._~-]+)?""")

/** The pairing link in what was opened, the web page's or the app's own. */
fun pairLink(url: String): String? {
    val link = if (url.startsWith(PAIR_PAGE)) "oxide://pair/" + url.removePrefix(PAIR_PAGE) else url
    return link.takeIf { PAIR_LINK.matches(it) }
}
