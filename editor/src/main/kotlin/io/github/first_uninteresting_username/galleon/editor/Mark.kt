package io.github.first_uninteresting_username.galleon.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The length of the image's longer side in the coordinates that marks use. The same unit applies in
 * both directions, so that turning a mark doesn't distort it.
 */
internal const val MARK_UNITS = 4096f

internal fun unitsPerPixel(image: PixelSize) = MARK_UNITS / max(image.width, image.height)

/** Something put on top of the image. Positions are on the original, so that a crop can change. */
@Serializable
sealed interface Mark {
    /** Opaque ARGB. */
    val color: Int
}

@Serializable
@SerialName("stroke")
data class StrokeMark(
    val ink: Ink,
    override val color: Int,
    val size: Float,
    val isHighlighter: Boolean,
    /** Where the middle of the ink is now. */
    val x: Float,
    val y: Float,
    val scale: Float = 1f,
    val angle: Float = 0f,
) : Mark

@Serializable
@SerialName("line")
data class LineMark(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    override val color: Int,
    val size: Float,
    val isArrow: Boolean,
) : Mark

@Serializable
@SerialName("shape")
data class ShapeMark(
    val box: Box,
    override val color: Int,
    val size: Float,
    val isEllipse: Boolean,
) : Mark

@Serializable
@SerialName("text")
data class TextMark(
    val text: String,
    /** The middle of the text. */
    val x: Float,
    val y: Float,
    val size: Float,
    override val color: Int,
    val angle: Float = 0f,
    /** Mirrored, for text that was added to a flipped image and should be readable there. */
    val isFlipped: Boolean = false,
) : Mark

/** An area that hides what is beneath. These are always below all other marks. */
@Serializable
@SerialName("hidden")
data class HiddenMark(
    val box: Box,
    val style: HideStyle,
    override val color: Int,
) : Mark

@Serializable
enum class HideStyle { Solid, Blur, Pixelate }

/** A rectangle turned clockwise around its middle by [angle] degrees. */
@Serializable
data class Box(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val angle: Float = 0f,
) {
    internal val center get() = Vector(x, y)

    /** Clockwise from the top left, so the corner opposite of i is i + 2. */
    internal val corners
        get() = CORNERS.map { center + Vector(it.x * width / 2, it.y * height / 2).turned(angle) }

    /** The position of [point] if the box were upright and in the middle. */
    internal fun toLocal(point: Vector) = (point - center).turned(-angle)

    internal companion object {
        private val CORNERS =
            listOf(Vector(-1f, -1f), Vector(1f, -1f), Vector(1f, 1f), Vector(-1f, 1f))

        fun between(first: Vector, second: Vector, angle: Float): Box {
            val size = (second - first).turned(-angle)
            val center = (first + second) * 0.5f
            return Box(center.x, center.y, abs(size.x), abs(size.y), angle)
        }
    }
}

internal operator fun Vector.plus(other: Vector) = Vector(x + other.x, y + other.y)

internal operator fun Vector.minus(other: Vector) = Vector(x - other.x, y - other.y)

internal operator fun Vector.times(factor: Float) = Vector(x * factor, y * factor)

internal val Vector.length get() = hypot(x, y)

internal fun Vector.turned(degrees: Float): Vector {
    if (degrees == 0f) return this
    val radians = degrees * PI.toFloat() / 180
    val sin = sin(radians)
    val cos = cos(radians)
    return Vector(x * cos - y * sin, x * sin + y * cos)
}

/** The distance from this point to the line between two others. */
internal fun Vector.distanceTo(start: Vector, end: Vector): Float {
    val line = end - start
    val squared = line.x * line.x + line.y * line.y
    if (squared == 0f) return (this - start).length
    val along = (((x - start.x) * line.x + (y - start.y) * line.y) / squared).coerceIn(0f, 1f)
    return (this - (start + line * along)).length
}

/** The angle at which a mark looks upright once [geometry] has turned the image. */
internal fun uprightAngle(geometry: Geometry): Float {
    val turns = geometry.quarterTurns * 90f
    return if (geometry.flipped) turns - geometry.angle else -turns - geometry.angle
}

internal val Mark.isFilled get() = this is HiddenMark || this is TextMark

internal fun Mark.moved(distance: Vector): Mark = when (this) {
    is StrokeMark -> copy(x = x + distance.x, y = y + distance.y)
    is LineMark -> copy(
        startX = startX + distance.x,
        startY = startY + distance.y,
        endX = endX + distance.x,
        endY = endY + distance.y,
    )
    is ShapeMark -> copy(box = box.moved(distance))
    is TextMark -> copy(x = x + distance.x, y = y + distance.y)
    is HiddenMark -> copy(box = box.moved(distance))
}

private fun Box.moved(distance: Vector) = copy(x = x + distance.x, y = y + distance.y)

internal fun Mark.withColor(color: Int): Mark = when (this) {
    is StrokeMark -> copy(color = color)
    is LineMark -> copy(color = color)
    is ShapeMark -> copy(color = color)
    is TextMark -> copy(color = color)
    is HiddenMark -> copy(color = color)
}

/** The width of lines or the height of text, or null if it has neither. */
internal val Mark.size
    get() = when (this) {
        is StrokeMark -> size * scale
        is LineMark -> size
        is ShapeMark -> size
        is TextMark -> size
        is HiddenMark -> null
    }

internal fun Mark.withSize(size: Float): Mark = when (this) {
    is StrokeMark -> copy(size = size / scale)
    is LineMark -> copy(size = size)
    is ShapeMark -> copy(size = size)
    is TextMark -> copy(size = size)
    is HiddenMark -> this
}

/** The frame shown around a selected mark. */
internal val Mark.frame: Box
    get() = when (this) {
        is StrokeMark -> {
            val margin = size * scale
            Box(x, y, ink.width * scale + margin, ink.height * scale + margin, angle)
        }
        is LineMark -> {
            val start = Vector(startX, startY)
            val line = Vector(endX, endY) - start
            val middle = start + line * 0.5f
            val angle = atan2(line.y, line.x) * 180 / PI.toFloat()
            Box(middle.x, middle.y, line.length, 0f, angle)
        }
        is ShapeMark -> box
        is TextMark -> TextShape.of(text).let {
            Box(x, y, it.width * size, it.height * size, angle)
        }
        is HiddenMark -> box
    }

/** The points that can be dragged to change a mark. */
internal val Mark.handles: List<Vector>
    get() = when (this) {
        is LineMark -> listOf(Vector(startX, startY), Vector(endX, endY))
        is ShapeMark -> box.corners
        is HiddenMark -> box.corners
        // Only one, which both turns and resizes.
        is StrokeMark, is TextMark -> listOf(frame.corners[2])
    }

/** Moves one of the [handles] to [point]. */
internal fun Mark.withHandleAt(index: Int, point: Vector): Mark = when (this) {
    is LineMark ->
        if (index == 0) {
            copy(startX = point.x, startY = point.y)
        } else {
            copy(endX = point.x, endY = point.y)
        }
    is ShapeMark -> copy(box = box.withCornerAt(index, point))
    is HiddenMark -> copy(box = box.withCornerAt(index, point))
    is StrokeMark -> {
        val (turn, growth) = turnAndGrowth(point)
        copy(angle = angle + turn, scale = (scale * growth).coerceIn(0.05f, 20f))
    }
    is TextMark -> {
        val (turn, growth) = turnAndGrowth(point)
        copy(angle = angle + turn, size = (size * growth).coerceIn(MIN_TEXT, MARK_UNITS))
    }
}

/** Changes the length of both sides, but not the width of lines. The middle stays in place. */
internal fun Mark.enlarged(factor: Float): Mark = when (this) {
    is LineMark -> {
        val (start, end) = handles
        val middle = (start + end) * 0.5f
        val newStart = middle + (start - middle) * factor
        val newEnd = middle + (end - middle) * factor
        copy(startX = newStart.x, startY = newStart.y, endX = newEnd.x, endY = newEnd.y)
    }
    is ShapeMark -> copy(box = box.enlarged(factor))
    is HiddenMark -> copy(box = box.enlarged(factor))
    is StrokeMark, is TextMark -> {
        val center = frame.center
        withHandleAt(0, center + (handles.single() - center) * factor)
    }
}

private fun Box.enlarged(factor: Float) =
    copy(width = max(width * factor, MIN_BOX), height = max(height * factor, MIN_BOX))

private fun Box.withCornerAt(index: Int, point: Vector): Box {
    val resized = Box.between(corners[(index + 2) % 4], point, angle)
    return resized.copy(
        width = max(resized.width, MIN_BOX),
        height = max(resized.height, MIN_BOX),
    )
}

private fun Mark.turnAndGrowth(point: Vector): Pair<Float, Float> {
    val center = frame.center
    val before = handles.single() - center
    val after = point - center
    val turn = (atan2(after.y, after.x) - atan2(before.y, before.x)) * 180 / PI.toFloat()
    return turn to max(after.length, 1f) / max(before.length, 1f)
}

/** Whether [point] touches the mark, within a distance of [reach]. */
internal fun Mark.isAt(point: Vector, reach: Float): Boolean = when (this) {
    is StrokeMark -> {
        // Compare in the coordinates of the ink.
        val local = (point - Vector(x, y)).turned(-angle) * (1 / scale) + ink.center
        val limit = reach / scale + size / 2
        ink.points.size == 1 && (local - ink.points[0]).length <= limit ||
            ink.points.zipWithNext().any { (a, b) -> local.distanceTo(a, b) <= limit }
    }
    is LineMark ->
        point.distanceTo(Vector(startX, startY), Vector(endX, endY)) <= reach + size / 2
    is ShapeMark -> {
        val limit = reach + size / 2
        val (x, y) = box.toLocal(point)
        if (isEllipse) {
            val halfWidth = max(box.width / 2, 1f)
            val halfHeight = max(box.height / 2, 1f)
            abs(hypot(x / halfWidth, y / halfHeight) - 1) * min(halfWidth, halfHeight) <= limit
        } else {
            val corners = box.corners
            corners.indices.any { point.distanceTo(corners[it], corners[(it + 1) % 4]) <= limit }
        }
    }
    is TextMark, is HiddenMark -> isInFrame(point, reach)
}

/** Like [isAt], but also inside of outlines. Used for a mark that is already selected. */
internal fun Mark.isInFrame(point: Vector, reach: Float): Boolean {
    val frame = frame
    val (x, y) = frame.toLocal(point)
    return abs(x) <= frame.width / 2 + reach && abs(y) <= frame.height / 2 + reach
}

private const val MIN_BOX = 8f
private const val MIN_TEXT = 20f
