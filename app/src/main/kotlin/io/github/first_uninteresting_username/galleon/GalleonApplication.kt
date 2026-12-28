package io.github.first_uninteresting_username.galleon

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import coil3.ImageLoader
import coil3.SingletonImageLoader
import io.github.first_uninteresting_username.galleon.edit.Drafts
import io.github.first_uninteresting_username.galleon.edit.EditRepository
import io.github.first_uninteresting_username.galleon.edit.EditStore
import io.github.first_uninteresting_username.galleon.media.ImageFiles
import io.github.first_uninteresting_username.galleon.media.MediaRepository
import io.github.first_uninteresting_username.galleon.media.SimilarPhotos
import io.github.first_uninteresting_username.galleon.ui.ThumbnailFetcher

private val Context.preferences by preferencesDataStore("settings")

class GalleonApplication : Application(), SingletonImageLoader.Factory {
    val mediaRepository by lazy { MediaRepository(contentResolver) }
    val similarPhotos by lazy {
        SimilarPhotos(contentResolver, cacheDir.resolve("signatures"))
    }
    val imageFiles by lazy { ImageFiles(this) }
    val editRepository by lazy {
        EditRepository(this, imageFiles, EditStore(filesDir.resolve("edits")))
    }
    val drafts by lazy { Drafts(noBackupFilesDir.resolve("drafts")) }
    val settings by lazy { AppSettings(preferences) }

    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components { add(ThumbnailFetcher.Factory(contentResolver)) }
        .build()
}
