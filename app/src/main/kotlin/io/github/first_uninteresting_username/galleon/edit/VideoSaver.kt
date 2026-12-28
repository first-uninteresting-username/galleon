package io.github.first_uninteresting_username.galleon.edit

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.util.Log
import androidx.core.net.toUri
import io.github.first_uninteresting_username.galleon.editor.video.VideoDocument
import io.github.first_uninteresting_username.galleon.editor.video.VideoExporter
import io.github.first_uninteresting_username.galleon.editor.video.VideoFiles
import io.github.first_uninteresting_username.galleon.editor.video.VideoOutput
import io.github.first_uninteresting_username.galleon.media.VideoLibrary
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** The latest save, started by the editor named [owner]. */
data class VideoSave(val owner: String, val status: Status) {
    sealed interface Status

    data class Running(val progress: Float) : Status

    data class Done(val uri: Uri, val mimeType: String, val lacksLocation: Boolean) : Status

    data class Failed(val needsSpace: Boolean) : Status

    data object Cancelled : Status
}

/**
 * Saves one video at a time, whether or not its editor is still open. [VideoSaveService] keeps the
 * app running meanwhile. Use from the main thread.
 */
class VideoSaver(
    private val context: Context,
    private val exporter: VideoExporter,
    private val files: VideoFiles,
    private val library: VideoLibrary,
    private val directory: File,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableState = MutableStateFlow<VideoSave?>(null)
    private var job: Job? = null

    val state: StateFlow<VideoSave?> = mutableState.asStateFlow()

    /** Whether an editor shows how the save goes, so that no notification has to. */
    var isWatched = false

    /** Returns false if another video is still being saved. */
    fun start(owner: String, document: VideoDocument, output: VideoOutput): Boolean {
        if (mutableState.value?.status is VideoSave.Running) return false
        mutableState.value = VideoSave(owner, VideoSave.Running(0f))
        startService(document)
        job = scope.launch {
            val status = try {
                save(document, output) { progress ->
                    mutableState.value = VideoSave(owner, VideoSave.Running(progress))
                }
            } catch (_: CancellationException) {
                VideoSave.Cancelled
            } catch (_: NotEnoughSpaceException) {
                VideoSave.Failed(needsSpace = true)
            } catch (error: Exception) {
                // Encoders and other apps' files can fail in many ways.
                Log.w("Galleon", "Saving a video failed", error)
                VideoSave.Failed(needsSpace = false)
            }
            mutableState.value = VideoSave(owner, status)
        }
        return true
    }

    fun cancel() {
        job?.cancel()
    }

    /** Forgets the end of a save once it has been shown. */
    fun clear() {
        if (mutableState.value?.status !is VideoSave.Running) mutableState.value = null
    }

    private fun startService(document: VideoDocument) {
        val intent = Intent(context, VideoSaveService::class.java)
        val uris = (document.clips.map { it.source.uri } + listOfNotNull(document.music?.uri))
            .distinct().map(String::toUri)
        // Passes on the access to files of other apps, which would otherwise end with the editor.
        val sharing = Intent(intent).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        sharing.clipData = ClipData.newRawUri(null, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        try {
            context.startForegroundService(sharing)
        } catch (_: SecurityException) {
            // Some access can't be passed on. It lasts at least as long as the editor is open.
            context.startForegroundService(intent)
        }
    }

    private suspend fun save(
        document: VideoDocument,
        output: VideoOutput,
        onProgress: (Float) -> Unit,
    ): VideoSave.Done {
        val source = document.clips.first().source.uri.toUri()
        val temporary = File(directory, "result.${output.kind.extension}")
        try {
            val (details, location) = withContext(Dispatchers.IO) {
                // Whatever is left was interrupted when Android closed the app.
                directory.deleteRecursively()
                directory.mkdirs()
                // The result exists twice while it is copied to its place.
                val needed = exporter.estimate(document, output) * 5 / 2 + SPARE_BYTES
                if (freeSpace() < needed) throw NotEnoughSpaceException()
                val location = try {
                    files.origin(library.withLocation(source)).location
                } catch (_: IOException) {
                    null
                }
                library.details(source) to location
            }
            exporter.export(document, output, temporary, details.takenAt, location) { progress ->
                scope.launch { if (job?.isActive == true) onProgress(progress) }
            }
            val name = details.name.orEmpty().substringBeforeLast('.').removeSuffix(SUFFIX).ifEmpty { "video" }
            val uri = runInterruptible(Dispatchers.IO) {
                library.insert(
                    temporary,
                    "$name$SUFFIX.${output.kind.extension}",
                    output.kind.mimeType,
                    details.folder,
                )
            }
            val isVideo = output.kind.mimeType.startsWith("video/")
            return VideoSave.Done(uri, output.kind.mimeType, isVideo && library.hidesLocation(source))
        } finally {
            temporary.delete()
        }
    }

    /** Includes what other apps have cached, which Android removes when space is needed. */
    private fun freeSpace(): Long {
        val storage = context.getSystemService(StorageManager::class.java)
        return storage.getAllocatableBytes(storage.getUuidForPath(directory))
    }

    private class NotEnoughSpaceException : IOException()

    private companion object {
        const val SUFFIX = "-edited"
        const val SPARE_BYTES = 50_000_000L
    }
}
