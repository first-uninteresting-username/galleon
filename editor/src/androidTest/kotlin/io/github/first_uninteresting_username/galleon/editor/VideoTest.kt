package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.first_uninteresting_username.galleon.editor.video.Clip
import io.github.first_uninteresting_username.galleon.editor.video.Fade
import io.github.first_uninteresting_username.galleon.editor.video.FadeColor
import io.github.first_uninteresting_username.galleon.editor.video.Music
import io.github.first_uninteresting_username.galleon.editor.video.TimedMark
import io.github.first_uninteresting_username.galleon.editor.video.VideoDocument
import io.github.first_uninteresting_username.galleon.editor.video.VideoExporter
import io.github.first_uninteresting_username.galleon.editor.video.VideoFiles
import io.github.first_uninteresting_username.galleon.editor.video.VideoKind
import io.github.first_uninteresting_username.galleon.editor.video.VideoOutput
import io.github.first_uninteresting_username.galleon.editor.video.changeClips
import io.github.first_uninteresting_username.galleon.editor.video.delete
import io.github.first_uninteresting_username.galleon.editor.video.split
import io.github.first_uninteresting_username.galleon.editor.video.trim
import io.github.first_uninteresting_username.galleon.editor.video.withSpeed
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "video-test")
    private val files = VideoFiles(context)

    @Before
    fun setUp() {
        folder.mkdirs()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun asset(name: String): Uri {
        val file = File(folder, name)
        if (!file.exists()) {
            instrumentation.context.assets.open("video/$name").use { from ->
                file.outputStream().use(from::copyTo)
            }
        }
        return Uri.fromFile(file)
    }

    private fun documentOf(vararg names: String) =
        VideoDocument(clips = names.mapIndexed { i, name -> Clip(files.describe(asset(name)), i) })

    private fun export(
        document: VideoDocument,
        output: VideoOutput = VideoOutput(VideoKind.H264),
        takenAt: Long? = null,
        location: String? = null,
    ): File {
        val result = File(folder, "result.${output.kind.extension}")
        runBlocking { VideoExporter(context).export(document, output, result, takenAt, location) {} }
        return result
    }

    private fun <T> File.read(action: (MediaMetadataRetriever) -> T): T = MediaMetadataRetriever().use {
        it.setDataSource(path)
        action(it)
    }

    private fun File.frameAt(time: Long): Bitmap = read {
        checkNotNull(it.getFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST))
    }

    /** The number that the test clips show in black and white at the top of each frame. */
    private fun Bitmap.number(): Int = (0 until 8).sumOf { bit ->
        val isWhite = Color.green(getPixel(width * (2 * bit + 1) / 16, height / 8)) > 110
        if (isWhite) 1 shl bit else 0
    }

    private fun File.numbers(): List<Int> = read { file ->
        val count = checkNotNull(file.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT))
        file.getFramesAtIndex(0, count.toInt()).map { it.number() }
    }

    /** The largest difference in the middle of each patch of the color chart. */
    private fun chartDifference(expected: Bitmap, actual: Bitmap): Int {
        assertEquals(expected.width to expected.height, actual.width to actual.height)
        return (0 until 32).maxOf { patch ->
            fun mean(bitmap: Bitmap): List<Int> {
                val x = (patch % 8 * 2 + 1) * bitmap.width / 16
                val y = (patch / 8 * 2 + 1) * bitmap.height / 8
                val pixels = (-4..4).flatMap { i -> (-4..4).map { bitmap.getPixel(x + i, y + it) } }
                return listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)
                    .map { channel -> pixels.sumOf(channel) / pixels.size }
            }
            mean(expected).zip(mean(actual)).maxOf { (a, b) -> abs(a - b) }
        }
    }

    @Test
    fun cutsAtTheChosenFrames() {
        val cut = documentOf("counter.mp4").split(3000)!!.split(1000)!!.delete(1)!!.trim(0, 340, 1000)
        assertEquals((10..29) + (90..119), export(cut).numbers())
    }

    @Test
    fun copiesWhatDoesNotChange() {
        val document = documentOf("counter.mp4")
        val result = export(document)
        val original = File(folder, "counter.mp4")
        assertEquals((0..119).toList(), result.numbers())
        // Encoded again, it would hardly have the same size.
        val change = result.length() - original.length()
        assertTrue("$change bytes more", abs(change) < original.length() / 20)
    }

    @Test
    fun joinsDifferentClips() {
        val joined = documentOf("counter.mp4", "silent.mp4", "counter.mp4")
        val result = export(joined)
        val source = files.describe(Uri.fromFile(result))
        assertEquals(PixelSize(640, 360), source.size)
        assertEquals(10_000L, lengthOf(result, "video/"), 60)
        assertEquals(10_000L, lengthOf(result, "audio/"), 60)
        // The tall clip has black bars.
        val middle = result.frameAt(5000)
        assertTrue(Color.luminance(middle.getPixel(40, 180)) < 0.02)
        assertEquals(30, result.frameAt(7010).number())
    }

    private fun assertEquals(expected: Long, actual: Long, tolerance: Long) =
        assertTrue("$actual instead of $expected", abs(expected - actual) <= tolerance)

    private fun lengthOf(file: File, type: String): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            return (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .first { it.getString(MediaFormat.KEY_MIME)!!.startsWith(type) }
                .getLong(MediaFormat.KEY_DURATION) / 1000
        } finally {
            extractor.release()
        }
    }

    @Test
    fun colorsMatchPhotos() {
        val document = documentOf("chart.mp4")
        val original = File(folder, "chart.mp4").frameAt(500).copy(Bitmap.Config.ARGB_8888, false)
        val edits = listOf(
            EditDocument(geometry = Geometry(quarterTurns = 1)),
            EditDocument(geometry = Geometry(flipped = true, quarterTurns = 2), adjustments = Adjustments(exposure = 0.4f, warmth = 0.5f, shadows = 0.5f)),
            EditDocument(adjustments = Adjustments(contrast = -0.6f, vibrance = 0.8f, tint = 0.4f, blacks = 0.5f)),
        ) + Filter.entries.map { EditDocument(filter = AppliedFilter(it, 0.8f)) }
        val failures = edits.mapNotNull { edit ->
            val result = export(document.changeClips { _, clip -> clip.withPicture(edit) }).frameAt(500)
            val difference = chartDifference(applyEdit(original, edit), result)
            // Videos store colors with less precision.
            if (difference > 6) "$edit differs by $difference" else null
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun cropsLikePhotos() {
        val document = documentOf("chart.mp4")
        val original = File(folder, "chart.mp4").frameAt(500).copy(Bitmap.Config.ARGB_8888, false)
        val edit = EditDocument(geometry = Geometry(0.4f, 0.55f, 0.5f, 0.5f, angle = 12f, flipped = true))
        val expected = applyEdit(original, edit)
        val result = export(document.changeClips { _, clip -> clip.withPicture(edit) }).frameAt(500)
        assertEquals(expected.width to expected.height, result.width to result.height)
        var different = 0
        for (x in 0 until result.width step 4) for (y in 0 until result.height step 4) {
            val difference = Color.valueOf(expected.getPixel(x, y)).luminance() - Color.valueOf(result.getPixel(x, y)).luminance()
            if (abs(difference) > 0.1f) different++
        }
        // Only edges between patches, where a single pixel makes a difference.
        val share = different * 16f / (result.width * result.height)
        assertTrue("$share of the pixels differ", share < 0.02f)
    }

    @Test
    fun hidesAreasWhileTheyAreShown() {
        val area = Box(2048f, 1152f, 1000f, 600f)
        fun covered(style: HideStyle) = documentOf("counter.mp4").copy(
            marks = listOf(TimedMark(HiddenMark(area, style, Color.RED), 1000, 2000)),
        )
        val pixels = Rect(320 - 78, 180 - 47, 320 + 78, 180 + 47)
        fun Bitmap.colors() = (pixels.left until pixels.right step 3).flatMap { x ->
            (pixels.top until pixels.bottom step 3).map { getPixel(x, it) }
        }
        val solid = export(covered(HideStyle.Solid))
        assertTrue(solid.frameAt(1500).colors().all { Color.red(it) > 240 && Color.green(it) < 15 && Color.blue(it) < 15 })
        assertTrue(solid.frameAt(1010).colors().all { Color.red(it) > 240 && Color.green(it) < 15 })
        assertTrue(solid.frameAt(960).colors().any { Color.red(it) < 128 })
        assertTrue(solid.frameAt(2010).colors().any { Color.red(it) < 128 })

        // The steepest change from one pixel to the next shows how much detail is left.
        fun Bitmap.sharpness() = (pixels.left until pixels.right - 1).maxOf { x ->
            abs(Color.green(getPixel(x, 215)) - Color.green(getPixel(x + 1, 215)))
        }
        val original = File(folder, "counter.mp4").frameAt(1500)
        val blurred = export(covered(HideStyle.Blur)).frameAt(1500)
        assertTrue("${blurred.sharpness()} of ${original.sharpness()}", blurred.sharpness() < original.sharpness() / 4)
        fun Bitmap.mean() = colors().map { Color.green(it) }.average()
        assertTrue(abs(blurred.mean() - original.mean()) < 25)
        val pixelated = export(covered(HideStyle.Pixelate)).frameAt(1500)
        assertTrue(abs(pixelated.mean() - original.mean()) < 25)
        assertTrue(pixelated.colors().toSet().size < original.width * 3)
    }

    @Test
    fun fadesThroughColor() {
        val document = documentOf("chart.mp4", "chart.mp4").let {
            it.copy(
                clips = listOf(it.clips[0], it.clips[1].copy(fade = Fade(FadeColor.White, 600))),
                ending = Fade(FadeColor.Black, 600),
            )
        }
        val result = export(document)
        fun brightness(time: Long) = Color.green(result.frameAt(time).getPixel(40, 45))
        // This patch is black.
        assertTrue(brightness(500) < 10)
        assertTrue(brightness(1000) > 235)
        assertTrue(brightness(1500) < 10)
        fun white(time: Long) = Color.green(result.frameAt(time).getPixel(600, 45))
        assertTrue(white(1500) > 240)
        assertTrue(white(1980) < 40)
    }

    @Test
    fun changesSpeed() {
        val fast = export(documentOf("counter.mp4").withSpeed(0, 4f))
        assertEquals(1000L, lengthOf(fast, "video/"), 40)
        assertEquals(1000L, lengthOf(fast, "audio/"), 60)
        val slow = export(documentOf("counter.mp4").trim(0, 1000, 2000).withSpeed(0, 0.25f))
        assertEquals(4000L, lengthOf(slow, "video/"), 140)
        assertEquals(4000L, lengthOf(slow, "audio/"), 60)
    }

    /** The loudest sample in every 10 ms. */
    private fun loudness(file: File): List<Int> {
        val extractor = MediaExtractor().apply { setDataSource(file.path) }
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(format, null, null, 0)
        decoder.start()
        val result = mutableListOf<Int>()
        val info = MediaCodec.BufferInfo()
        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            val input = decoder.dequeueInputBuffer(0)
            if (input >= 0) {
                val size = extractor.readSampleData(decoder.getInputBuffer(input)!!, 0)
                val flags = if (size < 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                decoder.queueInputBuffer(input, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), flags)
                extractor.advance()
            }
            val output = decoder.dequeueOutputBuffer(info, 1000)
            if (output < 0) continue
            val samples = decoder.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            val perSecond = decoder.outputFormat.run {
                getInteger(MediaFormat.KEY_SAMPLE_RATE) * getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
            for (i in 0 until samples.remaining()) {
                val slot = (info.presentationTimeUs / 10_000 + i * 100L / perSecond).toInt()
                while (result.size <= slot) result += 0
                result[slot] = maxOf(result[slot], abs(samples[i].toInt()))
            }
            decoder.releaseOutputBuffer(output, false)
        }
        decoder.release()
        extractor.release()
        return result
    }

    @Test
    fun soundStaysWithItsPicture() {
        // Tone for 1 s, silence for 2 s, tone for 1 s at double speed, silence for 2 s, tone for 1 s.
        val document = documentOf("counter.mp4", "silent.mp4", "counter.mp4", "silent.mp4", "counter.mp4")
            .trim(0, 1000, 2000).trim(2, 0, 2000).withSpeed(2, 2f).trim(4, 0, 1000)
        for (kind in listOf(VideoKind.H264, VideoKind.Sound)) {
            val loudness = loudness(export(document, VideoOutput(kind)))
            val changes = loudness.map { it > 1000 }.zipWithNext()
                .mapIndexedNotNull { i, (a, b) -> if (a != b) (i + 1) * 10L else null }
                .filter { it in 100L..6900L }
            assertEquals("$kind: $changes", 4, changes.size)
            listOf(1000L, 3000L, 4000L, 6000L).zip(changes).forEach { (expected, actual) ->
                assertEquals(expected, actual, 45)
            }
        }
    }

    @Test
    fun musicStaysInTimeAndFades() {
        val music = Music(
            asset("music.m4a").toString(),
            "music",
            files.durationOfSound(asset("music.m4a")),
            volume = 0.5f,
            fadesIn = true,
        )
        // Speed and fades of the clips must not move or change the music.
        val document = documentOf("silent.mp4", "silent.mp4").withSpeed(0, 2f)
            .copy(music = music, ending = Fade(FadeColor.Black, 1000))
        val loudness = loudness(export(document))
        val middle = loudness.subList(120, 180).average()
        val quiet = loudness(export(document.copy(music = music.copy(volume = 0.25f)))).subList(120, 180).average()
        assertTrue("$middle and $quiet", quiet / middle in 0.4..0.6)
        // No gap where the file ends and begins again.
        assertTrue("${loudness.subList(100, 200)}", loudness.subList(130, 170).count { it < middle / 3 } <= 6)
        // Fades in and out.
        val ends = listOf(loudness[10], loudness[50], loudness[250], loudness[290])
        assertTrue("$ends in $middle", ends[0] < middle / 3 && ends[3] < middle / 3)
        assertTrue("$ends in $middle", ends[1] < middle * 0.8 && ends[2] < middle * 0.8)
    }

    @Test
    fun soundFadesWithThePicture() {
        val document = documentOf("counter.mp4", "counter.mp4", "counter.mp4")
            .changeClips { i, clip -> clip.copy(end = 2000, fade = if (i == 2) Fade(FadeColor.Black, 1000) else null) }
        val loudness = loudness(export(document))
        val full = loudness.subList(100, 300).average()
        fun at(time: Int) = loudness.subList(time / 10 - 2, time / 10 + 2).average() / full
        val levels = listOf(2000, 3000, 3750, 3980, 4250, 5000).map(::at)
        listOf(1.0, 1.0, 0.5, 0.05, 0.5, 1.0).zip(levels).forEach { (expected, actual) ->
            assertEquals("$levels", expected, actual, 0.15)
        }
    }

    @Test
    fun repeatsMusicUntilTheEnd() {
        val music = Music(asset("music.m4a").toString(), "music", files.durationOfSound(asset("music.m4a")), start = 500)
        val document = documentOf("silent.mp4", "counter.mp4").copy(music = music)
        val result = export(document)
        assertEquals(6000L, lengthOf(result, "video/"), 60)
        assertEquals(6000L, lengthOf(result, "audio/"), 60)
        val sound = export(document, VideoOutput(VideoKind.Sound))
        assertEquals(6000L, files.durationOfSound(Uri.fromFile(sound)), 60)
    }

    @Test
    fun keepsHdrWithChangedColors() {
        val document = documentOf("hlg.mp4").changeClips { _, clip ->
            clip.copy(adjustments = Adjustments(saturation = -1f))
        }
        assertTrue(document.clips.single().source.isHdr)
        val hdr = export(document, VideoOutput(VideoKind.H265, keepsHdr = true))
        assertTrue(files.describe(Uri.fromFile(hdr)).isHdr)
        val standard = export(document)
        assertTrue(!files.describe(Uri.fromFile(standard)).isHdr)
        val gray = standard.frameAt(500).getPixel(40, 135)
        assertTrue(abs(Color.red(gray) - Color.blue(gray)) < 12)
    }

    @Test
    fun recordsDateAndPlace() {
        val document = documentOf("counter.mp4").trim(0, 0, 1000)
        val result = export(document, takenAt = 1_700_000_000_000, location = "+48.2000+016.3700/")
        assertEquals("20231114T221320.000Z", result.read { it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) })
        assertEquals("+48.2000+16.3700/", files.origin(Uri.fromFile(result)).location)
        // The place can be passed on again.
        val again = export(document, location = files.origin(Uri.fromFile(result)).location)
        assertEquals("+48.2000+16.3700/", files.origin(Uri.fromFile(again)).location)
    }

    @Test
    fun readsEveryFrameOfHdrVideos() {
        val source = documentOf("hlg.mp4").clips.single().source
        val saved = export(documentOf("hlg.mp4"), VideoOutput(VideoKind.H264))
        for (time in listOf(0L, 510L, 999L)) {
            val frame = files.frame(source, time, 640)
            // The photo tools must show the colors that are saved.
            val difference = chartDifference(saved.frameAt(500), frame)
            assertTrue("$difference at $time", difference <= 8)
        }
    }

    @Test
    fun writesGifs() {
        val result = export(documentOf("chart.mp4"), VideoOutput(VideoKind.Gif))
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(result))
        assertTrue(drawable is AnimatedImageDrawable)
        val frame = ImageDecoder.decodeBitmap(ImageDecoder.createSource(result)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val original = File(folder, "chart.mp4").frameAt(500)
        val expected = Bitmap.createScaledBitmap(original, frame.width, frame.height, true)
        val difference = chartDifference(expected, frame)
        assertTrue("differs by $difference", difference <= 12)
    }
}
