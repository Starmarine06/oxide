package com.auramusic.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private fun release(tag: String) = ReleaseInfo(tag, "", "", "", emptyList())

    @Test
    fun desktopReleasesAreIgnoredAndTheHighestAndroidVersionWins() {
        val found = Updater.androidReleases(
            listOf(release("v9.0.0"), release("android-v3.2.0"), release("android-v3.10.0"), release("android-v3.9.1")),
        )
        assertEquals(listOf("3.10.0", "3.9.1", "3.2.0"), found.map { it.versionName })
    }

    @Test
    fun onlyAHigherVersionIsAnUpdate() {
        assertTrue(Updater.isUpdateAvailable("3.2.0", "3.2.1"))
        assertTrue(Updater.isUpdateAvailable("3.9.0", "3.10.0"))
        assertFalse(Updater.isUpdateAvailable("3.2.0", "3.2"))
        assertFalse(Updater.isUpdateAvailable("3.2.1", "3.2.0"))
    }
}
