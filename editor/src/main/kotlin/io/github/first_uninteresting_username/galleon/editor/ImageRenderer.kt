package io.github.first_uninteresting_username.galleon.editor

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.IOException
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** An image small enough to show while editing. */
class Preview(
    val bitmap: Bitmap,
    /** The upright size of the full image. */
    val fullSize: PixelSize,
    /** The real type of the file, whatever its name says. */
    val mimeType: String,
)

enum class OutputFormat(val mimeType: String, val extension: String) {
    Jpeg("image/jpeg", "jpg"),
    Png("image/png", "png"),
}

class RenderResult(val format: OutputFormat, val size: PixelSize, val lostHdr: Boolean)

class NotEnoughMemoryException : IOException("Not enough free memory for an image of this size")

fun loadPreview(source: ImageDecoder.Source): Preview {
    lateinit var fullSize: PixelSize
    lateinit var mimeType: String
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        fullSize = PixelSize(info.size.width, info.size.height)
        mimeType = info.mimeType
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = sqrt(PREVIEW_PIXELS / (fullSize.width.toDouble() * fullSize.height))
        if (scale < 1) {
            decoder.setTargetSize(
                (fullSize.width * scale).roundToInt().coerceAtLeast(1),
                (fullSize.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
    return Preview(bitmap, fullSize, mimeType)
}

/**
 * Applies [document] to the full-size [source] and writes the result to [output].
 *
 * Without a [format], JPEG and PNG stay as they are. Others become JPEG, or PNG if transparent.
 */
fun render(
    context: Context,
    source: ImageDecoder.Source,
    document: EditDocument,
    output: File,
    format: OutputFormat? = null,
): RenderResult {
    lateinit var mimeType: String
    val original = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        // The decoded image and the result are in memory together, at 4 bytes per pixel each.
        var needed = info.size.width.toLong() * info.size.height * 4 * 2
        // A tile is held three times: before, on and after the GPU.
        if (!document.keepsColors) needed += TILE_SIZE.toLong() * TILE_SIZE * 4 * 3
        if (needed > availableMemory(context)) throw NotEnoughMemoryException()
        mimeType = info.mimeType
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val actualFormat = format ?: when {
        mimeType == OutputFormat.Jpeg.mimeType -> OutputFormat.Jpeg
        mimeType == OutputFormat.Png.mimeType || original.hasAlpha() -> OutputFormat.Png
        else -> OutputFormat.Jpeg
    }
    val hadGainmap = Build.VERSION.SDK_INT >= 34 && original.hasGainmap()
    val isHdr = Build.VERSION.SDK_INT >= 34 && original.colorSpace.let {
        it == ColorSpace.get(ColorSpace.Named.BT2020_PQ) ||
            it == ColorSpace.get(ColorSpace.Named.BT2020_HLG)
    }
    val result = applyEdit(original, document)
    original.recycle()
    val compressFormat = when (actualFormat) {
        OutputFormat.Jpeg -> Bitmap.CompressFormat.JPEG
        OutputFormat.Png -> Bitmap.CompressFormat.PNG
    }
    output.outputStream().use {
        if (!result.compress(compressFormat, JPEG_QUALITY, it)) throw IOException("Encoding failed")
        it.fd.sync()
    }
    val size = PixelSize(result.width, result.height)
    result.recycle()
    // Only JPEG files can carry a gain map.
    val keptGainmap = hadGainmap && actualFormat == OutputFormat.Jpeg
    return RenderResult(actualFormat, size, lostHdr = isHdr || (hadGainmap && !keptGainmap))
}

/** Moves the image so that the middle of the crop box is at the origin, turned as in the output. */
internal fun outputMatrix(geometry: Geometry, centerX: Float, centerY: Float) = Matrix().apply {
    setTranslate(-centerX, -centerY)
    postRotate(geometry.angle)
    if (geometry.flipped) postScale(-1f, 1f)
    postRotate(90f * geometry.quarterTurns)
}

internal fun applyEdit(original: Bitmap, document: EditDocument): Bitmap {
    val geometry = document.geometry
    val boxWidth = (geometry.width * original.width).roundToInt().coerceIn(1, original.width)
    val boxHeight = (geometry.height * original.height).roundToInt().coerceIn(1, original.height)
    var centerX = geometry.centerX * original.width
    var centerY = geometry.centerY * original.height
    if (geometry.angle == 0f) {
        // Whole pixels, so that nothing is blurred.
        val left = (centerX - boxWidth / 2f).roundToInt().coerceIn(0, original.width - boxWidth)
        val top = (centerY - boxHeight / 2f).roundToInt().coerceIn(0, original.height - boxHeight)
        centerX = left + boxWidth / 2f
        centerY = top + boxHeight / 2f
    }
    val width = if (geometry.isSideways) boxHeight else boxWidth
    val height = if (geometry.isSideways) boxWidth else boxHeight
    val matrix = outputMatrix(geometry, centerX, centerY).apply {
        postTranslate(width / 2f, height / 2f)
    }

    // Deep color formats can't be drawn on here or saved as JPEG.
    val keepsColors = original.config == Bitmap.Config.ARGB_8888
    val colorSpace = original.colorSpace
        .takeIf { keepsColors && (document.keepsColors || canColorIn(it)) }
        ?: ColorSpace.get(ColorSpace.Named.SRGB)
    val result = createBitmap(
        width,
        height,
        Bitmap.Config.ARGB_8888,
        original.hasAlpha(),
        colorSpace,
    )
    drawTransformed(original, result, matrix, smooth = geometry.angle != 0f)
    applyColors(result, document)
    val marksToResult = Matrix().apply {
        val scale = 1 / unitsPerPixel(PixelSize(original.width, original.height))
        setScale(scale, scale)
        postConcat(matrix)
    }
    if (document.marks.isNotEmpty()) {
        MarkPainter(original, isOnScreen = false).draw(Canvas(result), document, marksToResult)
    }
    if (Build.VERSION.SDK_INT >= 34) {
        original.gainmap?.let {
            val saturation = remainingSaturation(document)
            val gainmap = transformGainmap(it, original, result, matrix, saturation)
            coverGainmap(gainmap, result, document, marksToResult)
            result.gainmap = gainmap
        }
    }
    return result
}

/** How much color the edit leaves, from 0 for black and white up to 1. */
private fun remainingSaturation(document: EditDocument): Float {
    val own = 1 + min(0f, document.adjustments.saturation)
    val filter = document.filter ?: return own
    return own * (1 + min(0f, filter.filter.look.saturation) * filter.strength)
}

/** Fills all of [to]. A shader repeats edge pixels where rounding would leave gaps. */
private fun drawTransformed(
    from: Bitmap,
    to: Bitmap,
    matrix: Matrix,
    smooth: Boolean,
    colorFilter: ColorFilter? = null,
) {
    val shader = BitmapShader(from, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    shader.setLocalMatrix(matrix)
    shader.filterMode =
        if (smooth) BitmapShader.FILTER_MODE_LINEAR else BitmapShader.FILTER_MODE_NEAREST
    val paint = Paint().apply {
        this.shader = shader
        this.colorFilter = colorFilter
    }
    Canvas(to).drawPaint(paint)
}

/**
 * A gain map is a second, usually smaller, image that brightens the first on HDR screens.
 *
 * It can brighten each color differently, which would tint a black and white image. So it loses as
 * much color as the image does.
 */
@RequiresApi(34)
private fun transformGainmap(
    gainmap: Gainmap,
    original: Bitmap,
    result: Bitmap,
    matrix: Matrix,
    saturation: Float,
): Gainmap {
    val contents = gainmap.gainmapContents
    val scaleX = original.width / contents.width.toFloat()
    val scaleY = original.height / contents.height.toFloat()
    val width = (result.width / scaleX).roundToInt().coerceAtLeast(1)
    val height = (result.height / scaleY).roundToInt().coerceAtLeast(1)
    val transformed = createBitmap(
        width,
        height,
        contents.config ?: Bitmap.Config.ARGB_8888,
    )
    val gainmapMatrix = Matrix().apply {
        setScale(scaleX, scaleY)
        postConcat(matrix)
        postScale(width / result.width.toFloat(), height / result.height.toFloat())
    }
    // Those with a single channel have no color to lose.
    val desaturate = if (saturation < 1 && contents.config != Bitmap.Config.ALPHA_8) {
        ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation) })
    } else {
        null
    }
    fun evened(channels: FloatArray) = channels.average().toFloat().let { mean ->
        FloatArray(3) { mean + (channels[it] - mean) * saturation }
    }
    drawTransformed(contents, transformed, gainmapMatrix, smooth = true, desaturate)
    return Gainmap(transformed).apply {
        evened(gainmap.ratioMin).let { setRatioMin(it[0], it[1], it[2]) }
        evened(gainmap.ratioMax).let { setRatioMax(it[0], it[1], it[2]) }
        evened(gainmap.gamma).let { setGamma(it[0], it[1], it[2]) }
        evened(gainmap.epsilonSdr).let { setEpsilonSdr(it[0], it[1], it[2]) }
        evened(gainmap.epsilonHdr).let { setEpsilonHdr(it[0], it[1], it[2]) }
        displayRatioForFullHdr = gainmap.displayRatioForFullHdr
        minDisplayRatioForHdrTransition = gainmap.minDisplayRatioForHdrTransition
        if (Build.VERSION.SDK_INT >= 36) {
            gainmapDirection = gainmap.gainmapDirection
            alternativeImagePrimaries = gainmap.alternativeImagePrimaries
        }
    }
}

/**
 * Stops the brightening wherever marks are. The gain map shows the outlines of what was in the
 * photo, so it could otherwise give away hidden areas.
 */
@RequiresApi(34)
private fun coverGainmap(
    gainmap: Gainmap,
    result: Bitmap,
    document: EditDocument,
    marksToResult: Matrix,
) {
    // Highlighters let the photo through, and its brightness too.
    val marks = document.marks
        .filterNot { it is StrokeMark && it.isHighlighter }
        // How an area is hidden makes no difference here.
        .map { if (it is HiddenMark) it.copy(style = HideStyle.Solid) else it }
        .map { it.withColor(Color.BLACK) }
    if (marks.isEmpty()) return
    val contents = gainmap.gainmapContents
    val mask = createBitmap(contents.width, contents.height)
    val matrix = Matrix(marksToResult).apply {
        postScale(
            contents.width / result.width.toFloat(),
            contents.height / result.height.toFloat(),
        )
    }
    MarkPainter(mask, isOnScreen = false).draw(Canvas(mask), EditDocument(marks = marks), matrix)

    // The stored value that stands for no brightening.
    val ratioMin = gainmap.ratioMin
    val ratioMax = gainmap.ratioMax
    val gamma = gainmap.gamma
    val neutral = IntArray(3) {
        val range = ln(ratioMax[it]) - ln(ratioMin[it])
        val position = if (range == 0f) 0f else (-ln(ratioMin[it]) / range).coerceIn(0f, 1f)
        (position.pow(gamma[it]) * 255).roundToInt()
    }
    val alphaMask = mask.extractAlpha()
    Canvas(contents).apply {
        drawBitmap(alphaMask, 0f, 0f, Paint().apply { blendMode = BlendMode.DST_OUT })
        val fill = Paint().apply {
            blendMode = BlendMode.PLUS
            color = if (contents.config == Bitmap.Config.ALPHA_8) {
                Color.argb(neutral[0], 0, 0, 0)
            } else {
                Color.rgb(neutral[0], neutral[1], neutral[2])
            }
        }
        drawBitmap(alphaMask, 0f, 0f, fill)
    }
}

private fun availableMemory(context: Context): Long {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return info.availMem - info.threshold
}

private const val JPEG_QUALITY = 95
private const val PREVIEW_PIXELS = 12_000_000.0
