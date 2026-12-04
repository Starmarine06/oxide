package com.auramusic.app.offline

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.auramusic.app.db.MusicDatabase
import com.auramusic.app.db.entities.ArtistEntity
import com.auramusic.app.db.entities.SongArtistMap
import com.auramusic.app.db.entities.SongEntity
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime

/**
 * Music brought in from the phone. Each file is copied into the app, so it
 * stays playable if the original is moved and no storage permission is needed.
 */
object OfflineLibrary {
    /** Never 11 characters long, so it can't pass for a YouTube id. */
    private const val PREFIX = "local_"
    private const val FOLDER = "offline"

    fun isImported(id: String) = id.startsWith(PREFIX)

    fun file(context: Context, id: String) = File(File(context.filesDir, FOLDER), id)

    private fun art(context: Context, id: String) = File(File(context.filesDir, FOLDER), "$id.art")

    /** The audio files in a chosen folder and the folders inside it. */
    fun audioIn(context: Context, tree: Uri): List<Uri> {
        val found = mutableListOf<Uri>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE)
        while (folders.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst())
            context.contentResolver.query(children, columns, null, null, null)?.use {
                while (it.moveToNext()) {
                    val id = it.getString(0)
                    val type = it.getString(1).orEmpty()
                    if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                        folders.add(id)
                    } else if (type.startsWith("audio/")) {
                        found.add(DocumentsContract.buildDocumentUriUsingTree(tree, id))
                    }
                }
            }
        }
        return found
    }

    /** Copy the files in and list them. Returns how many couldn't be read. */
    fun import(context: Context, database: MusicDatabase, files: List<Uri>): Int =
        files.count { uri ->
            runCatching { importOne(context, database, uri) }
                .onFailure { Timber.w(it, "can't import %s", uri) }
                .isFailure
        }

    private fun importOne(context: Context, database: MusicDatabase, uri: Uri) {
        val (name, size) = context.contentResolver.query(uri, null, null, null, null)?.use {
            if (!it.moveToFirst()) return@use null
            val nameColumn = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeColumn = it.getColumnIndex(OpenableColumns.SIZE)
            it.getString(nameColumn) to it.getLong(sizeColumn)
        } ?: error("no details")

        // The same file again gets the same id, so it isn't listed twice.
        val id = PREFIX + MessageDigest.getInstance("SHA-1")
            .digest("$name:$size".toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
        val target = file(context, id)
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                part.outputStream().use { input.copyTo(it) }
            }
            check(part.renameTo(target)) { "can't save" }
        } finally {
            part.delete()
        }

        val tags = MediaMetadataRetriever()
        try {
            tags.setDataSource(target.path)
            fun tag(key: Int) = tags.extractMetadata(key)?.takeIf { it.isNotBlank() }
            check(tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null) { "no sound in it" }
            val picture = tags.embeddedPicture?.let { bytes ->
                art(context, id).apply { writeBytes(bytes) }
            }
            val artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val song = SongEntity(
                id = id,
                title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name.substringBeforeLast('.'),
                duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    ?.let { (it / 1000).toInt() } ?: -1,
                thumbnailUrl = picture?.let { Uri.fromFile(it).toString() },
                albumName = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                dateDownload = LocalDateTime.now(),
                isLocal = true,
            )
            database.transaction {
                if (insert(song) != -1L && artist != null) {
                    val entry = ArtistEntity(id = ArtistEntity.generateArtistId(), name = artist, isLocal = true)
                    insert(entry)
                    insert(SongArtistMap(songId = id, artistId = entry.id, position = 0))
                }
            }
        } catch (e: Exception) {
            target.delete()
            art(context, id).delete()
            throw e
        } finally {
            tags.release()
        }
    }

    /** Takes out the app's copy. The file it was imported from is untouched. */
    fun remove(context: Context, database: MusicDatabase, song: SongEntity) {
        database.transaction { delete(song) }
        file(context, song.id).delete()
        art(context, song.id).delete()
    }
}
