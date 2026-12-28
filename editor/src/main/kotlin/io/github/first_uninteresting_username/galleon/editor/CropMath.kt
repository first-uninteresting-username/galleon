package io.github.first_uninteresting_username.galleon.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class PixelSize(val width: Int, val height: Int)

/** A point or distance in pixels. */
internal data class Vector(val x: Float, val y: Float)

/** A side or corner of the crop box as seen on screen: -1 is left or top, 1 right or bottom. */
internal data class Handle(val x: Int, val y: Int)

/**
 * Changes crop boxes without letting them leave an image of [image] pixels.
 *
 * "Output" means the image as the user sees it, after straightening, flipping and turning.
 */
internal class CropMath(private val image: PixelSize) {
    private val minSide = min(MIN_SIDE, min(image.width, image.height).toFloat())

    fun outputSize(geometry: Geometry): Vector {
        val width = geometry.width * image.width
        val height = geometry.height * image.height
        return if (geometry.isSideways) Vector(height, width) else Vector(width, height)
    }

    /** Turns a distance on the original into one on the output. */
    fun toOutput(geometry: Geometry, distance: Vector): Vector {
        val (sin, cos) = sinCos(geometry.angle)
        var x = distance.x * cos - distance.y * sin
        var y = distance.x * sin + distance.y * cos
        if (geometry.flipped) x = -x
        repeat(geometry.quarterTurns) {
            val turned = -y
            y = x
            x = turned
        }
        return Vector(x, y)
    }

    /** The reverse of [toOutput]. */
    fun toImage(geometry: Geometry, distance: Vector): Vector {
        var (x, y) = distance
        repeat(geometry.quarterTurns) {
            val turned = y
            y = -x
            x = turned
        }
        if (geometry.flipped) x = -x
        val (sin, cos) = sinCos(geometry.angle)
        return Vector(x * cos + y * sin, -x * sin + y * cos)
    }

    /** Shrinks and moves the box as little as needed to bring it inside the image. */
    fun fitted(geometry: Geometry): Geometry {
        val extent = extent(geometry)
        val scale = min(1f, min(image.width / extent.x, image.height / extent.y))
        val marginX = extent.x * scale / 2 / image.width
        val marginY = extent.y * scale / 2 / image.height
        return geometry.copy(
            centerX = clampCenter(geometry.centerX, marginX),
            centerY = clampCenter(geometry.centerY, marginY),
            width = geometry.width * scale,
            height = geometry.height * scale,
        )
    }

    /** Gives the box a new shape of about the same area. [aspect] is output width by height. */
    fun withAspect(geometry: Geometry, aspect: Float): Geometry {
        val (width, height) = outputSize(geometry)
        val newWidth = sqrt(width * height * aspect)
        return fitted(withOutputSize(geometry, newWidth, newWidth / aspect))
    }

    fun zoomed(geometry: Geometry, factor: Float): Geometry {
        val (width, height) = outputSize(geometry)
        val limited = min(factor, max(1f, min(width, height) / minSide))
        return fitted(withOutputSize(geometry, width / limited, height / limited))
    }

    /** Moves the image, by a distance on the output, beneath the box. */
    fun panned(geometry: Geometry, distance: Vector): Geometry =
        fitted(movedBox(geometry, Vector(-distance.x, -distance.y)))

    /**
     * Drags [handle] by a distance on the output, keeping the opposite side in place. Stops at the
     * edge of the image. A locked [aspect] is kept.
     */
    fun resized(geometry: Geometry, handle: Handle, distance: Vector, aspect: Float?): Geometry {
        val (width, height) = outputSize(geometry)
        val widthChange = handle.x * distance.x
        val heightChange = handle.y * distance.y
        if (aspect != null) {
            val change = when {
                handle.y == 0 -> widthChange
                handle.x == 0 -> heightChange * aspect
                else -> (widthChange + heightChange * aspect) / 2
            }
            val smallest = max(minSide, minSide * aspect)
            val newWidth = max(width + change, min(width, smallest))
            return towards(geometry, handle, newWidth, newWidth / aspect)
        }
        val wider = towards(geometry, handle, max(width + widthChange, min(width, minSide)), height)
        val (actualWidth) = outputSize(wider)
        return towards(wider, handle, actualWidth, max(height + heightChange, min(height, minSide)))
    }

    /** Resizes as far towards the wanted output size as the image allows. */
    private fun towards(from: Geometry, handle: Handle, width: Float, height: Float): Geometry {
        val (oldWidth, oldHeight) = outputSize(from)
        fun at(fraction: Float): Geometry {
            val widthChange = (width - oldWidth) * fraction
            val heightChange = (height - oldHeight) * fraction
            val resized = withOutputSize(from, oldWidth + widthChange, oldHeight + heightChange)
            return movedBox(
                resized,
                Vector(handle.x * widthChange / 2, handle.y * heightChange / 2),
            )
        }
        if (isInside(at(1f))) return at(1f)
        var good = 0f
        var bad = 1f
        repeat(SEARCH_STEPS) {
            val middle = (good + bad) / 2
            if (isInside(at(middle))) good = middle else bad = middle
        }
        return at(good)
    }

    fun isInside(geometry: Geometry): Boolean {
        val extent = extent(geometry)
        val x = geometry.centerX * image.width
        val y = geometry.centerY * image.height
        return x - extent.x / 2 >= -TOLERANCE && x + extent.x / 2 <= image.width + TOLERANCE &&
            y - extent.y / 2 >= -TOLERANCE && y + extent.y / 2 <= image.height + TOLERANCE
    }

    /** The size of the upright rectangle around the tilted box, on the original. */
    private fun extent(geometry: Geometry): Vector {
        val (sin, cos) = sinCos(geometry.angle)
        val width = geometry.width * image.width
        val height = geometry.height * image.height
        return Vector(
            width * abs(cos) + height * abs(sin),
            width * abs(sin) + height * abs(cos),
        )
    }

    private fun movedBox(geometry: Geometry, distance: Vector): Geometry {
        val (x, y) = toImage(geometry, distance)
        return geometry.copy(
            centerX = geometry.centerX + x / image.width,
            centerY = geometry.centerY + y / image.height,
        )
    }

    private fun withOutputSize(geometry: Geometry, width: Float, height: Float) = geometry.copy(
        width = (if (geometry.isSideways) height else width) / image.width,
        height = (if (geometry.isSideways) width else height) / image.height,
    )

    private fun clampCenter(center: Float, margin: Float) =
        if (margin >= 0.5f) 0.5f else center.coerceIn(margin, 1 - margin)

    private fun sinCos(degrees: Float): Pair<Float, Float> {
        val radians = degrees * PI / 180
        return sin(radians).toFloat() to cos(radians).toFloat()
    }

    private companion object {
        /** The smallest crop, in pixels of the original. */
        const val MIN_SIDE = 32f
        const val TOLERANCE = 0.01f
        const val SEARCH_STEPS = 20
    }
}
