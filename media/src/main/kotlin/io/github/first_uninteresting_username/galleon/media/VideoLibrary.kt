package io.github.first_uninteresting_username.galleon.media

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.io.File
import java.io.IOException

/** What is known about a video or sound file besides its contents. */
class FileDetails(
    val name: String?,
    /** Such as "DCIM/Camera/". */
    val folder: String?,
    /** In milliseconds since the epoch. */
    val takenAt: Long?,
)

/** Reads details of videos and adds new ones. All functions block. */
class VideoLibrary(private val context: Context) {
    private val resolver = context.contentResolver

    /** Leaves out what the app that offers the file doesn't tell. */
    fun details(uri: Uri): FileDetails = try {
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            fun <T> read(column: String, get: (Int) -> T): T? =
                cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }?.let(get)
            FileDetails(
                name = read(MediaColumns.DISPLAY_NAME, cursor::getString),
                folder = read(MediaColumns.RELATIVE_PATH, cursor::getString),
                takenAt = read(MediaColumns.DATE_TAKEN, cursor::getLong),
            )
        }
    } catch (_: RuntimeException) {
        // Other apps can answer with any error. Editing works without the details.
        null
    } ?: FileDetails(null, null, null)

    /** Whether Android removes the location from [uri] until the user allows reading it. */
    fun hidesLocation(uri: Uri) =
        isInMediaStore(uri) && context.checkSelfPermission(ACCESS_MEDIA_LOCATION) != PERMISSION_GRANTED

    /** Where the file can be read with its location, if that is allowed. */
    fun withLocation(uri: Uri): Uri =
        if (isInMediaStore(uri) && !hidesLocation(uri)) MediaStore.setRequireOriginal(uri) else uri

    /**
     * Adds a new video, image or sound file. It goes into [folder] if Android allows that. Other apps
     * see it only once it is complete, and nothing remains if this fails.
     */
    fun insert(contents: File, name: String, mimeType: String, folder: String?): Uri {
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val (collection, allowed) = when (mimeType.substringBefore('/')) {
            "video" -> MediaStore.Video.Media.getContentUri(volume) to
                listOf(Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
            "audio" -> MediaStore.Audio.Media.getContentUri(volume) to listOf(Environment.DIRECTORY_MUSIC)
            else -> MediaStore.Images.Media.getContentUri(volume) to
                listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DCIM)
        }
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, mimeType)
            put(
                MediaColumns.RELATIVE_PATH,
                folder?.takeIf { it.substringBefore('/') in allowed } ?: "${allowed.first()}/Galleon",
            )
            put(MediaColumns.IS_PENDING, 1)
        }
        val inserted = resolver.insert(collection, values) ?: throw IOException("Can't add a file")
        try {
            val output = resolver.openOutputStream(inserted) ?: throw IOException("Can't write")
            output.use { contents.inputStream().use { input -> input.copyTo(it) } }
            resolver.update(inserted, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
            return inserted
        } catch (error: Exception) {
            resolver.delete(inserted, null, null)
            throw error
        }
    }

    companion object {
        private fun isInMediaStore(uri: Uri) = uri.scheme == ContentResolver.SCHEME_CONTENT &&
            uri.authority == MediaStore.AUTHORITY && uri.pathSegments.getOrNull(1) in listOf("images", "video")

        /** The ID of a photo or video in MediaStore, or null for any other URI. */
        fun idOf(uri: Uri): Long? =
            if (isInMediaStore(uri)) uri.lastPathSegment?.toLongOrNull() else null
    }
}
