package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.net.toUri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.inspector.frame.FrameExtractor
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.min
import kotlin.math.roundToInt

/** What a file says about when and where it was recorded. */
class VideoOrigin(
    /** As in ISO 6709, such as "+48.2000+016.3700/". */
    val location: String?,
)

/** Reads videos. All functions block. */
class VideoFiles(private val context: Context) {
    /** Fails with an [IOException] if Android can't play the file. */
    fun describe(uri: Uri): VideoSource = read(uri) { file ->
        fun number(key: Int) = file.extractMetadata(key)?.toFloatOrNull()
        val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
        val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
        val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
        if (duration < SHORTEST_CLIP || width <= 0 || height <= 0) throw IOException("Not a usable video")
        val isSideways =
            (number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0) % 180 != 0
        val frames = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) ?: 0f
        val transfer = number(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toInt()
        VideoSource(
            uri = uri.toString(),
            duration = duration,
            width = if (isSideways) height else width,
            height = if (isSideways) width else height,
            frameRate = if (frames > 0) frames * 1000 / duration else DEFAULT_FRAME_RATE,
            bitrate = number(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toInt() ?: 0,
            hasSound = file.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
            isHdr = transfer == MediaFormat.COLOR_TRANSFER_HLG ||
                transfer == MediaFormat.COLOR_TRANSFER_ST2084,
        )
    }

    /** The length of a sound file. */
    fun durationOfSound(uri: Uri): Long = read(uri) { file ->
        file.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            ?: throw IOException("No sound")
        file.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { it >= SHORTEST_CLIP }
            ?: throw IOException("No sound")
    }

    fun origin(uri: Uri): VideoOrigin = read(uri) {
        VideoOrigin(it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
    }

    /** The exact frame at [time], whose sides are at most [side] long. */
    fun frame(source: VideoSource, time: Long, side: Int): Bitmap = if (source.isHdr) {
        hdrFrame(source, time, side)
    } else {
        read(source.uri.toUri()) {
            frameOf(it, source, time, side, MediaMetadataRetriever.OPTION_CLOSEST)
        }
    }

    /**
     * Android itself often reads only the key frames of HDR videos. Media3 converts the frame to
     * standard brightness in the same way as when saving.
     */
    @OptIn(UnstableApi::class)
    private fun hdrFrame(source: VideoSource, time: Long, side: Int): Bitmap {
        val size = scaled(source, side)
        val extractor = FrameExtractor.Builder(context, MediaItem.fromUri(source.uri))
            .setEffects(
                listOf(
                    Presentation.createForWidthAndHeight(
                        size.width,
                        size.height,
                        Presentation.LAYOUT_SCALE_TO_FIT,
                    ),
                ),
            )
            .build()
        return extractor.use {
            try {
                it.getFrame(time.coerceIn(0, latest(source))).get(FRAME_TIMEOUT, TimeUnit.SECONDS).bitmap
            } catch (error: ExecutionException) {
                throw IOException("No picture at $time", error)
            } catch (error: TimeoutException) {
                throw IOException("No picture at $time", error)
            }
        }
    }

    private fun scaled(source: VideoSource, side: Int): PixelSize {
        val scale = min(1f, side / maxOf(source.width, source.height).toFloat())
        return PixelSize(
            (source.width * scale).roundToInt().coerceAtLeast(1),
            (source.height * scale).roundToInt().coerceAtLeast(1),
        )
    }

    /** When the last frame starts. */
    private fun latest(source: VideoSource) =
        (source.duration - 1000 / source.frameRate).toLong().coerceAtLeast(0)

    /** Frames near [times], which are quick to find. Leaves out those that can't be read. */
    fun thumbnails(source: VideoSource, times: List<Long>, side: Int, onLoaded: (Long, Bitmap) -> Unit) =
        read(source.uri.toUri()) { file ->
            for (time in times) {
                if (Thread.interrupted()) return@read
                try {
                    onLoaded(time, frameOf(file, source, time, side, MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
                } catch (_: IOException) {
                    // The timeline shows a plain color there.
                }
            }
        }

    /** Every one of the exact frames at [times], in their full size. */
    internal inline fun eachFrame(source: VideoSource, times: List<Long>, use: (Int, Bitmap) -> Unit) =
        MediaMetadataRetriever().use { file ->
            file.setDataSource(context, source.uri.toUri())
            times.forEachIndexed { i, time ->
                val frame = frameOf(file, source, time, Int.MAX_VALUE, MediaMetadataRetriever.OPTION_CLOSEST)
                use(i, frame)
                frame.recycle()
            }
        }

    private fun frameOf(
        file: MediaMetadataRetriever,
        source: VideoSource,
        time: Long,
        side: Int,
        option: Int,
    ): Bitmap {
        val size = scaled(source, side)
        return file.getScaledFrameAtTime(
            time.coerceIn(0, latest(source)) * 1000,
            option,
            size.width,
            size.height,
        ) ?: throw IOException("No picture at $time")
    }

    private fun <T> read(uri: Uri, action: (MediaMetadataRetriever) -> T): T =
        MediaMetadataRetriever().use { file ->
            try {
                file.setDataSource(context, uri)
                action(file)
            } catch (error: RuntimeException) {
                // Android reports damaged files and missing access in many ways.
                throw IOException("Can't read the video", error)
            }
        }

    private companion object {
        const val DEFAULT_FRAME_RATE = 30f
        const val FRAME_TIMEOUT = 15L
    }
}
