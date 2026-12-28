package io.github.first_uninteresting_username.galleon.editor

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val math = CropMath(PixelSize(4000, 3000))

    @Test
    fun straighteningKeepsTheBoxInsideAndReturns() {
        val full = Geometry()
        val tilted = math.fitted(full.copy(angle = 10f))
        assertTrue(math.isInside(tilted))
        assertTrue(tilted.width < 0.9f)
        assertEquals(full, math.fitted(full.copy(angle = 0f)))
    }

    @Test
    fun outputAndImageDistancesAreInverse() {
        val geometry = Geometry(angle = 25f, flipped = true, quarterTurns = 3)
        val back = math.toImage(geometry, math.toOutput(geometry, Vector(30f, -70f)))
        assertEquals(30f, back.x, 0.01f)
        assertEquals(-70f, back.y, 0.01f)
    }

    @Test
    fun rotatingLeftMovesTheRightSideToTheTop() {
        val moved = math.toOutput(Geometry().rotatedLeft(), Vector(10f, 0f))
        assertEquals(0f, moved.x, 0.01f)
        assertEquals(-10f, moved.y, 0.01f)
    }

    @Test
    fun mirroringSwapsLeftAndRightEvenWhenTurned() {
        val turned = Geometry(angle = 12f).rotatedLeft()
        val before = math.toOutput(turned, Vector(10f, 25f))
        val after = math.toOutput(turned.mirrored(), Vector(10f, 25f))
        assertEquals(-before.x, after.x, 0.01f)
        assertEquals(before.y, after.y, 0.01f)
        assertEquals(turned, turned.mirrored().mirrored())
    }

    @Test
    fun aspectUsesTheVisibleOrientation() {
        val (width, height) = math.outputSize(math.withAspect(Geometry().rotatedLeft(), 16f / 9))
        assertEquals(16f / 9, width / height, 0.001f)
    }

    @Test
    fun resizingKeepsTheOppositeSide() {
        val start = Geometry(width = 0.5f, height = 0.5f)
        val resized = math.resized(start, Handle(1, 0), Vector(200f, 90f), aspect = null)
        assertEquals(2200f, math.outputSize(resized).x, 0.1f)
        assertEquals(1500f, math.outputSize(resized).y, 0.1f)
        assertEquals(1000f, resized.centerX * 4000 - 1100, 0.1f)
    }

    @Test
    fun boxesNeverLeaveTheImage() {
        val random = Random(1)
        fun distance() = Vector(random.nextFloat() * 4000 - 2000, random.nextFloat() * 4000 - 2000)
        var geometry = Geometry()
        repeat(5_000) {
            val aspect = if (random.nextBoolean()) null else math.outputSize(geometry).let { it.x / it.y }
            geometry = when (random.nextInt(7)) {
                0 -> geometry.rotatedLeft()
                1 -> geometry.mirrored()
                2 -> math.fitted(geometry.copy(angle = random.nextFloat() * 90 - 45))
                3 -> math.panned(geometry, distance())
                4 -> math.zoomed(geometry, 0.5f + random.nextFloat())
                5 -> math.withAspect(geometry, 0.5f + random.nextFloat())
                else -> math.resized(
                    geometry,
                    Handle(random.nextInt(-1, 2), random.nextInt(-1, 2)),
                    distance(),
                    aspect,
                )
            }
            val (width, height) = math.outputSize(geometry)
            assertTrue("$geometry", math.isInside(geometry))
            assertTrue("$geometry", width > 1 && height > 1)
        }
    }
}
