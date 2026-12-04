package com.auramusic.app.oxidejam

private val JAM_LINK = Regex("""oxide://join/oxide-[A-Za-z0-9-]{1,34}/?(\?relay=[A-Za-z0-9%._~-]+)?""")

/**
 * Whether a link is worth asking the user about. The Rust side checks the
 * code and relay properly before using them.
 */
fun parsesAsJamLink(link: String) = JAM_LINK.matches(link)
