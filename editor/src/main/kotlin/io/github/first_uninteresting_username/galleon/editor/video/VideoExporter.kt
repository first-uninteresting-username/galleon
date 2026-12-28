@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
enum class VideoKind(val mimeType: String, val extension: String) {
    /** Plays nearly everywhere. */
    H264("video/mp4", "mp4"),

    /** Smaller, and the only one that can be HDR. */
    H265("video/mp4", "mp4"),
    Gif("image/gif", "gif"),
    Sound("audio/mp4", "m4a"),
}

@Serializable
data class VideoOutput(
    val kind: VideoKind,
    /** The most pixels that the shorter side can have, or null for the original size. */
    val shortSide: Int? = null,
    val keepsHdr: Boolean = false,
)

/** What the user can choose for [VideoOutput], as far as this phone supports it. */
class OutputChoices(val kinds: List<VideoKind>, val shortSides: List<Int?>, val canKeepHdr: Boolean)

const val LONGEST_GIF = 15_000L
private const val GIF_SIDE = 480
private const val GIF_DELAY = 8

/** Saves edited videos to files. */
class VideoExporter(private val context: Context) {
    fun choicesFor(document: VideoDocument): OutputChoices {
        fun supports(mimeType: String, size: PixelSize) = EncoderUtil.getSupportedEncoders(mimeType).any {
            EncoderUtil.isSizeSupported(it, mimeType, max(size.width, size.height), min(size.width, size.height))
        }
        val full = document.frameSize()
        val hasSound = document.music != null || document.clips.any { it.source.hasSound && it.volume > 0 }
        val shortSides = listOf(null, 1080, 720).filter { it == null || it < min(full.width, full.height) }
        return OutputChoices(
            kinds = VideoKind.entries.filter { kind ->
                when (kind) {
                    VideoKind.H264 -> supports(MimeTypes.VIDEO_H264, document.frameSize(720))
                    VideoKind.H265 -> supports(MimeTypes.VIDEO_H265, document.frameSize(720))
                    VideoKind.Gif -> document.length <= LONGEST_GIF
                    VideoKind.Sound -> hasSound
                }
            },
            shortSides = shortSides,
            canKeepHdr = document.isHdr && EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).any { encoder ->
                encoder.getCapabilitiesForType(MimeTypes.VIDEO_H265)
                    .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_HdrEditing)
            },
        )
    }

    /** The size of the result in bytes, roughly. */
    fun estimate(document: VideoDocument, output: VideoOutput): Long {
        val seconds = document.length / 1000f
        return when (output.kind) {
            VideoKind.Sound -> (seconds * SOUND_BITRATE / 8).roundToLong()
            // A guess: how well a GIF compresses depends on the picture.
            VideoKind.Gif -> gifSize(document).let { (seconds * 100 / GIF_DELAY * it.width * it.height * 0.6f).roundToLong() }
            VideoKind.H264, VideoKind.H265 ->
                (seconds * (bitrateOf(document, output) + SOUND_BITRATE) / 8).roundToLong()
        }
    }

    /** Enough for a good picture, but not much more than the original has. */
    private fun bitrateOf(document: VideoDocument, output: VideoOutput): Int {
        val size = document.frameSize(output.shortSide)
        val frameRate = document.clips.maxOf { it.source.frameRate }.coerceIn(24f, 60f)
        val perPixel = if (output.kind == VideoKind.H265) 0.1f else 0.16f
        val wanted = size.width * size.height * frameRate * perPixel
        val original = document.clips.maxOf { clip ->
            val scale = size.width * size.height / (clip.source.width * clip.source.height).toFloat()
            clip.source.bitrate * min(1f, scale) * 1.2f
        }
        val limited = if (document.clips.any { it.source.bitrate == 0 }) wanted else min(wanted, original)
        return limited.roundToInt().coerceAtLeast(500_000)
    }

    /**
     * Writes the result to [file], which is only complete if this returns. [takenAt] is in
     * milliseconds since the epoch.
     */
    suspend fun export(
        document: VideoDocument,
        output: VideoOutput,
        file: File,
        takenAt: Long?,
        location: String?,
        onProgress: (Float) -> Unit,
    ) {
        when (output.kind) {
            VideoKind.Gif -> exportGif(document, file, onProgress)
            VideoKind.Sound -> transform(
                document.toComposition(null, keepsHdr = false, hasPicture = false),
                file,
                Transformer.Builder(context),
                onProgress,
            )
            VideoKind.H264, VideoKind.H265 -> {
                val keepsHdr = output.keepsHdr && output.kind == VideoKind.H265
                // Media3 copies whatever doesn't have to change.
                val isUnchanged = document.keepsPicture && output.shortSide == null
                val frame = if (isUnchanged) null else document.frameSize(output.shortSide)
                val settings = Transformer.Builder(context).apply {
                    setVideoMimeType(
                        if (output.kind == VideoKind.H265) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264,
                    )
                    setAudioMimeType(MimeTypes.AUDIO_AAC)
                    // Asking for a bitrate would encode again even what could be copied.
                    if (!isUnchanged) setEncoderFactory(encoderWith(bitrateOf(document, output)))
                    setMuxerFactory(
                        InAppMp4Muxer.Factory { entries ->
                            if (takenAt != null) {
                                entries.removeAll { it is Mp4TimestampData }
                                val time = Mp4TimestampData.unixTimeToMp4TimeSeconds(takenAt)
                                entries += Mp4TimestampData(time, time)
                            }
                            entries.removeAll { it is Mp4LocationData }
                            parseLocation(location)?.let(entries::add)
                        // Otherwise it sets aside 400 KB at the start of every file.
                        }.setAttemptStreamableOutputEnabled(false),
                    )
                }
                transform(document.toComposition(frame, keepsHdr), file, settings, onProgress)
            }
        }
        withContext(Dispatchers.IO) { check(file, output.kind) }
    }

    private fun encoderWith(bitrate: Int) = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
        .build()

    private suspend fun transform(
        composition: Composition,
        file: File,
        settings: Transformer.Builder,
        onProgress: (Float) -> Unit,
    ) {
        val thread = HandlerThread("export").apply { start() }
        try {
            withContext(Handler(thread.looper).asCoroutineDispatcher()) {
                var transformer: Transformer? = null
                val progress = launch {
                    val holder = ProgressHolder()
                    while (true) {
                        delay(200)
                        if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress / 100f)
                        }
                    }
                }
                try {
                    suspendCancellableCoroutine { continuation ->
                        val listener = object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, result: ExportResult) =
                                continuation.resumeWith(Result.success(Unit))

                            override fun onError(composition: Composition, result: ExportResult, error: ExportException) =
                                continuation.resumeWith(Result.failure(IOException("Export failed", error)))
                        }
                        transformer = settings.setLooper(thread.looper).addListener(listener).build()
                            .also { it.start(composition, file.path) }
                    }
                } finally {
                    progress.cancel()
                    // Does nothing after the end.
                    transformer?.cancel()
                }
            }
        } finally {
            thread.quitSafely()
        }
    }

    private fun gifSize(document: VideoDocument): PixelSize {
        val full = document.frameSize()
        val longSide = max(full.width, full.height)
        val shortSide = min(full.width, full.height)
        return document.frameSize(if (longSide <= GIF_SIDE) null else shortSide * GIF_SIDE / longSide)
    }

    /** Goes through a small video, so that everything else works the same for GIFs. */
    private suspend fun exportGif(document: VideoDocument, file: File, onProgress: (Float) -> Unit) {
        val video = File(file.path + ".video")
        val size = gifSize(document)
        try {
            val silent = document.copy(music = null, clips = document.clips.map { it.copy(volume = 0f) })
            val settings = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(encoderWith(GIF_VIDEO_BITRATE))
            transform(silent.toComposition(size, keepsHdr = false), video, settings) { onProgress(it / 2) }
            withContext(Dispatchers.IO) {
                val files = VideoFiles(context)
                val source = files.describe(Uri.fromFile(video))
                val count = (source.duration / (GIF_DELAY * 10)).toInt().coerceAtLeast(1)
                file.outputStream().buffered().use { stream ->
                    val encoder = GifEncoder(stream, size.width, size.height)
                    val pixels = IntArray(size.width * size.height)
                    files.eachFrame(source, List(count) { it * GIF_DELAY * 10L }) { index, frame ->
                        coroutineContext.ensureActive()
                        frame.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
                        encoder.add(pixels, GIF_DELAY)
                        onProgress(0.5f + index / (2f * count))
                    }
                    encoder.finish()
                }
            }
        } finally {
            video.delete()
        }
    }

    private fun check(file: File, kind: VideoKind) {
        when (kind) {
            VideoKind.Gif -> if (file.length() == 0L) throw IOException("The GIF is empty")
            VideoKind.Sound -> VideoFiles(context).durationOfSound(Uri.fromFile(file))
            VideoKind.H264, VideoKind.H265 -> {
                val files = VideoFiles(context)
                files.frame(files.describe(Uri.fromFile(file)), 0, 64).recycle()
            }
        }
    }

    private companion object {
        const val SOUND_BITRATE = 131_072
        const val GIF_VIDEO_BITRATE = 6_000_000
    }
}

private fun parseLocation(location: String?): Mp4LocationData? {
    val match = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?).*""").matchEntire(location ?: return null)
    val latitude = match?.groupValues?.get(1)?.toFloatOrNull() ?: return null
    val longitude = match.groupValues[2].toFloatOrNull() ?: return null
    if (latitude !in -90f..90f || longitude !in -180f..180f) return null
    return Mp4LocationData(latitude, longitude)
}
