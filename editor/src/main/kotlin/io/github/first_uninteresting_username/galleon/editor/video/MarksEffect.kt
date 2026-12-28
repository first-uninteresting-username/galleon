@file:OptIn(UnstableApi::class)

package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.opengl.GLES30
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import io.github.first_uninteresting_username.galleon.editor.Box
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.HiddenMark
import io.github.first_uninteresting_username.galleon.editor.HideStyle
import io.github.first_uninteresting_username.galleon.editor.MARK_UNITS
import io.github.first_uninteresting_username.galleon.editor.Mark
import io.github.first_uninteresting_username.galleon.editor.MarkPainter
import io.github.first_uninteresting_username.galleon.editor.Vector
import io.github.first_uninteresting_username.galleon.editor.plus
import io.github.first_uninteresting_username.galleon.editor.turned
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws the marks of a video, each for as long as it is meant to be seen. */
internal class MarksEffect(private val marks: List<TimedMark>) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = MarksProgram(marks, useHdr)
}

internal class MarksProgram(
    private val marks: List<TimedMark>,
    private val isHdr: Boolean,
) : BaseGlShaderProgram(isHdr, 1) {
    private val copy = glProgram(COPY)
    private val average = glProgram(AVERAGE)
    private val patch = glProgram(PATCH, BOX_VERTEX)
    private val overlay = glProgram(OVERLAY)

    private var size = Size(0, 0)
    private var shown: List<Mark>? = null
    private var drawing: Int? = null

    /** The textures that hold what is left of a blurred or pixelated area. */
    private val patches = mutableMapOf<Size, Patch>()

    private class Patch(val texture: Int, val buffer: Int)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        size = Size(inputWidth, inputHeight)
        shown = null
        return size
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = drawing(presentationTimeUs) {
        val time = presentationTimeUs / 1000
        val current = marks.filter { time >= it.start && time < it.end }.map(TimedMark::mark)
        val target = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, target, 0)

        copy.use()
        copy.setSamplerTexIdUniform("uImage", inputTexId, 0)
        copy.bindAttributesAndUniforms()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Solid areas are part of the drawing, and cover the blurred ones.
        current.forEach { if (it is HiddenMark && it.style != HideStyle.Solid) drawPatch(it, inputTexId, target[0]) }
        drawOverlay(current.filterNot { it is HiddenMark && it.style != HideStyle.Solid })
    }

    private fun drawPatch(mark: HiddenMark, image: Int, target: Int) {
        val longSide = max(size.width, size.height)
        val scale = longSide / MARK_UNITS
        // As coarse as in photos.
        val cell = max(longSide / 80f, min(mark.box.width, mark.box.height) * scale / 6)
        val cells = Size(
            (mark.box.width * scale / cell).roundToInt().coerceIn(1, 300),
            (mark.box.height * scale / cell).roundToInt().coerceIn(1, 300),
        )
        val patchTexture = patches.getOrPut(cells) {
            val texture = GlUtil.createTexture(cells.width, cells.height, isHdr)
            Patch(texture, GlUtil.createFboForTexture(texture))
        }
        val (origin, across, down) = sides(mark.box, 0f)

        GlUtil.focusFramebufferUsingCurrentContext(patchTexture.buffer, cells.width, cells.height)
        average.use()
        average.setSamplerTexIdUniform("uImage", image, 0)
        average.setFloatsUniform("uOrigin", origin)
        average.setFloatsUniform("uAcross", across)
        average.setFloatsUniform("uDown", down)
        average.setFloatsUniform("uCells", floatArrayOf(cells.width.toFloat(), cells.height.toFloat()))
        average.bindAttributesAndUniforms()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GlUtil.focusFramebufferUsingCurrentContext(target, size.width, size.height)
        // Slightly larger, so that no pixel at the edge keeps a part of what was there.
        val margin = 2.5f / scale
        val (outerOrigin, outerAcross, outerDown) = sides(mark.box, margin)
        patch.use()
        patch.setSamplerTexIdUniform("uPatch", patchTexture.texture, 0)
        patch.setFloatsUniform("uOrigin", outerOrigin)
        patch.setFloatsUniform("uAcross", outerAcross)
        patch.setFloatsUniform("uDown", outerDown)
        patch.setFloatsUniform(
            "uMargin",
            floatArrayOf(margin / (mark.box.width + 2 * margin), margin / (mark.box.height + 2 * margin)),
        )
        patch.setFloatsUniform("uCells", floatArrayOf(cells.width.toFloat(), cells.height.toFloat()))
        patch.setIntUniform("uIsSmooth", if (mark.style == HideStyle.Blur) 1 else 0)
        patch.bindAttributesAndUniforms()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** The top left corner of a box and its sides from there, as fractions of the frame. */
    private fun sides(box: Box, margin: Float): Triple<FloatArray, FloatArray, FloatArray> {
        val scale = max(size.width, size.height) / MARK_UNITS
        val width = box.width + 2 * margin
        val height = box.height + 2 * margin
        fun fractions(vector: Vector) =
            floatArrayOf(vector.x * scale / size.width, vector.y * scale / size.height)
        return Triple(
            fractions(box.center + Vector(-width / 2, -height / 2).turned(box.angle)),
            fractions(Vector(width, 0f).turned(box.angle)),
            fractions(Vector(0f, height).turned(box.angle)),
        )
    }

    private fun drawOverlay(marks: List<Mark>) {
        if (marks.isEmpty()) return
        if (marks != shown) {
            val bitmap = createBitmap(size.width, size.height)
            paint(bitmap, marks)
            val texture = drawing ?: GlUtil.generateTexture().also { drawing = it }
            GlUtil.setTexture(texture, bitmap)
            bitmap.recycle()
            shown = marks
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        overlay.use()
        overlay.setSamplerTexIdUniform("uImage", checkNotNull(drawing), 0)
        overlay.setIntUniform("uIsHdr", if (isHdr) 1 else 0)
        overlay.bindAttributesAndUniforms()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    override fun release() {
        super.release()
        drawing(0) {
            listOf(copy, average, patch, overlay).forEach { it.delete() }
            drawing?.let(GlUtil::deleteTexture)
            patches.values.forEach {
                GlUtil.deleteFbo(it.buffer)
                GlUtil.deleteTexture(it.texture)
            }
        }
    }
}

/** Marks other than blurred and pixelated areas, which need the picture beneath. */
private fun paint(frame: Bitmap, marks: List<Mark>) {
    val scale = max(frame.width, frame.height) / MARK_UNITS
    val nothing = createBitmap(1, 1).apply { eraseColor(Color.BLACK) }
    MarkPainter(nothing, isOnScreen = false)
        .draw(Canvas(frame), EditDocument(marks = marks), Matrix().apply { setScale(scale, scale) })
}

private const val COPY = """#version 300 es
precision highp float;
uniform sampler2D uImage;
in vec2 vPosition;
out vec4 color;
void main() { color = texture(uImage, vPosition); }
"""

/** Draws each cell of a patch as the average of 12 by 12 points. Rows count from the top. */
private const val AVERAGE = """#version 300 es
precision highp float;
uniform sampler2D uImage;
uniform vec2 uOrigin;
uniform vec2 uAcross;
uniform vec2 uDown;
uniform vec2 uCells;
in vec2 vPosition;
out vec4 color;
void main() {
    vec2 cell = floor(vPosition * uCells);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 12; i++) for (int j = 0; j < 12; j++) {
        vec2 local = (cell + (vec2(i, j) + 0.5) / 12.0) / uCells;
        vec2 point = clamp(uOrigin + uAcross * local.x + uDown * local.y, 0.0, 1.0);
        sum += texture(uImage, vec2(point.x, 1.0 - point.y)).rgb;
    }
    color = vec4(sum / 144.0, 1.0);
}
"""

private const val BOX_VERTEX = """#version 300 es
in vec4 aPosition;
uniform vec2 uOrigin;
uniform vec2 uAcross;
uniform vec2 uDown;
out vec2 vLocal;
void main() {
    vLocal = aPosition.xy * 0.5 + 0.5;
    vec2 point = uOrigin + uAcross * vLocal.x + uDown * vLocal.y;
    gl_Position = vec4(point.x * 2.0 - 1.0, 1.0 - point.y * 2.0, 0.0, 1.0);
}
"""

/** Enlarges a patch, either as squares or smoothly with a cubic B-spline, which looks like a blur. */
private const val PATCH = """#version 300 es
precision highp float;
uniform sampler2D uPatch;
uniform vec2 uMargin;
uniform vec2 uCells;
uniform int uIsSmooth;
in vec2 vLocal;
out vec4 color;

vec3 cell(vec2 index) {
    return texelFetch(uPatch, ivec2(clamp(index, vec2(0.0), uCells - 1.0)), 0).rgb;
}

vec4 weights(float t) {
    float s = 1.0 - t;
    return vec4(s * s * s, 3.0 * t * t * t - 6.0 * t * t + 4.0, 3.0 * s * s * s - 6.0 * s * s + 4.0,
        t * t * t) / 6.0;
}

void main() {
    vec2 inner = clamp((vLocal - uMargin) / (1.0 - 2.0 * uMargin), 0.0, 1.0);
    vec2 position = inner * uCells;
    if (uIsSmooth == 0) {
        color = vec4(cell(floor(position)), 1.0);
        return;
    }
    position -= 0.5;
    vec2 base = floor(position);
    vec4 x = weights(position.x - base.x);
    vec4 y = weights(position.y - base.y);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
        sum += cell(base + vec2(i - 1, j - 1)) * x[i] * y[j];
    }
    color = vec4(sum, 1.0);
}
"""

/** Bitmaps are stored from the top, and their colors are multiplied by alpha. */
private const val OVERLAY = """#version 300 es
precision highp float;
uniform sampler2D uImage;
uniform int uIsHdr;
in vec2 vPosition;
out vec4 color;
const mat3 SRGB_TO_BT2020 = mat3(
    0.6274039, 0.0690973, 0.0163914,
    0.3292830, 0.9195404, 0.0880133,
    0.0433131, 0.0113623, 0.8955953);
void main() {
    vec4 mark = texture(uImage, vec2(vPosition.x, 1.0 - vPosition.y));
    if (uIsHdr == 1 && mark.a > 0.0) {
        vec3 c = mark.rgb / mark.a;
        c = mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
        mark.rgb = SRGB_TO_BT2020 * c * $HDR_WHITE * mark.a;
    }
    color = mark;
}
"""
