package io.github.first_uninteresting_username.galleon.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.util.Size
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SimilarState {
    data class Scanning(val done: Int, val total: Int) : SimilarState

    /** Each group has at least two photos and starts with the one that seems best to keep. */
    data class Found(val groups: List<List<MediaItem>>) : SimilarState
}

/**
 * Finds photos that look nearly the same. What was learned about each photo is kept in [cache], so
 * only new and changed photos are read again.
 */
class SimilarPhotos(private val resolver: ContentResolver, private val cache: File) {
    private val mutex = Mutex()
    private var known: MutableMap<Long, Known>? = null

    private class Known(val modifiedAt: Long, val signature: Signature)

    /** [items] are newest first, and so are the groups. */
    fun find(items: List<MediaItem>): Flow<SimilarState> = flow {
        val photos = items.filterNot(MediaItem::isVideo)
        mutex.withLock {
            val known = known ?: load().also { known = it }
            val unread = photos.filter { known[it.id]?.modifiedAt != it.modifiedAt }
            var done = photos.size - unread.size
            for (batch in unread.chunked(BATCH)) {
                emit(SimilarState.Scanning(done, photos.size))
                for ((item, signature) in batch.zip(read(batch))) {
                    if (signature != null) known[item.id] = Known(item.modifiedAt, signature)
                }
                done += batch.size
                // Kept even if the user leaves before the end.
                if (done / SAVE_INTERVAL != (done - batch.size) / SAVE_INTERVAL) save(known)
            }
            val removed = known.keys.retainAll(photos.mapTo(HashSet()) { it.id })
            if (unread.isNotEmpty() || removed) save(known)
            val signatures = photos.map { photo ->
                known[photo.id]?.takeIf { it.modifiedAt == photo.modifiedAt }?.signature
            }
            emit(SimilarState.Found(groupSimilar(photos, signatures)))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun read(items: List<MediaItem>): List<Signature?> = coroutineScope {
        items.map { async { read(it) } }.awaitAll()
    }

    /** Null for damaged files. */
    private fun read(item: MediaItem): Signature? = try {
        val bitmap = resolver.loadThumbnail(item.uri, Size(THUMBNAIL, THUMBNAIL), null)
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val pixels = IntArray(readable.width * readable.height)
        readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
        Signature.of(pixels, readable.width, readable.height)
    } catch (_: IOException) {
        null
    }

    private fun load(): MutableMap<Long, Known> {
        val loaded = HashMap<Long, Known>()
        try {
            DataInputStream(cache.inputStream().buffered()).use { input ->
                if (input.readInt() != VERSION) return loaded
                repeat(input.readInt()) {
                    val id = input.readLong()
                    val modifiedAt = input.readLong()
                    val signature = Signature(
                        red = input.readInt(),
                        green = input.readInt(),
                        blue = input.readInt(),
                        aspectRatio = input.readFloat(),
                        grid = ByteArray(Signature.GRID * Signature.GRID).also(input::readFully),
                    )
                    loaded[id] = Known(modifiedAt, signature)
                }
            }
        } catch (_: IOException) {
            // Missing or damaged. Whatever could not be loaded is read from the photos again.
        }
        return loaded
    }

    private fun save(known: Map<Long, Known>) {
        try {
            val new = File(cache.path + ".new")
            DataOutputStream(new.outputStream().buffered()).use { output ->
                output.writeInt(VERSION)
                output.writeInt(known.size)
                for ((id, value) in known) {
                    output.writeLong(id)
                    output.writeLong(value.modifiedAt)
                    output.writeInt(value.signature.red)
                    output.writeInt(value.signature.green)
                    output.writeInt(value.signature.blue)
                    output.writeFloat(value.signature.aspectRatio)
                    output.write(value.signature.grid)
                }
            }
            new.renameTo(cache)
        } catch (_: IOException) {
            // Such as when storage is full. The next search only takes longer.
        }
    }

    private companion object {
        /** Raise this when signatures are calculated or stored differently. */
        const val VERSION = 1
        const val THUMBNAIL = 256
        const val BATCH = 16
        const val SAVE_INTERVAL = 1000
    }
}

// Photos taken further apart than this are only grouped if they are copies.
private const val RETAKE_MS = 60_000L

/**
 * Every photo in a group resembles its newest, not just some other member. Otherwise a slow pan
 * would join photos that have nothing in common. A null signature matches nothing.
 */
internal suspend fun groupSimilar(
    photos: List<MediaItem>,
    signatures: List<Signature?>,
): List<List<MediaItem>> {
    val isGrouped = BooleanArray(photos.size)
    val groups = mutableListOf<List<MediaItem>>()
    for (i in photos.indices) {
        currentCoroutineContext().ensureActive()
        val signature = signatures[i]
        if (isGrouped[i] || signature == null) continue
        val group = mutableListOf(photos[i])
        for (j in i + 1..<photos.size) {
            val other = signatures[j]
            if (isGrouped[j] || other == null) continue
            val isSimilar = signature.isCopyOf(other) ||
                (canBeRetake(photos[i], photos[j]) && signature.isRetakeOf(other))
            if (isSimilar) {
                isGrouped[j] = true
                group += photos[j]
            }
        }
        if (group.size > 1) groups += group.sortedWith(bestFirst)
    }
    return groups
}

/** Screenshots, which are PNGs, look alike when only their text differs. */
private fun canBeRetake(first: MediaItem, second: MediaItem) =
    abs(first.takenAt - second.takenAt) <= RETAKE_MS &&
        first.mimeType != "image/png" && second.mimeType != "image/png"

// Of photos with the same resolution, the largest file usually has the most detail.
private val bestFirst = compareByDescending(MediaItem::isFavorite)
    .thenByDescending { it.width.toLong() * it.height }
    .thenByDescending(MediaItem::bytes)
    .thenByDescending(MediaItem::takenAt)
