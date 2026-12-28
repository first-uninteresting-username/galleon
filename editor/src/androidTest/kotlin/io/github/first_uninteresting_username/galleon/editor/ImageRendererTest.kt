package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageRendererTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val input = File(context.cacheDir, "input")
    private val output = File(context.cacheDir, "output")

    @After
    fun deleteFiles() {
        input.delete()
        output.delete()
    }

    @Test
    fun turnsAndFlipsWithoutChangingPixels() {
        // Red is top left, green top right, blue bottom left, white bottom right.
        val image = quarters(60, 40)
        val left = applyGeometry(image, Geometry().rotatedLeft())
        assertEquals(PixelSize(40, 60), PixelSize(left.width, left.height))
        assertEquals(listOf(Color.GREEN, Color.WHITE, Color.RED, Color.BLUE), corners(left))

        val mirrored = applyGeometry(image, Geometry().rotatedLeft().mirrored())
        assertEquals(listOf(Color.WHITE, Color.GREEN, Color.BLUE, Color.RED), corners(mirrored))
    }

    @Test
    fun cropsExactPixels() {
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) for (x in 0 until 64) image.setPixel(x, y, Color.rgb(x, y, 7))
        val box = Geometry(centerX = 20f / 64, centerY = 30f / 64, width = 10f / 64, height = 20f / 64)
        val result = applyGeometry(image, box)
        assertEquals(PixelSize(10, 20), PixelSize(result.width, result.height))
        for (y in 0 until 20) for (x in 0 until 10) {
            assertEquals(Color.rgb(15 + x, 20 + y, 7), result.getPixel(x, y))
        }
    }

    @Test
    fun straightenedImagesHaveNoEmptyEdges() {
        val image = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.RED)
        val math = CropMath(PixelSize(300, 200))
        for (angle in -45..45 step 5) {
            val result = applyGeometry(image, math.fitted(Geometry(angle = angle.toFloat())))
            assertTrue("$angle", corners(result).all { it == Color.RED })
        }
    }

    @Test
    fun keepsTransparencyAndWideColor() {
        val p3 = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888, true, p3)
        image.setPixel(3, 3, Color.RED)
        save(image, Bitmap.CompressFormat.PNG)
        val result = render(context, source(input), EditDocument(), output)
        val decoded = decode(output)
        assertEquals(OutputFormat.Png, result.format)
        assertEquals(p3, decoded.colorSpace)
        assertEquals(0, decoded.getPixel(10, 10))
        assertEquals(Color.RED, decoded.getPixel(3, 3))
    }

    @Test
    fun cropsHdrGainMapsWithTheImage() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        for (config in listOf(Bitmap.Config.ALPHA_8, Bitmap.Config.ARGB_8888)) {
            val image = quarters(800, 600)
            // Bright on the left half only.
            val contents = Bitmap.createBitmap(200, 150, config)
            Canvas(contents).apply {
                if (config != Bitmap.Config.ALPHA_8) drawColor(Color.BLACK)
                drawRect(0f, 0f, 100f, 150f, Paint().apply { color = Color.WHITE })
            }
            image.gainmap = Gainmap(contents).apply { setRatioMax(4f, 4f, 4f) }
            save(image, Bitmap.CompressFormat.JPEG)

            // After turning left, the original's left half is at the bottom.
            val document = EditDocument(geometry = Geometry(width = 0.5f).rotatedLeft())
            val result = render(context, source(input), document, output)
            assertEquals(false, result.lostHdr)
            val decoded = decode(output)
            assertEquals(PixelSize(600, 400), PixelSize(decoded.width, decoded.height))
            val gainmap = decoded.gainmap
            assertNotNull(gainmap)
            assertEquals(4f, gainmap!!.ratioMax[0], 0.1f)
            val map = gainmap.gainmapContents
            assertEquals(PixelSize(150, 100), PixelSize(map.width, map.height))
            assertTrue(gain(map, 75, 90) > 240)
            assertTrue(gain(map, 75, 10) < 15)
        }
    }

    @Test
    fun exportsFiftyMegapixels() {
        val large = quarters(8160, 6144)
        save(large, Bitmap.CompressFormat.JPEG)
        large.recycle()
        val math = CropMath(PixelSize(8160, 6144))
        val started = System.nanoTime()
        for (geometry in listOf(Geometry().rotatedLeft(), math.fitted(Geometry(angle = 3f)))) {
            render(context, source(input), EditDocument(geometry = geometry), output)
        }
        println("Two 50 MP exports took ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(PixelSize(8160, 6144), loadPreview(source(input)).fullSize)
    }

    @Test
    fun previewMatchesExport() {
        val image = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        for (y in 0 until 900) for (x in 0 until 1200) {
            image.setPixel(x, y, Color.rgb(x * 255 / 1200, y * 255 / 900, 90))
        }
        val half = Bitmap.createScaledBitmap(image, 600, 450, true)
        val geometry = CropMath(PixelSize(1200, 900)).fitted(Geometry(angle = -17f).mirrored())
        val full = applyGeometry(image, geometry)
        val small = applyGeometry(half, geometry)
        for (y in 1 until small.height - 1 step 9) for (x in 1 until small.width - 1 step 9) {
            val a = small.getPixel(x, y)
            val b = full.getPixel(
                (x * full.width / small.width).coerceAtMost(full.width - 1),
                (y * full.height / small.height).coerceAtMost(full.height - 1),
            )
            assertTrue(abs(Color.red(a) - Color.red(b)) <= 2)
            assertTrue(abs(Color.green(a) - Color.green(b)) <= 2)
        }
    }

    @Test
    fun blackAndWhiteTakesTheColorOutOfHdrGainMaps() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        val image = quarters(400, 300)
        val contents = Bitmap.createBitmap(100, 75, Bitmap.Config.ARGB_8888)
        contents.eraseColor(Color.rgb(200, 100, 50))
        image.gainmap = Gainmap(contents).apply { setRatioMax(8f, 4f, 2f) }
        val result = applyEdit(image, EditDocument(filter = AppliedFilter(Filter.Mono)))
        val gainmap = result.gainmap!!
        assertEquals(gainmap.ratioMax[0], gainmap.ratioMax[2], 0.001f)
        val pixel = gainmap.gainmapContents.getPixel(50, 40)
        assertEquals(Color.red(pixel), Color.blue(pixel))
        assertTrue(Color.red(pixel) in 90..140)
    }

    @Test
    fun exportsFiftyMegapixelsWithColors() {
        val large = quarters(8160, 6144)
        save(large, Bitmap.CompressFormat.JPEG)
        large.recycle()
        val document = EditDocument(
            adjustments = Adjustments(exposure = 0.2f, shadows = 0.5f),
            filter = AppliedFilter(Filter.Film),
        )
        val started = System.nanoTime()
        render(context, source(input), document, output)
        println("A 50 MP export with colors took ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(PixelSize(8160, 6144), loadPreview(source(output)).fullSize)
    }

    private fun applyGeometry(image: Bitmap, geometry: Geometry) =
        applyEdit(image, EditDocument(geometry = geometry))

    private fun gain(map: Bitmap, x: Int, y: Int) = map.getPixel(x, y).let {
        if (map.config == Bitmap.Config.ALPHA_8) Color.alpha(it) else Color.red(it)
    }

    private fun quarters(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint()
        val x = width / 2f
        val y = height / 2f
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawRect(0f, 0f, x, y, paint.apply { color = Color.RED })
            drawRect(x, 0f, width.toFloat(), y, paint.apply { color = Color.GREEN })
            drawRect(0f, y, x, height.toFloat(), paint.apply { color = Color.BLUE })
        }
        return bitmap
    }

    private fun corners(bitmap: Bitmap) = listOf(
        bitmap.getPixel(0, 0),
        bitmap.getPixel(bitmap.width - 1, 0),
        bitmap.getPixel(0, bitmap.height - 1),
        bitmap.getPixel(bitmap.width - 1, bitmap.height - 1),
    )

    private fun save(bitmap: Bitmap, format: Bitmap.CompressFormat) =
        input.outputStream().use { bitmap.compress(format, 100, it) }

    private fun source(file: File) = ImageDecoder.createSource(file)

    private fun decode(file: File) = ImageDecoder.decodeBitmap(source(file)) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
}
