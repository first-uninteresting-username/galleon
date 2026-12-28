package io.github.first_uninteresting_username.galleon

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.first_uninteresting_username.galleon.media.Library
import io.github.first_uninteresting_username.galleon.media.MediaAccess
import io.github.first_uninteresting_username.galleon.media.SimilarState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GalleonApplication
    val repository = app.mediaRepository

    private val _access = MutableStateFlow(MediaAccess.current(app))
    val access = _access.asStateFlow()

    private val refreshes = MutableStateFlow(0)

    /** Null until the first query finishes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val library: StateFlow<Library?> = refreshes
        .flatMapLatest { repository.library() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Searches only while it is shown. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val similar: StateFlow<SimilarState> = library
        .filterNotNull()
        .map { it.items }
        .distinctUntilChanged()
        .flatMapLatest(app.similarPhotos::find)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SimilarState.Scanning(0, 0))

    val thumbnailSize: StateFlow<Int> = app.settings.thumbnailSize
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.DEFAULT_THUMBNAIL_SIZE)

    /** The item last shown in the viewer, so that the grid can return to it. */
    var lastViewedId: Long? = null

    /** Android does not report permission changes, so this runs whenever the app returns. */
    fun refresh() {
        _access.value = MediaAccess.current(app)
        refreshes.value++
    }

    fun setThumbnailSize(size: Int) {
        viewModelScope.launch { app.settings.setThumbnailSize(size) }
    }
}
