@file:OptIn(UnstableApi::class)

package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.graphics.Matrix
import android.opengl.GLES30
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import io.github.first_uninteresting_username.galleon.editor.Adjustments
import io.github.first_uninteresting_username.galleon.editor.COLOR_FUNCTIONS
import io.github.first_uninteresting_username.galleon.editor.Cast
import io.github.first_uninteresting_username.galleon.editor.ColorValues
import io.github.first_uninteresting_username.galleon.editor.CropMath
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import io.github.first_uninteresting_username.galleon.editor.keepsColors
import io.github.first_uninteresting_username.galleon.editor.outputMatrix
import kotlin.math.max
import kotlin.math.min

/** A color that covers the picture around a cut. Times are in microseconds of the finished video. */
internal class ColorFade(val color: FadeColor, val from: Long, val to: Long, val isIn: Boolean) {
    /** How much of the color is seen, from 0 to 1. */
    fun amountAt(time: Long): Float {
        val progress = ((time - from) / (to - from).toFloat()).coerceIn(0f, 1f)
        return if (isIn) 1 - progress else progress
    }
}

/** Crops, turns, colors and fades a clip, and fits it into the [frame]. */
internal class ClipEffect(
    private val picture: EditDocument,
    private val frame: PixelSize,
    private val fades: List<ColorFade>,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) =
        ClipProgram(picture, frame, fades, useHdr)
}

internal class ClipProgram(
    private val picture: EditDocument,
    private val frame: PixelSize,
    private val fades: List<ColorFade>,
    isHdr: Boolean,
) : BaseGlShaderProgram(isHdr, 1) {
    private val program = glProgram(FRAGMENT)

    init {
        val filter = picture.filter
        val own = ColorValues(picture.adjustments)
        val look = ColorValues(filter?.filter?.look ?: Adjustments())
        fun set(name: String, values: List<Float>) = program.setFloatsUniform(name, values.toFloatArray())
        set("uGains", own.gains)
        set("uTone", own.tone)
        set("uRange", own.range)
        set("uLookGains", look.gains)
        set("uLookTone", look.tone)
        set("uLookRange", look.range)
        fun set(name: String, cast: Cast) = set(name, listOf(cast.red, cast.green, cast.blue))
        set("uShadowCast", filter?.filter?.shadowCast ?: Cast.None)
        set("uHighlightCast", filter?.filter?.highlightCast ?: Cast.None)
        program.setFloatUniform("uStrength", filter?.strength ?: 0f)
        program.setIntUniform("uKeepsColors", if (picture.keepsColors) 1 else 0)
        program.setIntUniform("uIsHdr", if (isHdr) 1 else 0)
        program.setFloatsUniform("uFrame", floatArrayOf(frame.width.toFloat(), frame.height.toFloat()))
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val input = PixelSize(inputWidth, inputHeight)
        val geometry = picture.geometry
        val (width, height) = CropMath(input).outputSize(geometry)
        val scale = min(frame.width / width, frame.height / height)
        val toFrame = outputMatrix(geometry, geometry.centerX * inputWidth, geometry.centerY * inputHeight)
        toFrame.postScale(scale, scale)
        toFrame.postTranslate(frame.width / 2f, frame.height / 2f)
        val toInput = Matrix()
        check(toFrame.invert(toInput))
        // OpenGL counts from the bottom.
        toInput.postScale(1f / inputWidth, -1f / inputHeight)
        toInput.postTranslate(0f, 1f)
        val rows = FloatArray(9).also(toInput::getValues)
        program.setFloatsUniform("uToInput", FloatArray(9) { rows[it % 3 * 3 + it / 3] })
        // A picture that is meant to fill the frame shouldn't leave a line at the edge.
        fun half(length: Float, whole: Int) =
            (length * scale / 2).let { if (whole / 2f - it < 1.5f) whole.toFloat() else it }
        program.setFloatsUniform("uHalf", floatArrayOf(half(width, frame.width), half(height, frame.height)))
        return Size(frame.width, frame.height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = drawing(presentationTimeUs) {
        val fade = fades.maxByOrNull { it.amountAt(presentationTimeUs) }
        program.use()
        program.setSamplerTexIdUniform("uImage", inputTexId, 0)
        program.setFloatUniform("uFade", fade?.amountAt(presentationTimeUs) ?: 0f)
        program.setFloatUniform("uFadeColor", if (fade?.color == FadeColor.White) 1f else 0f)
        program.bindAttributesAndUniforms()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        drawing(0) { program.delete() }
    }
}

/** A program that draws a rectangle covering everything. */
internal fun glProgram(fragment: String, vertex: String = FULL_VERTEX): GlProgram = drawing(0) {
    GlProgram(vertex, fragment).apply {
        setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), 4)
    }
}

internal inline fun <T> drawing(time: Long, draw: () -> T): T = try {
    draw()
} catch (error: GlUtil.GlException) {
    throw VideoFrameProcessingException(error, time)
}

internal const val FULL_VERTEX = """#version 300 es
in vec4 aPosition;
out vec2 vPosition;
void main() {
    gl_Position = aPosition;
    vPosition = aPosition.xy * 0.5 + 0.5;
}
"""

/** The brightness of ordinary white in HDR videos, where 1 stands for 1000 nits. */
internal const val HDR_WHITE = 0.203f

/**
 * Standard videos arrive with encoded values, like those of a photo. HDR ones arrive as light in
 * BT.2020, where the parts brighter than ordinary white keep that extra brightness.
 */
private const val FRAGMENT = """#version 300 es
precision highp float;
#define float3 vec3
#define float4 vec4
#define float3x3 mat3
uniform sampler2D uImage;
uniform mat3 uToInput;
uniform vec2 uFrame;
uniform vec2 uHalf;
uniform vec3 uGains;
uniform vec4 uTone;
uniform vec4 uRange;
uniform vec3 uLookGains;
uniform vec4 uLookTone;
uniform vec4 uLookRange;
uniform vec3 uShadowCast;
uniform vec3 uHighlightCast;
uniform float uStrength;
uniform int uKeepsColors;
uniform int uIsHdr;
uniform float uFade;
uniform float uFadeColor;
in vec2 vPosition;
out vec4 color;

$COLOR_FUNCTIONS

const mat3 BT2020_TO_P3 = mat3(
    1.3435783, -0.0652975, 0.0028218,
    -0.2821797, 1.0757879, -0.0195985,
    -0.0613986, -0.0104905, 1.0167767);
const mat3 P3_TO_BT2020 = mat3(
    0.7538330, 0.0457438, -0.0012103,
    0.1985974, 0.9417772, 0.0176017,
    0.0475696, 0.0124789, 0.9836086);

vec3 developed(vec3 light) {
    return decode(develop(light, uGains, uTone, uRange, uLookGains, uLookTone, uLookRange,
        uShadowCast, uHighlightCast, uStrength));
}

void main() {
    vec2 position = vec2(vPosition.x, 1.0 - vPosition.y) * uFrame;
    vec3 c = vec3(0.0);
    vec2 distance = abs(position - uFrame * 0.5);
    if (distance.x <= uHalf.x && distance.y <= uHalf.y) {
        c = texture(uImage, (uToInput * vec3(position, 1.0)).xy).rgb;
        if (uKeepsColors == 0) {
            if (uIsHdr == 1) {
                vec3 light = BT2020_TO_P3 * c / $HDR_WHITE;
                float excess = max(1.0, max(light.r, max(light.g, light.b)));
                c = P3_TO_BT2020 * developed(light / excess) * excess * $HDR_WHITE;
                c = clamp(c, 0.0, 1.0);
            } else {
                c = clamp(encode(P3_TO_SRGB * developed(SRGB_TO_P3 * decode(c))), 0.0, 1.0);
            }
        }
    }
    float white = uIsHdr == 1 ? $HDR_WHITE : 1.0;
    color = vec4(mix(c, vec3(uFadeColor * white), uFade), 1.0);
}
"""
