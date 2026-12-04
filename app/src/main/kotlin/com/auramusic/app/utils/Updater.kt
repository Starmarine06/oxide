/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.utils

import com.auramusic.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val description: String,
    val releaseDate: String,
    val assets: List<ReleaseAsset>
)

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
    val architecture: String,
    val variant: String
)

/**
 * Finds new versions of the Android app. It shares a repository with desktop
 * Oxide, so only releases tagged `android-vX.Y.Z` count here.
 */
object Updater {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    var lastCheckTime = -1L
        private set

    private var cachedReleaseInfo: ReleaseInfo? = null
    private var cachedAllReleases: List<ReleaseInfo> = emptyList()

    private const val CHECK_INTERVAL_MILLIS = 2 * 60 * 60 * 1000L // 2 hours
    private const val RELEASES = "https://api.github.com/repos/Starmarine06/oxide/releases?per_page=100"
    const val TAG_PREFIX = "android-v"

    /** The published file for one processor type, for example Oxide-android-arm64.apk. */
    private val APK_NAME = Regex("""Oxide-android-([a-z0-9_]+)\.apk""")

    /** Returns 1 if v1 is newer than v2, -1 if older, 0 if the same. */
    fun compareVersions(v1: String, v2: String): Int {
        fun parts(version: String) =
            (Regex("""\d+(\.\d+)*""").find(version)?.value ?: "0").split(".").map { it.toIntOrNull() ?: 0 }
        val a = parts(v1)
        val b = parts(v2)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
            if (difference != 0) return if (difference > 0) 1 else -1
        }
        return 0
    }

    fun isUpdateAvailable(currentVersion: String, latestVersion: String): Boolean =
        compareVersions(latestVersion, currentVersion) > 0

    /** Android releases only, newest version first, whatever order they were published in. */
    internal fun androidReleases(all: List<ReleaseInfo>): List<ReleaseInfo> =
        all.filter { it.tagName.startsWith(TAG_PREFIX) }
            .map { it.copy(versionName = it.tagName.removePrefix(TAG_PREFIX)) }
            .sortedWith { a, b -> compareVersions(b.versionName, a.versionName) }

    private fun parse(body: String): List<ReleaseInfo> {
        val array = JSONArray(body)
        return (0 until array.length()).map { array.getJSONObject(it) }
            .filterNot { it.optBoolean("draft") }
            .map { release ->
                val assets = release.getJSONArray("assets")
                ReleaseInfo(
                    tagName = release.getString("tag_name"),
                    versionName = release.optString("name"),
                    description = release.optString("body"),
                    releaseDate = release.optString("published_at"),
                    assets = (0 until assets.length()).map { assets.getJSONObject(it) }.mapNotNull { asset ->
                        val name = asset.getString("name")
                        val arch = APK_NAME.matchEntire(name)?.groupValues?.get(1) ?: return@mapNotNull null
                        ReleaseAsset(name, asset.getString("browser_download_url"), asset.getLong("size"), arch, "standalone")
                    },
                )
            }
    }

    suspend fun getAllReleases(forceRefresh: Boolean = false): Result<List<ReleaseInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (cachedAllReleases.isNotEmpty() && !forceRefresh) return@runCatching cachedAllReleases
                client.newCall(Request.Builder().url(RELEASES).build()).execute().use { response ->
                    check(response.isSuccessful) { "GitHub answered ${response.code}. Please try again later." }
                    androidReleases(parse(response.body?.string().orEmpty()))
                }.also { cachedAllReleases = it }
            }
        }

    suspend fun getLatestRelease(forceRefresh: Boolean = false): Result<ReleaseInfo> {
        cachedReleaseInfo?.takeUnless { forceRefresh }?.let { return Result.success(it) }
        return getAllReleases(forceRefresh = true).mapCatching { releases ->
            val newest = checkNotNull(releases.firstOrNull()) { "No Android release yet." }
            cachedReleaseInfo = newest
            lastCheckTime = System.currentTimeMillis()
            newest
        }
    }

    /** The file that fits this phone. The two choices are kept for older callers and ignored. */
    @Suppress("UNUSED_PARAMETER")
    fun getDownloadUrlForCurrentVariant(
        releaseInfo: ReleaseInfo,
        preferredVariant: String? = null,
        preferredArchitecture: String? = null,
    ): String? = assetForThisPhone(releaseInfo)?.downloadUrl

    fun assetForThisPhone(releaseInfo: ReleaseInfo): ReleaseAsset? =
        releaseInfo.assets.find { it.architecture == BuildConfig.ARCHITECTURE }

    /** The newest release and whether it is newer than the app that is running. */
    suspend fun checkForUpdate(forceRefresh: Boolean = false): Result<Pair<ReleaseInfo?, Boolean>> {
        val stale = System.currentTimeMillis() - lastCheckTime > CHECK_INTERVAL_MILLIS
        return getLatestRelease(forceRefresh || stale).map {
            it to isUpdateAvailable(BuildConfig.VERSION_NAME, it.versionName)
        }
    }

    fun getCachedLatestRelease(): ReleaseInfo? = cachedReleaseInfo
}
