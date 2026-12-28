package io.github.first_uninteresting_username.galleon.editor.video

import io.github.first_uninteresting_username.galleon.editor.Adjustments
import io.github.first_uninteresting_username.galleon.editor.AppliedFilter
import io.github.first_uninteresting_username.galleon.editor.CropMath
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.Geometry
import io.github.first_uninteresting_username.galleon.editor.Mark
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/**
 * A video made of clips played one after another. All times are in milliseconds.
 *
 * "Time" alone means a time in the finished video, not one in the file that a clip comes from.
 */
@Serializable
data class VideoDocument(
    val version: Int = CURRENT_VERSION,
    /** Never empty. */
    val clips: List<Clip>,
    /** Drawn on the finished frame, in the order of [EditDocument.marks]. */
    val marks: List<TimedMark> = emptyList(),
    val music: Music? = null,
    /** The color that the video ends in, if it fades out. */
    val ending: Fade? = null,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** A part of a video file. */
@Serializable
data class Clip(
    val source: VideoSource,
    /** The same for all pieces cut from one added video, and different for the others. */
    val take: Int,
    /** Where the clip begins and ends in the file. */
    val start: Long = 0,
    val end: Long = source.duration,
    val geometry: Geometry = Geometry(),
    val adjustments: Adjustments = Adjustments(),
    val filter: AppliedFilter? = null,
    val speed: Float = 1f,
    /** From 0 to 1. */
    val volume: Float = 1f,
    /** How the clip before changes into this one, or how the video begins. */
    val fade: Fade? = null,
) {
    /** How long the clip plays in the finished video. */
    val length get() = ((end - start) / speed).roundToLong().coerceAtLeast(1)

    internal val picture get() = EditDocument(geometry = geometry, adjustments = adjustments, filter = filter)

    internal fun withPicture(picture: EditDocument) = copy(
        geometry = picture.geometry,
        adjustments = picture.adjustments,
        filter = picture.filter,
    )
}

/** A video file as it was when added. */
@Serializable
data class VideoSource(
    val uri: String,
    val duration: Long,
    /** The upright size. */
    val width: Int,
    val height: Int,
    val frameRate: Float,
    /** Bits per second of the picture and sound together. Zero if unknown. */
    val bitrate: Int,
    val hasSound: Boolean,
    val isHdr: Boolean,
) {
    val size get() = PixelSize(width, height)

    /** When the frame that is shown at [time] starts, so that a cut there begins with this frame. */
    internal fun frameStart(time: Long): Long {
        val frame = floor((time + 1) * frameRate.toDouble() / 1000)
        return floor(frame * 1000 / frameRate).toLong()
    }
}

@Serializable
enum class FadeColor { Black, White }

/** Fades through a color. Half of [length] is before the cut and half after it. */
@Serializable
data class Fade(val color: FadeColor, val length: Long = 1000)

@Serializable
data class TimedMark(val mark: Mark, val start: Long, val end: Long)

/** Sound from another file, repeated until the video ends. */
@Serializable
data class Music(
    val uri: String,
    val name: String,
    val duration: Long,
    /** Where to begin in the file. */
    val start: Long = 0,
    val volume: Float = 0.5f,
    val fadesIn: Boolean = false,
    val fadesOut: Boolean = true,
)

const val SHORTEST_CLIP = 100L
val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)

/** When each clip starts, and at the end the length of the video. */
val VideoDocument.cuts: List<Long> get() = clips.runningFold(0L) { time, clip -> time + clip.length }

val VideoDocument.length get() = clips.sumOf(Clip::length)

/** The clip that is shown at [time]. */
fun VideoDocument.clipAt(time: Long): Int {
    val cuts = cuts
    return clips.indices.lastOrNull { cuts[it] <= time } ?: 0
}

/** The time in the file of clip [index] that is shown at [time]. */
internal fun VideoDocument.sourceTime(index: Int, time: Long): Long {
    val clip = clips[index]
    return (clip.start + ((time - cuts[index]) * clip.speed).roundToLong()).coerceIn(clip.start, clip.end)
}

/** Null if a piece would become too short. */
fun VideoDocument.split(time: Long): VideoDocument? {
    val index = clipAt(time)
    val clip = clips[index]
    val middle = clip.source.frameStart(sourceTime(index, time))
    if (middle - clip.start < SHORTEST_CLIP || clip.end - middle < SHORTEST_CLIP) return null
    return replacing(index, clip.copy(end = middle), clip.copy(start = middle, fade = null))
}

fun VideoDocument.delete(index: Int): VideoDocument? =
    if (clips.size == 1) null else withMarksFrom(this, clips.filterIndexed { i, _ -> i != index })

/** Changes where a clip begins and ends in its file, as far as the file and neighbors allow. */
fun VideoDocument.trim(index: Int, start: Long, end: Long): VideoDocument {
    val clip = clips[index]
    val duration = clip.source.duration
    val newStart = clip.source.frameStart(start).coerceIn(0, duration - SHORTEST_CLIP)
    val newEnd = (if (end < duration) clip.source.frameStart(end) else duration)
        .coerceIn(newStart + SHORTEST_CLIP, duration)
    return replacing(index, clip.copy(start = newStart, end = newEnd))
}

fun VideoDocument.move(from: Int, to: Int): VideoDocument {
    val moved = clips.toMutableList()
    moved.add(to, moved.removeAt(from))
    return withMarksFrom(this, moved)
}

fun VideoDocument.withSpeed(index: Int, speed: Float) = replacing(index, clips[index].copy(speed = speed))

/** Adds videos after the clip at [index]. */
fun VideoDocument.add(sources: List<VideoSource>, index: Int): VideoDocument {
    val take = clips.maxOf(Clip::take) + 1
    val new = sources.mapIndexed { i, source -> Clip(source, take + i) }
    return withMarksFrom(this, clips.take(index + 1) + new + clips.drop(index + 1))
}

/** For changes that affect neither when clips play nor how long. */
fun VideoDocument.changeClips(change: (Int, Clip) -> Clip) = copy(clips = clips.mapIndexed(change))

private fun VideoDocument.replacing(index: Int, vararg clip: Clip) =
    withMarksFrom(this, clips.take(index) + clip + clips.drop(index + 1))

/** Marks stay with what they were drawn on, and disappear with it. */
private fun withMarksFrom(old: VideoDocument, clips: List<Clip>): VideoDocument {
    val new = old.copy(clips = clips)
    if (old.marks.isEmpty()) return new
    val oldCuts = old.cuts
    val newCuts = new.cuts
    val marks = old.marks.mapNotNull { mark ->
        // Where each part of the mark's time is now.
        val parts = old.clips.indices.flatMap { index ->
            val from = max(mark.start, oldCuts[index])
            val to = min(mark.end, oldCuts[index + 1])
            if (from >= to) return@flatMap emptyList()
            val clip = old.clips[index]
            val sourceFrom = clip.start + (from - oldCuts[index]) * clip.speed.toDouble()
            val sourceTo = clip.start + (to - oldCuts[index]) * clip.speed.toDouble()
            clips.indices.mapNotNull { newIndex ->
                val candidate = clips[newIndex]
                val shownFrom = max(sourceFrom, candidate.start.toDouble())
                val shownTo = min(sourceTo, candidate.end.toDouble())
                if (candidate.take != clip.take || shownFrom >= shownTo) return@mapNotNull null
                fun placed(source: Double) = newCuts[newIndex] +
                    ((source - candidate.start) / candidate.speed).roundToLong()
                placed(shownFrom) to placed(shownTo)
            }
        }
        if (parts.isEmpty()) return@mapNotNull null
        mark.copy(start = parts.minOf { it.first }, end = parts.maxOf { it.second })
    }
    return new.copy(marks = marks)
}

/**
 * Carries over the times of [old] marks after the photo tools changed the marks themselves. Each
 * step adds marks at the end, changes one in place, or removes some.
 */
internal fun retimed(old: List<TimedMark>, new: List<Mark>, start: Long, end: Long): List<TimedMark> {
    if (new.size >= old.size) {
        return new.mapIndexed { i, mark -> old.getOrNull(i)?.copy(mark = mark) ?: TimedMark(mark, start, end) }
    }
    var next = 0
    return new.map { mark ->
        while (next < old.size && old[next].mark != mark) next++
        old.getOrNull(next++) ?: TimedMark(mark, start, end)
    }
}

/** The frame that all clips are fitted into: the first clip's crop, with sides that encoders accept. */
fun VideoDocument.frameSize(shortSide: Int? = null): PixelSize {
    val first = clips.first()
    val (width, height) = CropMath(first.source.size).outputSize(first.geometry)
    val scale = if (shortSide == null) 1f else min(1f, shortSide / min(width, height))
    fun even(length: Float) = ((length * scale / 2).roundToInt() * 2).coerceAtLeast(16)
    return PixelSize(even(width), even(height))
}

/** Whether every clip is HDR. A mixture has to be saved as standard. */
val VideoDocument.isHdr get() = clips.all { it.source.isHdr }
val VideoDocument.hasMixedBrightness get() = !isHdr && clips.any { it.source.isHdr }

/** Whether the picture of the only clip can be used as it is in the file. */
internal val VideoDocument.keepsPicture
    get() = clips.size == 1 && marks.isEmpty() && ending == null &&
        clips.single().let { it.picture == EditDocument() && it.fade == null && it.speed == 1f }

/** The steps of one editing session. */
@Serializable
data class VideoHistory(val steps: List<VideoDocument>, val position: Int = steps.lastIndex) {
    constructor(start: VideoDocument) : this(listOf(start))

    val current get() = steps[position]
    val canUndo get() = position > 0
    val canRedo get() = position < steps.lastIndex

    fun undo() = if (canUndo) copy(position = position - 1) else this

    fun redo() = if (canRedo) copy(position = position + 1) else this

    fun add(document: VideoDocument): VideoHistory =
        if (document == current) this else VideoHistory((steps.take(position + 1) + document).takeLast(MAX_STEPS))
}

private const val MAX_STEPS = 50
