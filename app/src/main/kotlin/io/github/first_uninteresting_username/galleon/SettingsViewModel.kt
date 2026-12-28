package io.github.first_uninteresting_username.galleon

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.first_uninteresting_username.galleon.edit.KeptOriginals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val edits = (application as GalleonApplication).editRepository

    private val _originals = MutableStateFlow<KeptOriginals?>(null)

    /** Null until they have been counted. */
    val originals = _originals.asStateFlow()

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { _originals.value = edits.keptOriginals() }
    }

    fun deleteOriginals(onlyUnused: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            edits.deleteOriginals(onlyUnused)
            _originals.value = edits.keptOriginals()
        }
    }
}
