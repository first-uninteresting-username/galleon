package io.github.first_uninteresting_username.galleon.editor

import io.github.first_uninteresting_username.galleon.editor.video.Clip
import io.github.first_uninteresting_username.galleon.editor.video.Fade
import io.github.first_uninteresting_username.galleon.editor.video.FadeColor
import io.github.first_uninteresting_username.galleon.editor.video.TimedMark
import io.github.first_uninteresting_username.galleon.editor.video.VideoDocument
import io.github.first_uninteresting_username.galleon.editor.video.VideoHistory
import io.github.first_uninteresting_username.galleon.editor.video.VideoSource
import io.github.first_uninteresting_username.galleon.editor.video.add
import io.github.first_uninteresting_username.galleon.editor.video.clipAt
import io.github.first_uninteresting_username.galleon.editor.video.cuts
import io.github.first_uninteresting_username.galleon.editor.video.delete
import io.github.first_uninteresting_username.galleon.editor.video.fadesOf
import io.github.first_uninteresting_username.galleon.editor.video.frameSize
import io.github.first_uninteresting_username.galleon.editor.video.length
import io.github.first_uninteresting_username.galleon.editor.video.move
import io.github.first_uninteresting_username.galleon.editor.video.retimed
import io.github.first_uninteresting_username.galleon.editor.video.split
import io.github.first_uninteresting_username.galleon.editor.video.trim
import io.github.first_uninteresting_username.galleon.editor.video.withSpeed
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoDocumentTest {
    private val source = VideoSource("content://a", 10_000, 1920, 1080, 30f, 0, hasSound = true, isHdr = false)
    private val other = source.copy(uri = "content://b", duration = 4000)
    private val document = VideoDocument(clips = listOf(Clip(source, 0)))
    private val mark = HiddenMark(Box(0f, 0f, 10f, 10f), HideStyle.Solid, 0)

    @Test
    fun removesTheMiddle() {
        val cut = document.split(6000)!!.split(3000)!!.delete(1)!!
        assertEquals(listOf(0L to 3000L, 6000L to 10_000L), cut.clips.map { it.start to it.end })
        assertEquals(listOf(0L, 3000L, 7000L), cut.cuts)
        assertEquals(1, cut.clipAt(3000))
        assertEquals(0, cut.clipAt(2999))
    }

    @Test
    fun splitsFastClipsAtTheRightPlace() {
        val fast = document.withSpeed(0, 2f)
        assertEquals(5000, fast.length)
        assertEquals(listOf(0L to 4000L, 4000L to 10_000L), fast.split(2000)!!.clips.map { it.start to it.end })
    }

    @Test
    fun keepsClipsUsable() {
        assertNull(document.split(20))
        assertNull(document.delete(0))
        val trimmed = document.trim(0, 9990, 20_000).clips.single()
        assertEquals(9900L to 10_000L, trimmed.start to trimmed.end)
    }

    @Test
    fun cutsAtTheStartOfTheShownFrame() {
        // Frame 10 is shown from 333.3 to 366.7.
        for (time in listOf(333L, 340L, 365L)) assertEquals(333L, source.frameStart(time))
        assertEquals(300L, source.frameStart(332))
        assertEquals(366L, source.frameStart(366))
    }

    @Test
    fun marksFollowTheirContent() {
        val marked = document.copy(marks = listOf(TimedMark(mark, 5000, 6000)))
        fun times(document: VideoDocument?) = document!!.marks.map { it.start to it.end }

        assertEquals(listOf(3000L to 4000L), times(marked.trim(0, 2000, 10_000)))
        assertEquals(listOf(2500L to 3000L), times(marked.withSpeed(0, 2f)))
        // Cut through, and the first half removed.
        assertEquals(listOf(0L to 500L), times(marked.split(5500)!!.delete(0)))
        assertEquals(listOf(9000L to 10_000L), times(marked.add(listOf(other), 0).move(1, 0)))
        assertEquals(emptyList<Any>(), times(marked.split(7000)!!.delete(0)))
        // Splitting alone changes nothing.
        assertEquals(listOf(5000L to 6000L), times(marked.split(5500)))
    }

    @Test
    fun marksKeepTheirTimesWhileDrawing() {
        val second = mark.copy(color = 1)
        val third = mark.copy(color = 2)
        val old = listOf(TimedMark(mark, 0, 10), TimedMark(second, 20, 30))
        assertEquals(old + TimedMark(third, 40, 50), retimed(old, listOf(mark, second, third), 40, 50))
        assertEquals(listOf(TimedMark(third, 0, 10), old[1]), retimed(old, listOf(third, second), 40, 50))
        assertEquals(listOf(old[1]), retimed(old, listOf(second), 40, 50))
    }

    @Test
    fun fadesNeverMeet() {
        val short = document.trim(0, 0, 400).add(listOf(other), 0)
            .let { it.copy(clips = it.clips.map { clip -> clip.copy(fade = Fade(FadeColor.Black, 2000)) }) }
        val (first, last) = short.fadesOf(0)
        assertEquals(200_000L, first.to)
        assertEquals(200_000L, last.from)
        assertEquals(1f, first.amountAt(0))
        assertEquals(1f, last.amountAt(400_000))
        assertEquals(0f, last.amountAt(200_000))
    }

    @Test
    fun framesHaveEvenSides() {
        val cropped = document.copy(
            clips = listOf(document.clips[0].copy(geometry = Geometry(width = 0.3333f, quarterTurns = 1))),
        )
        assertEquals(PixelSize(1080, 640), cropped.frameSize())
        assertEquals(PixelSize(1280, 720), document.frameSize(720))
    }

    @Test
    fun survivesSaving() {
        val history = VideoHistory(document).add(document.split(5000)!!)
            .add(document.copy(marks = listOf(TimedMark(mark, 1, 2)))).undo()
        assertEquals(history, Json.decodeFromString<VideoHistory>(Json.encodeToString(history)))
    }
}
