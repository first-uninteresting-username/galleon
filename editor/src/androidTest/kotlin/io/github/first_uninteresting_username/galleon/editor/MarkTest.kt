package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderNode
import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MarkTest {
    private val size = PixelSize(800, 600)
    private val view = MarkView(Geometry(), MARK_UNITS, reach = 100f, slop = 20f)

    /** Areas on the image that need hiding: upright and tilted. */
    private val secrets = listOf(
        Box(1200f, 1000f, 901f, 403f),
        Box(2700f, 1900f, 700f, 500f, angle = 23f),
    )

    @Test
    fun solidAreasContainNothingOfTheOriginal() {
        val marks = secrets.map { HiddenMark(it, HideStyle.Solid, Color.BLACK) }
        val geometries = listOf(
            Geometry(),
            Geometry(quarterTurns = 1, flipped = true),
            CropMath(size).fitted(Geometry(angle = 7f)),
        )
        for (geometry in geometries) for (adjustments in listOf(Adjustments(), BRIGHTER)) {
            val document = EditDocument(geometry = geometry, adjustments = adjustments, marks = marks)
            val first = applyEdit(photo(secret = Color.WHITE), document)
            val second = applyEdit(photo(secret = Color.RED), document)
            assertEquals("$geometry", 0, difference(first, second))
        }
    }

    @Test
    fun hiddenAreasAreMissingFromHdrGainMaps() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        for (config in listOf(Bitmap.Config.ALPHA_8, Bitmap.Config.ARGB_8888)) {
            for (style in HideStyle.entries) {
                val marks = secrets.map { HiddenMark(it, style, Color.WHITE) }
                fun export(secret: Int): Bitmap {
                    val image = photo(secret)
                    val map = Bitmap.createBitmap(400, 300, config)
                    Canvas(map).apply {
                        drawColor(Color.argb(90, 90, 90, 90))
                        scale(0.5f, 0.5f)
                        drawSecrets(if (secret == Color.WHITE) Color.WHITE else Color.BLACK)
                    }
                    image.gainmap = Gainmap(map)
                    val result = applyEdit(image, EditDocument(marks = marks))
                    return result.gainmap!!.gainmapContents
                }
                val first = export(Color.WHITE)
                val second = export(Color.RED)
                for (box in secrets) for (corner in box.corners + box.center) {
                    // Just inside the corners.
                    val point = (corner + (box.center - corner) * 0.03f) * (400 / MARK_UNITS)
                    val x = point.x.toInt()
                    val y = point.y.toInt()
                    assertEquals("$config $style", first.getPixel(x, y), second.getPixel(x, y))
                }
                // The rest keeps its brightness.
                assertEquals(first.getPixel(5, 5), second.getPixel(5, 5))
                assertTrue(first.getPixel(5, 5) != 0)
            }
        }
    }

    @Test
    fun blurAndPixelateRemoveDetail() {
        val image = photo(Color.WHITE)
        // Fine stripes, about as wide as the lines of small text.
        for (x in 0 until 800) if (x / 3 % 2 == 0) {
            Canvas(image).drawRect(x.toFloat(), 0f, x + 1f, 600f, Paint())
        }
        for (style in listOf(HideStyle.Blur, HideStyle.Pixelate)) {
            val marks = listOf(HiddenMark(Box(2048f, 1536f, 2000f, 1000f), style, Color.BLACK))
            val result = applyEdit(image, EditDocument(marks = marks))
            val levels = (300 until 500).map { Color.green(result.getPixel(it, 300)) }
            assertTrue("$style $levels", levels.max() - levels.min() < 90)
            val before = (300 until 500).map { Color.green(image.getPixel(it, 300)) }
            assertTrue(before.max() - before.min() > 150)
        }
    }

    @Test
    fun screenMatchesExport() {
        val image = photo(Color.GREEN)
        val document = EditDocument(adjustments = BRIGHTER, marks = everyMark())
        val exported = applyEdit(image, document)
        val node = RenderNode("screen").apply { setPosition(0, 0, 800, 600) }
        val canvas = node.beginRecording()
        ImagePainter(image).draw(canvas, size, Matrix(), document)
        val toCanvas = Matrix().apply { setScale(800 / MARK_UNITS, 800 / MARK_UNITS) }
        MarkPainter(image, isOnScreen = true).draw(canvas, document, toCanvas)
        node.endRecording()
        drawWithImageReader(node, ColorSpace.get(ColorSpace.Named.SRGB)) { screen ->
            // The edges of lines are smoothed differently with and without the GPU.
            val shown = pixelsOf(screen)
            val saved = pixelsOf(exported)
            val different = shown.indices.count { difference(shown[it], saved[it]) > 12 }
            assertTrue("$different", different < shown.size / 100)
        }
    }

    @Test
    fun everyMarkCanBeChangedAndDeletedAfterReopening() {
        val document = EditDocument(marks = everyMark())
        val reopened = Json.decodeFromString<EditDocument>(Json.encodeToString(document))
        assertEquals(document, reopened)
        val image = photo(Color.GREEN)
        assertEquals(0, difference(applyEdit(image, document), applyEdit(image, reopened)))

        for (index in reopened.marks.indices) {
            val mark = reopened.marks[index]
            var steps = 0
            val markup = MarkupState(listOf(mark)) { steps++ }
            markup.chooseTool(Tool.Select)
            val point = pointOn(mark)
            markup.tap(point)
            assertEquals("$mark", 0, markup.selected)

            // Drag it from a place that isn't a handle.
            markup.start(point, 0, view)
            markup.move(point + Vector(200f, 100f), 10, view)
            markup.end(view)
            assertEquals("$mark", 1, steps)
            assertTrue((markup.marks[0].frame.center - mark.frame.center - Vector(200f, 100f)).length < 1)

            val handle = markup.marks[0].handles.last()
            markup.start(handle, 0, view)
            markup.move(handle + Vector(150f, 130f), 10, view)
            markup.end(view)
            assertTrue((markup.marks[0].handles.last() - handle - Vector(150f, 130f)).length < 5)

            markup.chooseColor(Color.CYAN)
            assertEquals(Color.CYAN, markup.marks[0].color)
            if (mark.size != null) {
                markup.changeLevel(1f, view)
                assertTrue(markup.marks[0].size!! > mark.size!!)
                assertEquals(1f, markup.level(view)!!, 0.01f)
            }
            markup.deleteSelected()
            assertTrue(markup.marks.isEmpty())
        }
    }

    @Test
    fun gesturesMakeMarksAndCanBeCancelled() {
        val markup = MarkupState(emptyList()) {}
        val drawing = Tool.entries - Tool.Select - Tool.Eraser - Tool.Text
        for (tool in drawing) {
            markup.chooseTool(tool)
            markup.drag(Vector(500f, 500f), Vector(1500f, 1200f))
        }
        assertEquals(drawing.size, markup.marks.size)

        // A second finger cancels what the first one started.
        val before = markup.marks
        markup.chooseTool(Tool.Pen)
        markup.start(Vector(3000f, 100f), 0, view)
        markup.move(Vector(3100f, 100f), 10, view)
        markup.cancel()
        assertEquals(before, markup.marks)
        assertNull(markup.stroke)

        // The eraser leaves hidden areas alone.
        markup.chooseTool(Tool.Eraser)
        repeat(3) { markup.drag(Vector(400f, 1000f), Vector(1600f, 700f)) }
        repeat(3) { markup.drag(Vector(1600f, 700f), Vector(400f, 1000f)) }
        assertTrue(markup.marks.all { it is HiddenMark })
        assertFalse(markup.marks.isEmpty())
    }

    @Test
    fun textIsReadableHoweverTheImageIsTurned() {
        val image = photo(Color.GREEN)
        for (flipped in listOf(false, true)) for (turns in 0..3) {
            val geometry = Geometry(flipped = flipped, quarterTurns = turns)
            val markup = MarkupState(emptyList()) {}
            val here = MarkView(geometry, MARK_UNITS, 100f, 20f)
            markup.chooseTool(Tool.Text)
            markup.chooseColor(Color.WHITE)
            markup.start(Vector(2048f, 1536f), 0, here)
            markup.end(here)
            markup.finishText("L", here)
            markup.changeLevel(1f, here)
            image.eraseColor(Color.BLACK)
            val result = applyEdit(image, EditDocument(geometry = geometry, marks = markup.marks))
            // An L has more at the bottom than at the top, and more on the left than on the right.
            fun light(xs: IntRange, ys: IntRange) =
                ys.sumOf { y -> xs.sumOf { x -> Color.green(result.getPixel(x, y)) } }
            val x = result.width / 2
            val y = result.height / 2
            val all = -150..150
            assertTrue(light(all.of(x), (1..150).of(y)) > light(all.of(x), (-150..-1).of(y)))
            assertTrue(light((-150..-1).of(x), all.of(y)) > light((1..150).of(x), all.of(y)))
        }
    }

    @Test
    fun zoomKeepsThePointBetweenTheFingersInPlace() {
        val image = photo(Color.GREEN)
        val state = EditorState(
            Preview(image, size, "image/png"),
            EditHistory(EditDocument(geometry = Geometry(quarterTurns = 1))),
            EditorMode.Markup,
        ) {}
        state.viewport = Size(1000f, 1000f)
        val screen = Size(1000f, 1000f)
        val focus = androidx.compose.ui.geometry.Offset(60f, -90f)
        val point = floatArrayOf(560f, 410f)
        Matrix().also { state.marksToScreen(screen).invert(it) }.mapPoints(point)
        state.zoomBy(focus, androidx.compose.ui.geometry.Offset.Zero, 3f)
        state.marksToScreen(screen).mapPoints(point)
        assertEquals(560f, point[0], 0.5f)
        assertEquals(410f, point[1], 0.5f)
        assertEquals(3f, state.zoom, 0.001f)
    }

    @Test
    fun marksCanBeAddedAndMovedWithoutGestures() {
        // Sideways and mirrored, so that the directions on the image differ from those on screen.
        val state = EditorState(
            Preview(photo(Color.GREEN), size, "image/png"),
            EditHistory(EditDocument(geometry = Geometry(flipped = true, quarterTurns = 1))),
            EditorMode.Markup,
        ) {}
        val screen = Size(1000f, 1000f)
        state.viewport = screen
        fun onScreen(): FloatArray {
            val center = checkNotNull(state.markup.selectedMark).frame.center
            return floatArrayOf(center.x, center.y).also(state.marksToScreen(screen)::mapPoints)
        }
        for (tool in Tool.entries.filter { it != Tool.Text }) {
            state.markup.chooseTool(tool)
            if (!state.markup.canAddInMiddle) continue
            state.addMarkInMiddle()
            assertEquals(500f, onScreen()[0], 1f)
            assertEquals(500f, onScreen()[1], 1f)
        }
        state.moveSelectedMark(1, 0)
        assertEquals(500f, onScreen()[1], 1f)
        assertTrue(onScreen()[0] > 550f)

        val count = state.markup.marks.size
        val last = state.markup.selected
        repeat(count) { state.markup.selectNext() }
        assertEquals(last, state.markup.selected)
        repeat(count + 1) { state.undo() }
        assertTrue(state.markup.marks.isEmpty())
    }

    private fun IntRange.of(center: Int) = first + center..last + center

    private fun MarkupState.tap(point: Vector) {
        start(point, 0, view)
        end(view)
    }

    private fun MarkupState.drag(from: Vector, to: Vector) {
        start(from, 0, view)
        for (step in 1..20) move(from + (to - from) * (step / 20f), step * 8L, view)
        end(view)
    }

    private fun pointOn(mark: Mark): Vector = when (mark) {
        is StrokeMark -> mark.ink.points.let { it[it.size / 3] }
        is LineMark -> mark.frame.center
        is ShapeMark ->
            if (mark.isEllipse) {
                mark.box.center + Vector(0f, -mark.box.height / 2)
            } else {
                (mark.box.corners[0] + mark.box.corners[1]) * 0.5f
            }
        is TextMark, is HiddenMark -> mark.frame.center
    }

    private fun everyMark(): List<Mark> {
        val markup = MarkupState(emptyList()) {}
        for (tool in listOf(Tool.Pen, Tool.Highlighter)) {
            markup.chooseTool(tool)
            markup.start(Vector(600f, 2300f), 0, view)
            for (i in 1..60) markup.move(Vector(600f + i * 30, 2300f - i * i / 3f), i * 8L, view)
            markup.end(view)
        }
        return markup.marks + listOf(
            LineMark(300f, 300f, 1300f, 700f, Color.RED, 40f, isArrow = true),
            LineMark(1800f, 300f, 2300f, 700f, Color.BLUE, 20f, isArrow = false),
            ShapeMark(Box(3000f, 800f, 900f, 600f, 10f), Color.YELLOW, 30f, isEllipse = false),
            ShapeMark(Box(3000f, 800f, 700f, 400f), Color.MAGENTA, 30f, isEllipse = true),
            TextMark("Galleon\n1234", 3200f, 2400f, 300f, Color.WHITE, angle = -8f),
        ) + HideStyle.entries.mapIndexed { index, style ->
            HiddenMark(Box(700f + index * 1000, 1500f, 800f, 500f, index * 5f), style, Color.BLACK)
        }
    }

    private fun photo(secret: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size.width * size.height) {
            val x = it % size.width
            val y = it / size.width
            Color.rgb(x * 255 / size.width, y * 255 / size.height, 120)
        }
        bitmap.setPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        Canvas(bitmap).drawSecrets(secret)
        return bitmap
    }

    private fun Canvas.drawSecrets(color: Int) {
        scale(size.width / MARK_UNITS, size.width / MARK_UNITS)
        for (box in secrets) {
            save()
            translate(box.x, box.y)
            rotate(box.angle)
            val paint = Paint().apply { this.color = color }
            drawRect(-box.width / 2, -box.height / 2, box.width / 2, box.height / 2, paint)
            restore()
        }
    }

    private fun difference(a: Bitmap, b: Bitmap): Int {
        assertEquals(PixelSize(a.width, a.height), PixelSize(b.width, b.height))
        val first = pixelsOf(a)
        val second = pixelsOf(b)
        return first.indices.maxOf { difference(first[it], second[it]) }
    }

    private fun difference(a: Int, b: Int) = maxOf(
        abs(Color.red(a) - Color.red(b)),
        abs(Color.green(a) - Color.green(b)),
        abs(Color.blue(a) - Color.blue(b)),
    )

    private fun pixelsOf(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private companion object {
        val BRIGHTER = Adjustments(exposure = 0.3f, warmth = 0.4f)
    }
}
