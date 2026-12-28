package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.RenderNode
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * After changing how colors look on purpose, run with the instrumentation argument `record=true`,
 * check the new images in the app's files, and copy them to `assets/reference`.
 */
@RunWith(AndroidJUnit4::class)
class ColorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val isRecording =
        InstrumentationRegistry.getArguments().getString("record") == "true"

    @Test
    fun matchesReferenceImages() {
        val documents = buildMap {
            for (adjustment in Adjustment.entries) {
                for ((name, value) in listOf("less" to -1f, "more" to 1f)) {
                    put(
                        "${adjustment.name}-$name",
                        EditDocument(adjustments = adjustment.set(Adjustments(), value)),
                    )
                }
            }
            for (filter in Filter.entries) {
                put("Filter-${filter.name}", EditDocument(filter = AppliedFilter(filter)))
            }
        }
        val failures = documents.mapNotNull { (name, document) ->
            val actual = chart().also { applyColors(it, document) }
            if (isRecording) {
                val folder = File(instrumentation.targetContext.filesDir, "reference")
                folder.mkdirs()
                File(folder, "$name.png").outputStream().use {
                    actual.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                return@mapNotNull null
            }
            val expected = instrumentation.context.assets.open("reference/$name.png")
                .use { BitmapFactory.decodeStream(it) }
            val difference = difference(expected, actual)
            if (difference > 3) "$name differs by $difference" else null
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun neutralValuesChangeNothing() {
        // The smallest strength that isn't skipped.
        val document = EditDocument(filter = AppliedFilter(Filter.Vivid, Float.MIN_VALUE))
        assertTrue(difference(chart(), chart().also { applyColors(it, document) }) <= 1)
    }

    @Test
    fun brighterStaysBrighter() {
        for (adjustment in Adjustment.entries) for (value in listOf(-1f, 1f)) {
            val ramp = Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888)
            for (x in 0..255) ramp.setPixel(x, 0, Color.rgb(x, x, x))
            applyColors(ramp, EditDocument(adjustments = adjustment.set(Adjustments(), value)))
            val levels = (0..255).map { Color.green(ramp.getPixel(it, 0)) }
            // One level of rounding is fine.
            for ((darker, brighter) in levels.zipWithNext()) {
                assertTrue("$adjustment $value", brighter >= darker - 1)
            }
        }
    }

    @Test
    fun tilesHaveNoSeams() {
        val whole = chart(300, 200).also { applyColors(it, STRONG) }
        val tiled = chart(300, 200).also { applyColors(it, STRONG, tileSize = 64) }
        assertTrue(difference(whole, tiled) <= 1)
    }

    @Test
    fun keepsTransparency() {
        val image = Bitmap.createBitmap(4, 1, Bitmap.Config.ARGB_8888)
        image.setPixel(1, 0, Color.argb(128, 200, 100, 50))
        image.setPixel(2, 0, Color.rgb(200, 100, 50))
        applyColors(image, STRONG)
        assertEquals(0, image.getPixel(0, 0))
        assertEquals(128, Color.alpha(image.getPixel(1, 0)))
        // The same color, whether or not it is see-through.
        val opaque = image.getPixel(2, 0)
        assertTrue(abs(Color.red(opaque) - Color.red(image.getPixel(1, 0))) <= 3)
    }

    @Test
    fun wideColorGetsTheSameChanges() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        val p3 = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
        val wide = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888, false, p3)
        Canvas(wide).drawBitmap(chart(), 0f, 0f, null)
        // Stays within sRGB, so that both results can be compared.
        val document = EditDocument(adjustments = Adjustments(exposure = 0.3f, saturation = -0.5f))
        applyColors(wide, document)
        assertEquals(p3, wide.colorSpace)
        val narrow = chart().also { applyColors(it, document) }
        assertTrue(difference(narrow, wide) <= 4)

        // Keeps a green that sRGB doesn't have.
        val green = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888, false, p3)
        green.eraseColor(Color.pack(0f, 1f, 0f, 1f, p3))
        applyColors(green, EditDocument(adjustments = Adjustments(vibrance = 0.5f)))
        val color = green.getColor(0, 0)
        assertTrue("$color", color.green() > 0.98f && color.red() < 0.02f)
    }

    @Test
    fun androidThirteenDrawsTheSame() {
        val expected = chart().also { applyColors(it, STRONG) }
        val actual = chart().also { applyColors(it, STRONG, draw = ::drawWithImageReader) }
        assertTrue(difference(expected, actual) <= 1)
    }

    @Test
    fun screenMatchesExport() {
        val exported = chart().also { applyColors(it, STRONG) }
        val painter = ImagePainter(chart())
        val node = RenderNode("screen").apply { setPosition(0, 0, 96, 64) }
        painter.draw(node.beginRecording(), PixelSize(96, 64), Matrix(), STRONG)
        node.endRecording()
        drawWithImageReader(node, ColorSpace.get(ColorSpace.Named.SRGB)) {
            assertTrue(difference(exported, it) <= 1)
        }
    }

    /** Grays on top, then every hue from dark to pale, then skin, sky and leaves. */
    private fun chart(width: Int = 96, height: Int = 64): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) for (x in 0 until width) {
            val across = x / (width - 1f)
            val down = y / (height - 1f)
            val color = when {
                down < 0.2f -> (across * 255).toInt().let { Color.rgb(it, it, it) }
                down < 0.8f -> {
                    val level = (down - 0.2f) / 0.6f
                    Color.HSVToColor(
                        floatArrayOf(
                            across * 360,
                            (2 - 2 * level).coerceAtMost(1f),
                            (0.1f + 2 * level).coerceAtMost(1f),
                        ),
                    )
                }
                else -> PATCHES[(across * PATCHES.size).toInt().coerceAtMost(PATCHES.lastIndex)]
            }
            bitmap.setPixel(x, y, color)
        }
        return bitmap
    }

    private fun difference(a: Bitmap, b: Bitmap): Int {
        assertEquals(PixelSize(a.width, a.height), PixelSize(b.width, b.height))
        return (0 until a.height).maxOf { y ->
            (0 until a.width).maxOf { x ->
                val first = a.getPixel(x, y)
                val second = b.getPixel(x, y)
                maxOf(
                    abs(Color.red(first) - Color.red(second)),
                    abs(Color.green(first) - Color.green(second)),
                    abs(Color.blue(first) - Color.blue(second)),
                )
            }
        }
    }

    private companion object {
        val STRONG = EditDocument(
            adjustments = Adjustments(exposure = 0.3f, shadows = 0.6f, warmth = 0.4f),
            filter = AppliedFilter(Filter.Film, 0.7f),
        )
        val PATCHES = listOf(
            Color.rgb(243, 214, 194),
            Color.rgb(198, 134, 99),
            Color.rgb(94, 58, 42),
            Color.rgb(122, 170, 220),
            Color.rgb(74, 112, 48),
            Color.rgb(230, 126, 34),
        )
    }
}
