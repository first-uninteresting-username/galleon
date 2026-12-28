package io.github.first_uninteresting_username.galleon.edit

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.first_uninteresting_username.galleon.GalleonApplication
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.editor.EditHistory
import io.github.first_uninteresting_username.galleon.editor.EditorMode
import io.github.first_uninteresting_username.galleon.editor.EditorState
import io.github.first_uninteresting_username.galleon.editor.NotEnoughMemoryException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SaveKind { Copy, Overwrite, Revert }

class EditorViewModel(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {
    private val app = application as GalleonApplication
    private var isOpened = false

    /** Only the latest version of the draft needs to be written. */
    private val unsaved = Channel<EditHistory>(Channel.CONFLATED)

    var session by mutableStateOf<EditSession?>(null)
        private set
    var editor by mutableStateOf<EditorState?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var couldNotOpen by mutableStateOf(false)
        private set

    /** Set once, when there is nothing left to do here. */
    var result by mutableStateOf<Pair<SaveKind, SavedEdit>?>(null)
        private set

    /** A message to show once. */
    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    fun open(uri: Uri?, startMode: EditorMode) {
        if (isOpened) return
        isOpened = true
        // Never read a file path for another app: it could point into Galleon's private files.
        if (uri == null || uri.scheme != "content") {
            error = R.string.cannot_open_image
            couldNotOpen = true
            return
        }
        viewModelScope.launch {
            val opened = attempt(R.string.cannot_open_image) { app.editRepository.open(uri) }
            if (opened == null) {
                couldNotOpen = true
                return@launch
            }
            val oldDraft = savedState.get<String>(DRAFT)
            val draft = oldDraft ?: app.drafts.newName().also { savedState[DRAFT] = it }
            val unfinished = withContext(Dispatchers.IO) {
                app.drafts.deleteOld()
                oldDraft?.let(app.drafts::load)
            }
            session = opened
            editor = EditorState(
                preview = opened.preview,
                history = unfinished ?: EditHistory(opened.document),
                startMode = startMode,
                onHistoryChange = unsaved::trySend,
            )
            withContext(Dispatchers.IO) {
                try {
                    for (history in unsaved) app.drafts.save(draft, history)
                } finally {
                    // Only cancelled when the editor is closed for good.
                    app.drafts.delete(draft)
                }
            }
        }
    }

    /** What the user must confirm before the file can be written, if anything. */
    suspend fun writeRequest(): PendingIntent? {
        val file = session?.file ?: return null
        return withContext(Dispatchers.IO) {
            try {
                app.imageFiles.writeRequest(file)
            } catch (_: IOException) {
                // Saving will fail for the same reason and report it.
                null
            }
        }
    }

    fun shouldRequestLocation() = session?.let {
        it.preview.mimeType != "image/png" && app.imageFiles.shouldRequestLocation(it.file)
    } == true

    fun save(kind: SaveKind) {
        val session = session ?: return
        val document = editor?.history?.current ?: return
        if (isSaving) return
        isSaving = true
        viewModelScope.launch {
            val saved = attempt(R.string.cannot_save_image) {
                when (kind) {
                    SaveKind.Copy -> app.editRepository.saveCopy(session, document)
                    SaveKind.Overwrite -> app.editRepository.overwrite(session, document)
                    SaveKind.Revert -> app.editRepository.revert(session)
                }
            }
            if (saved != null) result = kind to saved
            isSaving = false
        }
    }

    /** Images come from other apps and can be damaged, missing or too large. */
    private suspend fun <T> attempt(
        @StringRes message: Int,
        action: () -> T,
    ): T? = withContext(Dispatchers.IO) {
        try {
            action()
        } catch (failure: Throwable) {
            Log.w("Galleon", "Editing failed", failure)
            error = when (failure) {
                is NotEnoughMemoryException, is OutOfMemoryError -> R.string.not_enough_memory
                is IOException, is RuntimeException -> message
                else -> throw failure
            }
            null
        }
    }

    private companion object {
        const val DRAFT = "draft"
    }
}
