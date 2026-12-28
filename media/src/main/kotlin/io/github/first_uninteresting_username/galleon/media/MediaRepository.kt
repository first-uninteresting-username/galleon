package io.github.first_uninteresting_username.galleon.media

import android.app.PendingIntent
import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transform

/** A change that Android asks the user to confirm. */
enum class MediaChange { Trash, Restore, Delete, Favorite, Unfavorite }

/** Reads and changes MediaStore, which stays the only record of the library. */
class MediaRepository(private val resolver: ContentResolver) {

    /** The library now, and again whenever this or another app changes it. */
    fun library(): Flow<Library> = changes()
        .onStart { emit(Unit) }
        // Copying many files reports many changes. Those that arrive during a query become one.
        .conflate()
        .transform {
            emit(Library(query()))
            delay(REFRESH_INTERVAL_MS)
        }
        .flowOn(Dispatchers.IO)

    /**
     * Requests for the user to confirm [change]. There is more than one if [uris] exceeds what
     * Android accepts at once.
     */
    fun requests(change: MediaChange, uris: List<Uri>): List<PendingIntent> =
        uris.chunked(MAX_URIS_PER_REQUEST).map { chunk ->
            when (change) {
                MediaChange.Trash -> MediaStore.createTrashRequest(resolver, chunk, true)
                MediaChange.Restore -> MediaStore.createTrashRequest(resolver, chunk, false)
                MediaChange.Delete -> MediaStore.createDeleteRequest(resolver, chunk)
                MediaChange.Favorite -> MediaStore.createFavoriteRequest(resolver, chunk, true)
                MediaChange.Unfavorite -> MediaStore.createFavoriteRequest(resolver, chunk, false)
            }
        }

    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(IMAGES, true, observer)
        resolver.registerContentObserver(VIDEOS, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    private fun query(): List<MediaItem> {
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${FileColumns.MEDIA_TYPE} IN " +
                    "(${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})",
            )
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val items = mutableListOf<MediaItem>()
        resolver.query(FILES, PROJECTION, args, null)?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(FileColumns._ID)
            val name = cursor.getColumnIndexOrThrow(FileColumns.DISPLAY_NAME)
            val mimeType = cursor.getColumnIndexOrThrow(FileColumns.MIME_TYPE)
            val mediaType = cursor.getColumnIndexOrThrow(FileColumns.MEDIA_TYPE)
            val taken = cursor.getColumnIndexOrThrow(FileColumns.DATE_TAKEN)
            val modified = cursor.getColumnIndexOrThrow(FileColumns.DATE_MODIFIED)
            val duration = cursor.getColumnIndexOrThrow(FileColumns.DURATION)
            val albumId = cursor.getColumnIndexOrThrow(FileColumns.BUCKET_ID)
            val albumName = cursor.getColumnIndexOrThrow(FileColumns.BUCKET_DISPLAY_NAME)
            val favorite = cursor.getColumnIndexOrThrow(FileColumns.IS_FAVORITE)
            val trashed = cursor.getColumnIndexOrThrow(FileColumns.IS_TRASHED)
            val width = cursor.getColumnIndexOrThrow(FileColumns.WIDTH)
            val height = cursor.getColumnIndexOrThrow(FileColumns.HEIGHT)
            val bytes = cursor.getColumnIndexOrThrow(FileColumns.SIZE)
            while (cursor.moveToNext()) {
                val isVideo = cursor.getInt(mediaType) == FileColumns.MEDIA_TYPE_VIDEO
                items += MediaItem(
                    id = cursor.getLong(id),
                    name = cursor.getString(name).orEmpty(),
                    mimeType = cursor.getString(mimeType) ?: if (isVideo) "video/*" else "image/*",
                    isVideo = isVideo,
                    takenAt = if (cursor.isNull(taken)) {
                        cursor.getLong(modified) * 1000
                    } else {
                        cursor.getLong(taken)
                    },
                    modifiedAt = cursor.getLong(modified),
                    duration = cursor.getLong(duration),
                    albumId = cursor.getLong(albumId),
                    albumName = cursor.getString(albumName),
                    isFavorite = cursor.getInt(favorite) != 0,
                    isTrashed = cursor.getInt(trashed) != 0,
                    width = cursor.getInt(width),
                    height = cursor.getInt(height),
                    bytes = cursor.getLong(bytes),
                )
            }
        }
        items.sortWith(compareByDescending(MediaItem::takenAt).thenByDescending(MediaItem::id))
        return items
    }

    private companion object {
        const val MAX_URIS_PER_REQUEST = 2000
        const val REFRESH_INTERVAL_MS = 300L

        val FILES: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

        val PROJECTION = arrayOf(
            FileColumns._ID,
            FileColumns.DISPLAY_NAME,
            FileColumns.MIME_TYPE,
            FileColumns.MEDIA_TYPE,
            FileColumns.DATE_TAKEN,
            FileColumns.DATE_MODIFIED,
            FileColumns.DURATION,
            FileColumns.BUCKET_ID,
            FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.IS_FAVORITE,
            FileColumns.IS_TRASHED,
            FileColumns.WIDTH,
            FileColumns.HEIGHT,
            FileColumns.SIZE,
        )
    }
}
