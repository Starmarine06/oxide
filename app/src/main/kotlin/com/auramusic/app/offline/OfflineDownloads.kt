package com.auramusic.app.offline

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.auramusic.app.db.MusicDatabase
import com.auramusic.app.db.entities.LyricsEntity
import com.auramusic.app.db.entities.PlaylistEntity
import com.auramusic.app.db.entities.PlaylistSongMap
import com.auramusic.app.lyrics.LyricsHelper
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.models.toMediaMetadata
import com.auramusic.app.playback.ExoDownloadService
import com.auramusic.app.ui.utils.resize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.net.URL
import java.time.LocalDateTime

object OfflineDownloads {
    /**
     * Download a YouTube playlist and keep it as a playlist, so it can be
     * opened as one with no connection. Doing it twice adds only new songs.
     */
    suspend fun playlist(
        context: Context,
        database: MusicDatabase,
        browseId: String,
        name: String,
        cover: String?,
        songs: List<MediaMetadata>,
    ) = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext
        val saved = database.playlistByBrowseId(browseId).first()?.playlist
        val playlist = saved ?: PlaylistEntity(
            name = name,
            browseId = browseId,
            thumbnailUrl = cover,
            isEditable = false,
            bookmarkedAt = LocalDateTime.now(),
            remoteSongCount = songs.size,
        )
        val there = database.playlistSongs(playlist.id).first().map { it.map.songId }.toSet()
        database.transaction {
            if (saved == null) insert(playlist)
            var position = there.size
            songs.distinctBy { it.id }.forEach { song ->
                insert(song)
                if (song.id !in there) {
                    insert(
                        PlaylistSongMap(
                            songId = song.id,
                            playlistId = playlist.id,
                            position = position++,
                            setVideoId = song.setVideoId,
                        ),
                    )
                }
            }
        }
        songs.forEach { song ->
            DownloadService.sendAddDownload(
                context,
                ExoDownloadService::class.java,
                DownloadRequest.Builder(song.id, song.id.toUri())
                    .setCustomCacheKey(song.id)
                    .setData(song.title.toByteArray())
                    .build(),
                false,
            )
        }
    }

    /** One at a time: a new lyrics search cancels the one before it. */
    private val oneAtATime = Mutex()

    /** Save the cover and the lyrics of a finished download next to it. */
    suspend fun keepExtras(context: Context, database: MusicDatabase, lyrics: LyricsHelper, id: String) =
        withContext(Dispatchers.IO) { oneAtATime.withLock {
            val song = database.song(id).first() ?: return@withLock

            runCatching {
                val url = song.song.thumbnailUrl?.takeIf { it.startsWith("http") } ?: return@runCatching
                val file = File(context.filesDir, "covers/$id.jpg")
                file.parentFile?.mkdirs()
                val part = File(file.path + ".part")
                URL(url.resize(544, 544)).openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
                if (part.renameTo(file)) {
                    // Read again: the download flag may have been written meanwhile.
                    database.song(id).first()?.let { fresh ->
                        database.update(fresh.song.copy(thumbnailUrl = file.toUri().toString()))
                    }
                }
            }.onFailure { Timber.w(it, "Could not keep the cover of $id") }

            runCatching {
                if (database.lyrics(id).first() != null) return@runCatching
                val found = lyrics.getLyrics(song.toMediaMetadata())
                // "Not found" is not kept, so it is looked for again later.
                if (found.lyrics != LyricsEntity.LYRICS_NOT_FOUND) {
                    database.query { upsert(LyricsEntity(id, found.lyrics, found.provider)) }
                }
            }.onFailure { Timber.w(it, "Could not keep the lyrics of $id") }
        } }
}
