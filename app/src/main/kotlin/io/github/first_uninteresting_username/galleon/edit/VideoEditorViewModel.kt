package io.github.first_uninteresting_username.galleon.edit

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.first_uninteresting_username.galleon.GalleonApplication
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.editor.video.Clip
import io.github.first_uninteresting_username.galleon.editor.video.Music
import io.github.first_uninteresting_username.galleon.editor.video.VideoDocument
import io.github.first_uninteresting_username.galleon.editor.video.VideoEditorState
import io.github.first_uninteresting_username.galleon.editor.video.VideoHistory
import io.github.first_uninteresting_username.galleon.editor.video.VideoOutput
import io.github.first_uninteresting_username.galleon.editor.video.VideoSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VideoEditorViewModel(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {
    private val app = application as GalleonApplication
    private var isOpened = false

    /** Only the latest version of the draft needs to be written. */
    private val unsaved = Channel<VideoHistory>(Channel.CONFLATED)

    /** The name of the draft, which also tells which save belongs to this editor. */
    private val name: String
        get() = savedState[DRAFT] ?: app.videoDrafts.newName().also { savedState[DRAFT] = it }

    var editor by mutableStateOf<VideoEditorState?>(null)
        private set
    var opened by mutableStateOf<VideoDocument?>(null)
        private set
    var couldNotOpen by mutableStateOf(false)
        private set

    /** The save that this editor started. */
    val save = app.videoSaver.state.map { save -> save?.takeIf { it.owner == name }?.status }

    val exporter get() = app.videoExporter

    /** A message to show once. */
    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    fun open(uris: List<Uri>) {
        if (isOpened) return
        isOpened = true
        viewModelScope.launch {
            val sources = describe(uris)
            if (sources.isEmpty()) {
                couldNotOpen = true
                error = R.string.cannot_open_video
                return@launch
            }
            val isContinued = DRAFT in savedState
            val draft = name
            val unfinished = withContext(Dispatchers.IO) {
                app.videoDrafts.deleteOld()
                releaseOldAccess()
                if (isContinued) app.videoDrafts.load(draft) else null
            }
            val document = VideoDocument(clips = sources.mapIndexed { i, source -> Clip(source, i) })
            opened = document
            editor = VideoEditorState(
                context = app,
                history = unfinished ?: VideoHistory(document),
                scope = viewModelScope,
                onHistoryChange = unsaved::trySend,
            )
            withContext(Dispatchers.IO) {
                try {
                    for (history in unsaved) app.videoDrafts.save(draft, history)
                } finally {
                    // Only cancelled when the editor is closed for good.
                    app.videoDrafts.delete(draft)
                }
            }
        }
    }

    fun addVideos(uris: List<Uri>) {
        viewModelScope.launch {
            uris.forEach(::keepAccess)
            val sources = describe(uris)
            if (sources.isNotEmpty()) editor?.add(sources)
        }
    }

    fun addMusic(uri: Uri) {
        viewModelScope.launch {
            keepAccess(uri)
            val music = withContext(Dispatchers.IO) {
                try {
                    val duration = app.videoFiles.durationOfSound(uri)
                    // Something shorter would have to repeat thousands of times.
                    if (duration < 1000) throw IOException("Too short")
                    Music(uri.toString(), app.videoLibrary.details(uri).name.orEmpty(), duration)
                } catch (failure: IOException) {
                    Log.w("Galleon", "Can't use the music", failure)
                    null
                }
            }
            if (music == null) error = R.string.cannot_open_music else editor?.setMusic(music)
        }
    }

    /** Leaves out what can't be opened, and says so. */
    private suspend fun describe(uris: List<Uri>): List<VideoSource> {
        val found = withContext(Dispatchers.IO) {
            uris.map { uri ->
                // Never read a file path for another app: it could point into Galleon's private files.
                if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@map null
                try {
                    app.videoFiles.describe(uri)
                } catch (failure: IOException) {
                    Log.w("Galleon", "Can't open a video", failure)
                    null
                }
            }
        }
        if (null in found) error = R.string.cannot_open_some_videos
        return found.filterNotNull()
    }

    /** Lets the draft be reopened after Android has closed the app. */
    private fun keepAccess(uri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Not offered for this file. Its access lasts as long as the editor.
        }
    }

    /** Access that was kept for drafts which no longer exist. */
    private fun releaseOldAccess() {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8)
        app.contentResolver.persistedUriPermissions.filter { it.persistedTime < limit }.forEach {
            app.contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun shouldRequestLocation(): Boolean {
        val first = editor?.document?.clips?.first() ?: return false
        return app.videoLibrary.hidesLocation(first.source.uri.toUri())
    }

    fun save(output: VideoOutput) {
        val document = editor?.history?.current ?: return
        if (!app.videoSaver.start(name, document, output)) error = R.string.already_saving
    }

    fun cancelSaving() = app.videoSaver.cancel()

    fun forgetSave() = app.videoSaver.clear()

    fun setWatching(isWatching: Boolean) {
        app.videoSaver.isWatched = isWatching
    }

    private companion object {
        const val DRAFT = "draft"
    }
}
