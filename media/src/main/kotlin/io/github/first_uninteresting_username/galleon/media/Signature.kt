package io.github.first_uninteresting_username.galleon.media

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What a photo looks like, small enough to keep for every photo and to compare quickly. */
internal class Signature(
    /** Brightness from 0 to 255, averaged over a grid of [GRID] by [GRID] cells. */
    val grid: ByteArray,
    val red: Int,
    val green: Int,
    val blue: Int,
    /** Width divided by height. */
    val aspectRatio: Float,
) {
    /** One bit for each pair of neighbors in a coarser grid: whether it gets brighter. */
    private val hash = hashOf(grid)

    private val mean = grid.sumOf(::brightness).toFloat() / grid.size
    private val deviation =
        sqrt(grid.sumOf { (brightness(it) - mean).toDouble().let { d -> d * d } } / grid.size).toFloat()

    /** For copies of the same photo: resized, compressed again, or slightly changed. */
    fun isCopyOf(other: Signature) = isAlike(other, MAX_COPY_BITS, MAX_COPY_COLOR, MIN_COPY_MATCH)

    /** For photos of the same thing, between which the camera or the subject moved a little. */
    fun isRetakeOf(other: Signature) =
        isAlike(other, MAX_RETAKE_BITS, MAX_RETAKE_COLOR, MIN_RETAKE_MATCH)

    // The cheapest checks come first, as nearly all pairs fail them.
    private fun isAlike(other: Signature, maxBits: Int, maxColor: Int, minMatch: Float) =
        (hash xor other.hash).countOneBits() <= maxBits &&
            abs(red - other.red) <= maxColor &&
            abs(green - other.green) <= maxColor &&
            abs(blue - other.blue) <= maxColor &&
            abs(aspectRatio / other.aspectRatio - 1) <= MAX_SHAPE_DIFFERENCE &&
            correlation(other) >= minMatch

    /** From -1 to 1. Ignores differences in overall brightness and contrast. */
    private fun correlation(other: Signature): Float {
        val isFlat = deviation < FLAT
        // Without any detail there is nothing to compare but the color.
        if (isFlat || other.deviation < FLAT) {
            return if (isFlat && other.deviation < FLAT) 1f else 0f
        }
        var sum = 0f
        for (i in grid.indices) {
            sum += (brightness(grid[i]) - mean) * (brightness(other.grid[i]) - other.mean)
        }
        return sum / (grid.size * deviation * other.deviation)
    }

    companion object {
        const val GRID = 24

        // The hash uses 9 by 8 cells, so that each of its rows has 8 pairs.
        private const val HASH_COLUMNS = 9
        private const val HASH_ROWS = 8

        private const val MAX_COPY_BITS = 10
        private const val MAX_COPY_COLOR = 16
        private const val MIN_COPY_MATCH = 0.985f
        private const val MAX_RETAKE_BITS = 20
        private const val MAX_RETAKE_COLOR = 24
        private const val MIN_RETAKE_MATCH = 0.8f
        private const val MAX_SHAPE_DIFFERENCE = 0.03f
        private const val FLAT = 2f

        /** [pixels] are opaque ARGB, row by row. */
        fun of(pixels: IntArray, width: Int, height: Int): Signature {
            require(pixels.size >= width * height && width > 0 && height > 0)
            var red = 0L
            var green = 0L
            var blue = 0L
            val grid = ByteArray(GRID * GRID)
            for (row in 0..<GRID) for (column in 0..<GRID) {
                val rows = cell(row, GRID, height)
                val columns = cell(column, GRID, width)
                var light = 0L
                for (y in rows) for (x in columns) {
                    val pixel = pixels[y * width + x]
                    val r = pixel shr 16 and 0xFF
                    val g = pixel shr 8 and 0xFF
                    val b = pixel and 0xFF
                    light += 299 * r + 587 * g + 114 * b
                }
                val count = rows.count() * columns.count()
                grid[row * GRID + column] = (light / 1000f / count).roundToInt().toByte()
            }
            for (i in 0..<width * height) {
                red += pixels[i] shr 16 and 0xFF
                green += pixels[i] shr 8 and 0xFF
                blue += pixels[i] and 0xFF
            }
            val count = width * height
            return Signature(
                grid = grid,
                red = (red / count).toInt(),
                green = (green / count).toInt(),
                blue = (blue / count).toInt(),
                aspectRatio = width.toFloat() / height,
            )
        }

        private fun brightness(value: Byte) = value.toInt() and 0xFF

        /** The part of [length] that belongs to cell [index] of [count]. Never empty. */
        private fun cell(index: Int, count: Int, length: Int): IntRange {
            val start = index * length / count
            return start..<((index + 1) * length / count).coerceAtLeast(start + 1)
        }

        private fun hashOf(grid: ByteArray): Long {
            var hash = 0L
            for (row in 0..<HASH_ROWS) {
                val rows = cell(row, HASH_ROWS, GRID)
                var previous = 0f
                for (column in 0..<HASH_COLUMNS) {
                    val columns = cell(column, HASH_COLUMNS, GRID)
                    var sum = 0
                    for (y in rows) for (x in columns) sum += brightness(grid[y * GRID + x])
                    val light = sum.toFloat() / (rows.count() * columns.count())
                    // Compression alone changes areas without detail by less than one step.
                    if (column > 0) hash = hash shl 1 or if (light > previous + 1) 1L else 0L
                    previous = light
                }
            }
            return hash
        }
    }
}
