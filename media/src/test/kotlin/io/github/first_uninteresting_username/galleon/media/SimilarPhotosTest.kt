package io.github.first_uninteresting_username.galleon.media

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarPhotosTest {
    /** Smooth shapes that differ with [seed], seen from a camera moved by [shift]. */
    private fun scene(
        seed: Int,
        width: Int = 256,
        height: Int = 192,
        shift: Float = 0f,
        noise: Int = 0,
        brighter: Int = 0,
    ): Signature {
        val random = Random(seed)
        val waves = List(6) { List(4) { random.nextFloat() } }
        val grain = Random(seed + noise)
        val pixels = IntArray(width * height) { i ->
            val x = (i % width).toFloat() / width + shift
            val y = (i / width).toFloat() / height
            val light = waves.sumOf { (across, down, phase, strength) ->
                strength * sin(2 * PI * (across * 4 * x + down * 4 * y + phase))
            }
            val grained = if (noise == 0) 0 else grain.nextInt(-noise, noise + 1)
            gray((128 + 25 * light).toInt() + grained + brighter)
        }
        return Signature.of(pixels, width, height)
    }

    private fun gray(value: Int) = value.coerceIn(0, 255) * 0x010101

    private fun flat(value: Int) = Signature.of(IntArray(100 * 100) { gray(value) }, 100, 100)

    /** White pages with a dark bar on top, and lines of text that differ with [seed]. */
    private fun page(seed: Int): Signature {
        val random = Random(seed)
        val ends = List(20) { random.nextInt(20, 100) }
        val pixels = IntArray(100 * 200) { i ->
            val x = i % 100
            val y = i / 100
            gray(if (y < 12) 40 else if (y % 10 in 3..6 && x < ends[y / 10]) 110 else 250)
        }
        return Signature.of(pixels, 100, 200)
    }

    @Test
    fun resizedNoisyAndBrighterCopiesMatch() {
        for (seed in 1..50) {
            val original = scene(seed)
            assertTrue(original.isCopyOf(scene(seed, width = 128, height = 96)))
            assertTrue(original.isCopyOf(scene(seed, noise = 10)))
            assertTrue(original.isCopyOf(scene(seed, brighter = 8)))
        }
    }

    @Test
    fun differentPhotosDoNotMatch() {
        val scenes = (1..150).map { scene(it) }
        for (i in scenes.indices) for (j in 0..<i) {
            assertFalse(scenes[i].isCopyOf(scenes[j]))
            assertFalse(scenes[i].isRetakeOf(scenes[j]))
        }
    }

    @Test
    fun pagesWithDifferentTextAreNotCopies() {
        val pages = (1..60).map(::page)
        for (i in pages.indices) for (j in 0..<i) assertFalse(pages[i].isCopyOf(pages[j]))
    }

    @Test
    fun photosWithoutDetailMatchByColor() {
        assertTrue(flat(5).isCopyOf(flat(8)))
        assertFalse(flat(5).isCopyOf(flat(200)))
        assertFalse(flat(128).isCopyOf(scene(1)))
    }

    @Test
    fun shapeMatters() {
        assertFalse(scene(1).isRetakeOf(scene(1, width = 192, height = 256)))
    }

    @Test
    fun slightlyMovedPhotosMatchOnlyWhenTakenTogether() {
        val still = scene(3)
        val moved = scene(3, shift = 0.02f)
        assertTrue(still.isRetakeOf(moved))
        val pair = listOf(still, moved)
        assertEquals(1, group(listOf(photo(1, 30_000), photo(2, 0)), pair).size)
        // An hour apart they would have to be copies.
        val movedFar = listOf(still, scene(3, shift = 0.035f))
        assertTrue(movedFar[0].isRetakeOf(movedFar[1]))
        assertEquals(0, group(listOf(photo(1, 3_600_000), photo(2, 0)), movedFar).size)
        // Nor do screenshots count as taken again.
        val screenshots = listOf(photo(1, 30_000, png = true), photo(2, 0, png = true))
        assertEquals(0, group(screenshots, movedFar).size)
    }

    @Test
    fun theBestPhotoComesFirst() {
        val same = List(4) { scene(1) }
        val photos = listOf(
            photo(1, bytes = 900),
            photo(2, side = 4000, bytes = 100),
            photo(3, side = 4000, bytes = 200),
            photo(4, side = 10, favorite = true),
        )
        assertEquals(listOf(4L, 3L, 2L, 1L), group(photos, same).single().map(MediaItem::id))
    }

    @Test
    fun unreadablePhotosAreLeftOut() {
        val photos = listOf(photo(1), photo(2), photo(3))
        val groups = group(photos, listOf(scene(1), null, scene(1)))
        assertEquals(setOf(1L, 3L), groups.single().map(MediaItem::id).toSet())
    }

    private fun group(photos: List<MediaItem>, signatures: List<Signature?>) =
        runBlocking { groupSimilar(photos, signatures) }

    private fun photo(
        id: Long,
        takenAt: Long = 0,
        side: Int = 1000,
        bytes: Long = 0,
        favorite: Boolean = false,
        png: Boolean = false,
    ) = MediaItem(
        id = id,
        name = "$id",
        mimeType = if (png) "image/png" else "image/jpeg",
        isVideo = false,
        takenAt = takenAt,
        modifiedAt = 0,
        duration = 0,
        albumId = 0,
        albumName = null,
        isFavorite = favorite,
        isTrashed = false,
        width = side,
        height = side,
        bytes = bytes,
    )
}
