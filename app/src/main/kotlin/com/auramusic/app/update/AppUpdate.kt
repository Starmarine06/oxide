package com.auramusic.app.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.auramusic.app.utils.ReleaseAsset
import com.auramusic.app.utils.ReleaseInfo
import com.auramusic.app.utils.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.net.URL

/** Downloads a new version inside the app and hands it to Android's installer. */
object AppUpdate {
    data class State(
        /** The newer version on offer, or null when there is nothing to show. */
        val release: ReleaseInfo? = null,
        /** 0 to 1 while downloading, otherwise null. */
        val progress: Float? = null,
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Shows the card for [release], if there is a file in it for this phone. */
    fun offer(release: ReleaseInfo) {
        if (Updater.assetForThisPhone(release) == null) return
        _state.update { if (it.progress != null) it else State(release) }
    }

    fun dismiss() {
        _state.update { if (it.progress != null) it else State() }
    }

    fun install(context: Context) {
        val release = _state.value.release ?: return
        val asset = Updater.assetForThisPhone(release) ?: return
        if (_state.value.progress != null) return
        _state.update { it.copy(progress = 0f, failed = false) }
        val app = context.applicationContext
        scope.launch {
            runCatching { open(app, download(app, release.versionName, asset)) }
                .onSuccess { _state.update { it.copy(progress = null) } }
                .onFailure { error ->
                    Timber.w(error, "Could not update to ${release.versionName}")
                    _state.update { it.copy(progress = null, failed = true) }
                }
        }
    }

    private fun CoroutineScope.download(context: Context, version: String, asset: ReleaseAsset): File {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(folder, "Oxide-$version.apk")
        // Already fetched, for example when Android first asked to allow installs.
        if (file.length() == asset.size) return file
        folder.listFiles()?.forEach { it.delete() }

        val part = File(folder, "${file.name}.part")
        val connection = URL(asset.downloadUrl).openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 30_000
        }
        connection.getInputStream().use { input ->
            part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    val progress = (done.toFloat() / asset.size).coerceIn(0f, 1f)
                    _state.update { it.copy(progress = progress) }
                }
            }
        }
        check(part.length() == asset.size) { "Download stopped early: ${part.length()} of ${asset.size} bytes" }
        check(part.renameTo(file)) { "Could not save the download" }
        return file
    }

    /** Android checks the signature and asks the user before installing. */
    private fun open(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }
}
