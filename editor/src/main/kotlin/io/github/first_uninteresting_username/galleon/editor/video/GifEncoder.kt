package io.github.first_uninteresting_username.galleon.editor.video

import java.io.OutputStream

/**
 * Writes an endlessly repeating GIF. Android can only read them.
 *
 * Every frame gets its own 256 colors, picked by dividing the colors it contains. Mixing pixels of
 * different colors in a fixed pattern hides the steps between them, and unlike other ways of doing
 * that, doesn't make still parts flicker.
 */
class GifEncoder(private val output: OutputStream, private val width: Int, private val height: Int) {
    private val compressor = LzwWriter(output)

    init {
        output.write("GIF89a".encodeToByteArray())
        writeShort(width)
        writeShort(height)
        // No shared colors.
        output.write(byteArrayOf(0x70, 0, 0))
        output.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        output.write("NETSCAPE2.0".encodeToByteArray())
        output.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** [pixels] are opaque ARGB. [delay] is in hundredths of a second. */
    fun add(pixels: IntArray, delay: Int) {
        require(pixels.size == width * height)
        val palette = Palette(pixels)
        output.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 4))
        writeShort(delay)
        output.write(byteArrayOf(0, 0))
        output.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        output.write(0x87)
        output.write(palette.bytes)
        val indices = ByteArray(pixels.size)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            indices[i] = palette.indexOf(dithered(pixels[i], x, y)).toByte()
        }
        compressor.write(indices)
    }

    /** Ends the file. Does not close the stream. */
    fun finish() = output.write(0x3B)

    private fun writeShort(value: Int) {
        output.write(value and 0xFF)
        output.write(value shr 8)
    }

    private fun dithered(color: Int, x: Int, y: Int): Int {
        val offset = PATTERN[(y and 3) * 4 + (x and 3)] - 7
        fun moved(shift: Int) = ((color shr shift and 0xFF) + offset).coerceIn(0, 255) shl shift
        return moved(16) or moved(8) or moved(0)
    }

    private companion object {
        val PATTERN = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    }
}

/** 256 colors that represent an image, found with a median cut of its colors at 5 bits each. */
private class Palette(pixels: IntArray) {
    private val counts = IntArray(1 shl 15)
    private val nearest = ShortArray(1 shl 15) { -1 }
    private val colors: IntArray

    init {
        for (pixel in pixels) counts[keyOf(pixel)]++
        val used = counts.indices.filter { counts[it] > 0 }.toIntArray()
        val boxes = mutableListOf(ColorBox(used, 0, used.size))
        while (boxes.size < 256) {
            val largest = boxes.filter { it.to - it.from > 1 }.maxByOrNull(ColorBox::weight) ?: break
            boxes.remove(largest)
            boxes += largest.halves()
        }
        colors = IntArray(boxes.size) { boxes[it].average() }
    }

    val bytes = ByteArray(256 * 3).also {
        colors.forEachIndexed { i, color ->
            it[i * 3] = (color shr 16).toByte()
            it[i * 3 + 1] = (color shr 8).toByte()
            it[i * 3 + 2] = color.toByte()
        }
    }

    fun indexOf(color: Int): Int {
        val key = keyOf(color)
        if (nearest[key] < 0) {
            val target = colorOf(key)
            nearest[key] = colors.indices.minBy { distance(colors[it], target) }.toShort()
        }
        return nearest[key].toInt()
    }

    private fun distance(a: Int, b: Int): Int {
        val red = channel(a, 0) - channel(b, 0)
        val green = channel(a, 1) - channel(b, 1)
        val blue = channel(a, 2) - channel(b, 2)
        // The eye notices green the most.
        return 3 * red * red + 6 * green * green + blue * blue
    }

    private inner class ColorBox(private val keys: IntArray, val from: Int, val to: Int) {
        private val widest: Int
        val weight: Long

        init {
            val spans = IntArray(3) { c ->
                var low = 255
                var high = 0
                for (i in from until to) {
                    val value = channel(colorOf(keys[i]), c)
                    low = minOf(low, value)
                    high = maxOf(high, value)
                }
                high - low
            }
            widest = spans.indices.maxBy { spans[it] }
            var count = 0L
            for (i in from until to) count += counts[keys[i]]
            weight = count * (spans[widest] + 1)
        }

        /** Divides so that both parts stand for about as many pixels. */
        fun halves(): List<ColorBox> {
            val sorted = keys.copyOfRange(from, to).sortedBy { channel(colorOf(it), widest) }.toIntArray()
            val total = sorted.sumOf { counts[it].toLong() }
            var sum = 0L
            var middle = 0
            while (middle < sorted.size - 1 && (middle == 0 || sum + counts[sorted[middle]] <= total / 2)) {
                sum += counts[sorted[middle++]]
            }
            return listOf(ColorBox(sorted, 0, middle), ColorBox(sorted, middle, sorted.size))
        }

        fun average(): Int {
            val sums = LongArray(3)
            var count = 0L
            for (i in from until to) {
                val pixels = counts[keys[i]].toLong()
                count += pixels
                for (c in 0..2) sums[c] += channel(colorOf(keys[i]), c) * pixels
            }
            fun mean(c: Int) = (sums[c] / count.coerceAtLeast(1)).toInt()
            return mean(0) shl 16 or (mean(1) shl 8) or mean(2)
        }
    }

    private companion object {
        fun keyOf(color: Int) =
            (color shr 19 and 31 shl 10) or (color shr 11 and 31 shl 5) or (color shr 3 and 31)

        /** Spreads 5 bits over 8, so that white stays white. */
        fun colorOf(key: Int): Int {
            fun full(bits: Int) = bits shl 3 or (bits shr 2)
            return full(key shr 10) shl 16 or (full(key shr 5 and 31) shl 8) or full(key and 31)
        }

        fun channel(color: Int, index: Int) = color shr (16 - 8 * index) and 0xFF
    }
}

/** The compression that GIF uses, for 256 colors. */
private class LzwWriter(private val output: OutputStream) {
    private val block = ByteArray(255)
    private var blockSize = 0
    private var bits = 0
    private var bitCount = 0

    /** The known sequences, each as an earlier one and what follows it. */
    private val table = IntArray(4096 * 256)
    private val touched = IntArray(4096)
    private var touchedCount = 0

    fun write(indices: ByteArray) {
        output.write(8)
        var codeSize = 9
        var next = END + 1
        put(CLEAR, codeSize)
        var current = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val color = indices[i].toInt() and 0xFF
            val key = current shl 8 or color
            val known = table[key]
            if (known != 0) {
                current = known
                continue
            }
            put(current, codeSize)
            if (next < 4096) {
                if (next == 1 shl codeSize) codeSize++
                table[key] = next++
                touched[touchedCount++] = key
            } else {
                put(CLEAR, codeSize)
                forget()
                codeSize = 9
                next = END + 1
            }
            current = color
        }
        put(current, codeSize)
        // The reader adds a sequence for the last code too, which can make codes longer.
        if (next == 1 shl codeSize && codeSize < 12) codeSize++
        put(END, codeSize)
        if (bitCount > 0) putByte(bits and 0xFF)
        bits = 0
        bitCount = 0
        flush()
        output.write(0)
        forget()
    }

    private fun forget() {
        for (i in 0 until touchedCount) table[touched[i]] = 0
        touchedCount = 0
    }

    private fun put(code: Int, size: Int) {
        bits = bits or (code shl bitCount)
        bitCount += size
        while (bitCount >= 8) {
            putByte(bits and 0xFF)
            bits = bits ushr 8
            bitCount -= 8
        }
    }

    private fun putByte(value: Int) {
        block[blockSize++] = value.toByte()
        if (blockSize == block.size) flush()
    }

    private fun flush() {
        if (blockSize == 0) return
        output.write(blockSize)
        output.write(block, 0, blockSize)
        blockSize = 0
    }

    private companion object {
        const val CLEAR = 256
        const val END = 257
    }
}
