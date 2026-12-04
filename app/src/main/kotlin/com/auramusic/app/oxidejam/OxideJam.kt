package com.auramusic.app.oxidejam

import timber.log.Timber

/**
 * The two doors into the Rust Jam library (`oxide-jam-android`). Requests go
 * in as JSON; [next] waits for the next thing the player or screen should do.
 */
object OxideJam {
    val available: Boolean = runCatching { System.loadLibrary("oxide_jam_android") }
        .onFailure { Timber.tag("OxideJam").e(it, "Jam library missing") }
        .isSuccess

    external fun call(request: String)

    external fun next(timeoutMs: Long): String?
}
