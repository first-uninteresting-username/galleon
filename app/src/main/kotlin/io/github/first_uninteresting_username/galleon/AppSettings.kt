package io.github.first_uninteresting_username.galleon

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AppSettings(private val store: DataStore<Preferences>) {
    /** An index into the thumbnail sizes of the grid, from small to large. */
    val thumbnailSize: Flow<Int> = store.data.map { it[THUMBNAIL_SIZE] ?: DEFAULT_THUMBNAIL_SIZE }

    suspend fun setThumbnailSize(size: Int) {
        store.edit { it[THUMBNAIL_SIZE] = size }
    }

    companion object {
        const val DEFAULT_THUMBNAIL_SIZE = 4
        private val THUMBNAIL_SIZE = intPreferencesKey("thumbnail_size")
    }
}
