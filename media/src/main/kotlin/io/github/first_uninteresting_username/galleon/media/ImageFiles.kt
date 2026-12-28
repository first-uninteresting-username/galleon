package io.github.first_uninteresting_username.galleon.media

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.system.Os
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** An image file as it is now, from MediaStore or from another app. */
data class ImageFile(
    /** As received, because access may have been granted to this form only. */
    val uri: Uri,
    /** The usual URI if this is in MediaStore. */
    val mediaUri: Uri?,
    val name: String,
    /** Such as "DCIM/Camera/". Null if unknown. */
    val folder: String?,
    val size: Long,
    /** Seconds since the epoch. */
    val modifiedAt: Long,
) {
    /** Stays the same however another app refers to the file. */
    val key: String get() = (mediaUri ?: uri).toString()
}

class OpenedImage(val stream: InputStream, val mayLackLocation: Boolean)

/** Reads and writes single images. All functions block. */
class ImageFiles(private val context: Context) {
    private val resolver = context.contentResolver

    fun describe(uri: Uri): ImageFile {
        val id = mediaId(uri)
        var name: String? = null
        var folder: String? = null
        val columns = listOfNotNull(
            MediaColumns.DISPLAY_NAME,
            MediaColumns.RELATIVE_PATH.takeIf { id != null },
        )
        resolver.query(uri, columns.toTypedArray(), null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getColumnIndex(MediaColumns.DISPLAY_NAME)
                    .takeIf { it >= 0 }?.let(cursor::getString)
                folder = cursor.getColumnIndex(MediaColumns.RELATIVE_PATH)
                    .takeIf { it >= 0 }?.let(cursor::getString)
            }
        }
        return open(uri, "r").use {
            val stat = Os.fstat(it.fileDescriptor)
            ImageFile(
                uri = uri,
                mediaUri = id?.let { id -> ContentUris.withAppendedId(IMAGES, id) },
                name = name ?: "image",
                folder = folder,
                size = stat.st_size,
                modifiedAt = stat.st_mtime,
            )
        }
    }

    /**
     * Whether an image has disappeared from MediaStore, also under a new ID. The trash doesn't count
     * as deleted. False if that can't be known, but wrong for photos hidden by Storage Scopes and
     * for those on a memory card that was removed.
     */
    fun isDeleted(uri: Uri, name: String, size: Long): Boolean {
        val id = mediaId(uri) ?: return false
        if (!isGranted(READ_MEDIA_IMAGES)) return false
        val query = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaColumns._ID} = ? OR (${MediaColumns.DISPLAY_NAME} = ? AND ${MediaColumns.SIZE} = ?)",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(id.toString(), name, size.toString()),
            )
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return resolver.query(IMAGES, arrayOf(MediaColumns._ID), query, null)
            ?.use { it.count == 0 } == true
    }

    /** Android removes the location from photos unless the app asks for the unchanged file. */
    fun openOriginal(uri: Uri): OpenedImage {
        val isMedia = mediaId(uri) != null
        if (isMedia) {
            try {
                val stream = resolver.openInputStream(MediaStore.setRequireOriginal(uri))
                if (stream != null) return OpenedImage(stream, mayLackLocation = false)
            } catch (_: SecurityException) {
                // The permission is missing. The file can still be read without its location.
            } catch (_: UnsupportedOperationException) {
                // Older versions of Android report it like this.
            }
        }
        val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        return OpenedImage(stream, mayLackLocation = isMedia)
    }

    /** Whether asking for the location makes sense and hasn't been settled. */
    fun shouldRequestLocation(file: ImageFile) = file.mediaUri != null &&
        isGranted(READ_MEDIA_IMAGES) && !isGranted(ACCESS_MEDIA_LOCATION)

    /** Whether the file stays readable after another app's permission for it ends. */
    fun isReadableLater(file: ImageFile) = file.mediaUri != null && isGranted(READ_MEDIA_IMAGES)

    /** Whether [file] can be written, if necessary after a [writeRequest]. */
    fun canBecomeWritable(file: ImageFile) = file.mediaUri != null || context.checkUriPermission(
        file.uri,
        Process.myPid(),
        Process.myUid(),
        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
    ) == PERMISSION_GRANTED

    /** What the user has to confirm before [file] can be written, or null if nothing. */
    fun writeRequest(file: ImageFile): PendingIntent? {
        val mediaUri = file.mediaUri ?: return null
        try {
            open(file.uri, "rw").close()
            return null
        } catch (_: SecurityException) {
            return MediaStore.createWriteRequest(resolver, listOf(mediaUri))
        }
    }

    /** Replaces the contents of [file] and returns its new description. */
    fun overwrite(file: ImageFile, contents: File): ImageFile {
        val descriptor = open(file.uri, "rw")
        return ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
            // Without this, the end of a longer old file would remain after the new one.
            output.channel.truncate(0)
            contents.inputStream().use { it.copyTo(output) }
            output.flush()
            output.fd.sync()
            val stat = Os.fstat(output.fd)
            if (stat.st_size != contents.length()) throw IOException("Not everything was written")
            file.copy(size = stat.st_size, modifiedAt = stat.st_mtime)
        }
    }

    /** Adds a new image. Other apps see it only once it is complete. */
    fun insert(contents: File, name: String, mimeType: String, folder: String?): ImageFile {
        // Android accepts new images only in these two places.
        val allowed = listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
        val target = folder?.takeIf { it.substringBefore('/') in allowed }
            ?: "${Environment.DIRECTORY_PICTURES}/Galleon"
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, mimeType)
            put(MediaColumns.RELATIVE_PATH, target)
            put(MediaColumns.IS_PENDING, 1)
        }
        val collection =
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val inserted = resolver.insert(collection, values) ?: throw IOException("Can't add a file")
        try {
            val output = resolver.openOutputStream(inserted) ?: throw IOException("Can't write")
            output.use { contents.inputStream().use { input -> input.copyTo(it) } }
            val publish = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
            resolver.update(inserted, publish, null, null)
            return describe(ContentUris.withAppendedId(IMAGES, ContentUris.parseId(inserted)))
        } catch (error: Exception) {
            resolver.delete(inserted, null, null)
            throw error
        }
    }

    private fun open(uri: Uri, mode: String): ParcelFileDescriptor =
        resolver.openFileDescriptor(uri, mode) ?: throw FileNotFoundException(uri.toString())

    private fun isGranted(permission: String) =
        context.checkSelfPermission(permission) == PERMISSION_GRANTED

    companion object {
        /** The ID of an image in MediaStore, or null for any other URI. */
        fun mediaId(uri: Uri): Long? {
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
            if (uri.authority != MediaStore.AUTHORITY) return null
            val path = uri.pathSegments
            // Such as external/images/media/123
            if (path.size != 4 || path[1] != "images" || path[2] != "media") return null
            return path[3].toLongOrNull()
        }
    }
}
