package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withMatrix
import androidx.core.graphics.withSave
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.InProgressStroke
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws marks both on screen and in exports. [image] is only read for blurring and pixelating. */
internal class MarkPainter(private val image: Bitmap, private val isOnScreen: Boolean) {
    private val strokes = CanvasStrokeRenderer.create()
    private val reduced by lazy { image.reduced(REDUCED_SIDE) }
    private val pixels by lazy {
        IntArray(reduced.width * reduced.height).also {
            reduced.getPixels(it, 0, reduced.width, 0, 0, reduced.width, reduced.height)
        }
    }
    private val colors by lazy(::ColorShader)
    private val patches = LruCache<Pair<Box, HideStyle>, Bitmap>(20)

    /** [toCanvas] turns the coordinates of marks into those of [canvas]. */
    fun draw(canvas: Canvas, document: EditDocument, toCanvas: Matrix) {
        val pixel = 1 / toCanvas.mapRadius(1f)
        canvas.withMatrix(toCanvas) {
            for (mark in document.marks) if (mark is HiddenMark) drawHidden(mark, document, pixel)
            for (mark in document.marks) if (mark !is HiddenMark) drawMark(mark, toCanvas)
        }
    }

    fun draw(canvas: Canvas, stroke: InProgressStroke, toCanvas: Matrix) =
        canvas.withMatrix(toCanvas) { strokes.draw(canvas, stroke, toCanvas) }

    private fun Canvas.drawMark(mark: Mark, toCanvas: Matrix) {
        when (mark) {
            is StrokeMark -> {
                val placement = Matrix().apply {
                    setTranslate(-mark.ink.center.x, -mark.ink.center.y)
                    postScale(mark.scale, mark.scale)
                    postRotate(mark.angle)
                    postTranslate(mark.x, mark.y)
                }
                val stroke =
                    mark.ink.strokeWith(brushOf(mark.color, mark.size, mark.isHighlighter))
                withMatrix(placement) {
                    // The renderer needs to know how much the canvas is enlarged.
                    placement.postConcat(toCanvas)
                    strokes.draw(this, stroke, placement)
                }
            }
            is LineMark -> drawLine(mark)
            is ShapeMark -> withBox(mark.box) {
                val area = areaOf(mark.box, 0f)
                val paint = outline(mark.color, mark.size)
                if (mark.isEllipse) drawOval(area, paint) else drawRect(area, paint)
            }
            is TextMark -> withSave {
                translate(mark.x, mark.y)
                rotate(mark.angle)
                val scale = mark.size / TextShape.FONT_SIZE
                scale(if (mark.isFlipped) -scale else scale, scale)
                TextShape.of(mark.text).draw(this, mark.color)
            }
            is HiddenMark -> Unit
        }
    }

    private fun Canvas.drawLine(mark: LineMark) {
        val paint = outline(mark.color, mark.size)
        drawLine(mark.startX, mark.startY, mark.endX, mark.endY, paint)
        if (!mark.isArrow) return
        val end = Vector(mark.endX, mark.endY)
        val line = end - Vector(mark.startX, mark.startY)
        val length = min(mark.size * 5, line.length)
        val direction = atan2(line.y, line.x) * 180 / PI.toFloat()
        for (side in listOf(-1, 1)) {
            val tip = end + Vector(-length, 0f).turned(direction + side * 32)
            drawLine(end.x, end.y, tip.x, tip.y, paint)
        }
    }

    private fun Canvas.drawHidden(mark: HiddenMark, document: EditDocument, pixel: Float) =
        withBox(mark.box) {
            // Larger, so that no pixel at the edge keeps a part of what was there. Straightening
            // spreads each one over its neighbors.
            val area = areaOf(mark.box, 2.5f * pixel)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            if (mark.style == HideStyle.Solid) {
                paint.color = mark.color
                drawRect(area, paint)
                return@withBox
            }
            val key = mark.box to mark.style
            var patch = patches[key]
                ?: patchOf(reduced, pixels, mark.box, mark.style).also { patches.put(key, it) }
            if (!isOnScreen && !document.keepsColors) {
                patch = patch.copy(Bitmap.Config.ARGB_8888, true)
                applyColors(patch, document)
            }
            val shader = BitmapShader(patch, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.filterMode = if (mark.style == HideStyle.Pixelate) {
                BitmapShader.FILTER_MODE_NEAREST
            } else {
                BitmapShader.FILTER_MODE_LINEAR
            }
            shader.setLocalMatrix(
                Matrix().apply {
                    setTranslate(-patch.width / 2f, -patch.height / 2f)
                    postScale(mark.box.width / patch.width, mark.box.height / patch.height)
                },
            )
            if (isOnScreen) {
                // Transparent images are shown on black.
                drawRect(area, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
                paint.shader =
                    if (document.keepsColors) shader else colors.update(shader, document)
            } else {
                // Replaces what is beneath, even where the patch is transparent.
                paint.blendMode = BlendMode.SRC
                paint.shader = shader
            }
            drawRect(area, paint)
        }

    private companion object {
        const val REDUCED_SIDE = 1024
    }
}

private inline fun Canvas.withBox(box: Box, draw: Canvas.() -> Unit) = withSave {
    translate(box.x, box.y)
    rotate(box.angle)
    draw()
}

private fun areaOf(box: Box, margin: Float) = RectF(
    -box.width / 2 - margin,
    -box.height / 2 - margin,
    box.width / 2 + margin,
    box.height / 2 + margin,
)

private fun outline(color: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    style = Paint.Style.STROKE
    strokeWidth = size
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

/** Text laid out at a fixed size, so that lines break the same way on screen and in the export. */
internal class TextShape private constructor(text: String) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = FONT_SIZE
        typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
        isLinearText = true
        isSubpixelText = true
        hinting = Paint.HINTING_OFF
    }
    private val layout = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, ceil(Layout.getDesiredWidth(text, paint)).toInt())
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .build()

    /** For a text size of 1. */
    val width = layout.width / FONT_SIZE
    val height = layout.height / FONT_SIZE

    @Synchronized
    fun draw(canvas: Canvas, color: Int) = canvas.withSave {
        paint.color = color
        translate(-layout.width / 2f, -layout.height / 2f)
        layout.draw(this)
    }

    companion object {
        const val FONT_SIZE = 100f
        private val shapes = LruCache<String, TextShape>(30)

        fun of(text: String): TextShape = shapes[text] ?: TextShape(text).also { shapes.put(text, it) }
    }
}

/** A copy whose sides are at most [side] long. Halves repeatedly, so that every pixel counts. */
internal fun Bitmap.reduced(side: Int): Bitmap {
    val colorSpace = colorSpace?.takeIf { config == Bitmap.Config.ARGB_8888 && canColorIn(it) }
    var result = if (colorSpace != null) {
        this
    } else {
        // Deep color formats, or colors that the GPU can't draw in.
        createBitmap(width, height, Bitmap.Config.ARGB_8888, hasAlpha())
            .also { Canvas(it).drawBitmap(this, 0f, 0f, null) }
    }
    while (max(result.width, result.height) > side) {
        val factor = max(0.5f, side / max(result.width, result.height).toFloat())
        result = result.scale(
            (result.width * factor).roundToInt().coerceAtLeast(1),
            (result.height * factor).roundToInt().coerceAtLeast(1),
        )
    }
    return result
}

/**
 * A tiny image of what is beneath [box], with most detail averaged away. It covers the box when
 * enlarged.
 */
private fun patchOf(image: Bitmap, pixels: IntArray, box: Box, style: HideStyle): Bitmap {
    val longSide = max(image.width, image.height)
    val scale = longSide / MARK_UNITS
    // Coarser for large areas, such as faces that fill the image.
    val cell = max(longSide / 80f, min(box.width, box.height) * scale / 6)
    val isBlurred = style == HideStyle.Blur
    val step = if (isBlurred) cell / BLUR_STEPS else cell
    val columns = (box.width * scale / step).roundToInt().coerceIn(1, MAX_CELLS)
    val rows = (box.height * scale / step).roundToInt().coerceIn(1, MAX_CELLS)
    val samples = ceil(step).toInt().coerceIn(1, 12)

    // Alpha, red, green and blue, with the colors multiplied by alpha.
    var cells = FloatArray(columns * rows * 4)
    for (row in 0 until rows) for (column in 0 until columns) {
        val index = (row * columns + column) * 4
        for (i in 0 until samples) for (j in 0 until samples) {
            val local = Vector(
                ((column + (i + 0.5f) / samples) / columns - 0.5f) * box.width,
                ((row + (j + 0.5f) / samples) / rows - 0.5f) * box.height,
            )
            val point = (box.center + local.turned(box.angle)) * scale
            val x = point.x.toInt().coerceIn(0, image.width - 1)
            val y = point.y.toInt().coerceIn(0, image.height - 1)
            val color = pixels[y * image.width + x]
            val alpha = Color.alpha(color) / 255f
            cells[index] += alpha
            cells[index + 1] += Color.red(color) * alpha
            cells[index + 2] += Color.green(color) * alpha
            cells[index + 3] += Color.blue(color) * alpha
        }
    }
    if (isBlurred) {
        // Three passes come close to a Gaussian blur.
        repeat(3) { cells = averaged(averaged(cells, columns, rows, true), columns, rows, false) }
    }
    val total = samples * samples
    val colors = IntArray(columns * rows) {
        val alpha = cells[it * 4]
        fun channel(offset: Int) =
            if (alpha <= 0) 0 else (cells[it * 4 + offset] / alpha).roundToInt().coerceIn(0, 255)
        Color.argb((alpha / total * 255).roundToInt(), channel(1), channel(2), channel(3))
    }
    val patch = createBitmap(
        columns,
        rows,
        Bitmap.Config.ARGB_8888,
        image.hasAlpha(),
        checkNotNull(image.colorSpace),
    )
    patch.setPixels(colors, 0, columns, 0, 0, columns, rows)
    return patch
}

/** Replaces each cell with the average of its neighbors in one direction. */
private fun averaged(cells: FloatArray, columns: Int, rows: Int, isAcross: Boolean): FloatArray {
    val result = FloatArray(cells.size)
    for (row in 0 until rows) for (column in 0 until columns) for (channel in 0 until 4) {
        var sum = 0f
        for (offset in -BLUR_STEPS..BLUR_STEPS) {
            val x = if (isAcross) (column + offset).coerceIn(0, columns - 1) else column
            val y = if (isAcross) row else (row + offset).coerceIn(0, rows - 1)
            sum += cells[(y * columns + x) * 4 + channel]
        }
        result[(row * columns + column) * 4 + channel] = sum / (2 * BLUR_STEPS + 1)
    }
    return result
}

private const val BLUR_STEPS = 3
private const val MAX_CELLS = 300
