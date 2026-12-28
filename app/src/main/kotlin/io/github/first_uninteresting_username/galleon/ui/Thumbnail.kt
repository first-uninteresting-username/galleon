package io.github.first_uninteresting_username.galleon.ui

import android.content.ContentResolver
import android.os.CancellationSignal
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.first_uninteresting_username.galleon.media.MediaItem
import kotlinx.coroutines.suspendCancellableCoroutine

/** Coil data for the small preview that Android keeps for [item]. */
data class Thumbnail(val item: MediaItem)

/** Identifies the thumbnail in the memory cache, and changes when the file does. */
val MediaItem.thumbnailKey get() = "thumbnail-$id-$modifiedAt"

class ThumbnailFetcher(
    private val resolver: ContentResolver,
    private val item: MediaItem,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val size = Size(
            options.size.width.pxOrElse { FALLBACK_SIZE },
            options.size.height.pxOrElse { FALLBACK_SIZE },
        )
        val bitmap = suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            continuation.resumeWith(
                runCatching { resolver.loadThumbnail(item.uri, size, signal) },
            )
        }
        return ImageFetchResult(bitmap.asImage(), isSampled = true, DataSource.DISK)
    }

    class Factory(private val resolver: ContentResolver) : Fetcher.Factory<Thumbnail> {
        override fun create(data: Thumbnail, options: Options, imageLoader: ImageLoader) =
            ThumbnailFetcher(resolver, data.item, options)
    }

    private companion object {
        const val FALLBACK_SIZE = 512
    }
}

/** Give [pixels] to load a fixed size, which is cheaper than waiting to be measured. */
@Composable
fun ThumbnailImage(
    item: MediaItem,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    pixels: Int? = null,
) {
    val context = LocalContext.current
    val request = remember(item.id, item.modifiedAt, pixels) {
        ImageRequest.Builder(context)
            .data(Thumbnail(item))
            .memoryCacheKey(item.thumbnailKey)
            .apply { if (pixels != null) size(pixels) }
            .build()
    }
    AsyncImage(request, contentDescription = null, modifier, contentScale = contentScale)
}
