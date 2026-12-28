package io.github.first_uninteresting_username.galleon.media

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore

/** A photo or video in MediaStore. */
data class MediaItem(
    val id: Long,
    val name: String,
    val mimeType: String,
    val isVideo: Boolean,
    /** When it was taken, or last modified if that is unknown, in milliseconds since the epoch. */
    val takenAt: Long,
    /** Changes whenever the file does. */
    val modifiedAt: Long,
    /** Length in milliseconds. Zero for photos. */
    val duration: Long,
    val albumId: Long,
    val albumName: String?,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    /** In pixels. Zero if Android does not know. */
    val width: Int,
    val height: Int,
    /** The size of the file. */
    val bytes: Long,
) {
    // Change requests reject URIs from the general Files collection.
    val uri: Uri get() = ContentUris.withAppendedId(if (isVideo) VIDEOS else IMAGES, id)
}

internal val IMAGES: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
internal val VIDEOS: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
