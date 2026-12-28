package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.withMatrix

/** Draws a reduced copy of an image on screen with the colors of an edit. */
internal class ImagePainter(private val bitmap: Bitmap) {
    private val image = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    private val colors = ColorShader()
    private val paint = Paint()

    /** Places an original of [fullSize] with [matrix]. The geometry in [document] is ignored. */
    fun draw(canvas: Canvas, fullSize: PixelSize, matrix: Matrix, document: EditDocument) {
        // The plain image is simpler to draw.
        paint.shader = if (document.keepsColors) image else colors.update(image, document)
        canvas.withMatrix(matrix) {
            scale(
                fullSize.width / bitmap.width.toFloat(),
                fullSize.height / bitmap.height.toFloat(),
            )
            drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        }
    }
}
