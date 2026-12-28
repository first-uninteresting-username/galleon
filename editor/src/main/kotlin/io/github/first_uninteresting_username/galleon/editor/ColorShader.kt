package io.github.first_uninteresting_username.galleon.editor

import android.graphics.RuntimeShader
import android.graphics.Shader
import kotlin.math.pow

/** Whether [EditDocument] leaves all colors as they are, so that pixels can be copied exactly. */
internal val EditDocument.keepsColors
    get() = adjustments == Adjustments() && (filter == null || filter.strength == 0f)

/** The numbers that the shaders need for one set of adjustments. */
internal class ColorValues(adjustments: Adjustments) {
    val gains = whiteBalanceGains(adjustments)
    val tone = listOf(
        2f.pow(adjustments.exposure * 2),
        adjustments.contrast,
        adjustments.highlights,
        adjustments.shadows,
    )

    /** The levels that become black and white, then the changes to color. */
    val range = listOf(
        -0.15f * adjustments.blacks,
        1 - 0.25f * adjustments.whites,
        adjustments.saturation,
        adjustments.vibrance,
    )
}

/** Applies the colors of an edit to an image. The preview and the export both draw with this. */
internal class ColorShader {
    private val shader = RuntimeShader(SOURCE)

    /** The result is only valid until the next call. */
    fun update(image: Shader, document: EditDocument): Shader {
        val filter = document.filter
        val passes = listOf(document.adjustments, filter?.filter?.look ?: Adjustments())
            .map(::ColorValues)
        fun setAll(name: String, values: (ColorValues) -> List<Float>) =
            shader.setFloatUniform(name, passes.flatMap(values).toFloatArray())
        shader.setInputShader("image", image)
        setAll("gains", ColorValues::gains)
        setAll("tone", ColorValues::tone)
        setAll("range", ColorValues::range)
        val shadowCast = filter?.filter?.shadowCast ?: Cast.None
        val highlightCast = filter?.filter?.highlightCast ?: Cast.None
        shader.setFloatUniform("shadowCast", shadowCast.red, shadowCast.green, shadowCast.blue)
        shader.setFloatUniform(
            "highlightCast",
            highlightCast.red,
            highlightCast.green,
            highlightCast.blue,
        )
        shader.setFloatUniform("strength", filter?.strength ?: 0f)
        return shader
    }
}

/** Multipliers for red, green and blue that keep the brightness of gray. */
private fun whiteBalanceGains(adjustments: Adjustments): List<Float> {
    val red = 2f.pow(0.4f * adjustments.warmth + 0.1f * adjustments.tint)
    val green = 2f.pow(-0.3f * adjustments.tint)
    val blue = 2f.pow(-0.6f * adjustments.warmth + 0.1f * adjustments.tint)
    val brightness = 0.229f * red + 0.6917f * green + 0.0793f * blue
    return listOf(red / brightness, green / brightness, blue / brightness)
}

/**
 * The formulas for photos and videos alike. Photos use them in AGSL and videos in GLSL, which names
 * the types differently.
 */
internal const val COLOR_FUNCTIONS = """
const float3 LUMA = float3(0.2290, 0.6917, 0.0793);
const float3x3 SRGB_TO_P3 = float3x3(
    0.8224620, 0.0331942, 0.0170826,
    0.1775380, 0.9668058, 0.0723974,
    0.0, 0.0, 0.9105199);
const float3x3 P3_TO_SRGB = float3x3(
    1.2249402, -0.0420570, -0.0196376,
    -0.2249402, 1.0420570, -0.0786361,
    0.0, 0.0, 1.0982736);

float3 encode(float3 c) {
    return mix(c * 12.92, 1.055 * pow(max(c, 0.0001), float3(1.0 / 2.4)) - 0.055,
        step(0.0031308, c));
}

float3 decode(float3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, float3(2.4)), step(0.04045, c));
}

// From linear light to encoded values, like those stored in files.
float3 adjust(float3 light, float3 gains, float4 tone, float4 range) {
    float3 c = clamp(light * gains, 0.0, 1.0);
    // Exposure. Bends towards white instead of clipping there.
    c = tone.x * c / (1.0 + (tone.x - 1.0) * c);
    c = encode(c);
    // Highlights and shadows.
    float luma = dot(c, LUMA);
    float bright = luma * luma;
    float dark = (1.0 - luma) * (1.0 - luma);
    float power = exp2(-(tone.z * bright + tone.w * dark));
    c = pow(max(c, 0.00001), float3(power));
    // Blacks and whites.
    c = clamp((c - range.x) / (range.y - range.x), 0.0, 1.0);
    // Contrast.
    c += tone.y * c * (1.0 - c) * (2.0 * c - 1.0);
    // Saturation and vibrance, which changes pale colors the most.
    float vividness = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    float amount = (1.0 + range.z) * (1.0 + range.w * (1.0 - vividness));
    luma = dot(c, LUMA);
    return clamp(luma + (c - luma) * amount, 0.0, 1.0);
}

// The user's values, then the filter's.
float3 develop(float3 light, float3 gains, float4 tone, float4 range,
    float3 lookGains, float4 lookTone, float4 lookRange,
    float3 shadowCast, float3 highlightCast, float strength) {
    float3 c = adjust(light, gains, tone, range);
    if (strength > 0.0) {
        float3 look = adjust(decode(c), lookGains, lookTone, lookRange);
        look += mix(shadowCast, highlightCast, dot(look, LUMA));
        c = mix(c, clamp(look, 0.0, 1.0), strength);
    }
    return c;
}
"""

/**
 * Calculates in Display P3, whatever the image and the target use, so that both sRGB and P3 images
 * fit between 0 and 1. Colors outside P3 are clipped.
 *
 * The first set of values is the user's, the second the filter's.
 */
private const val SOURCE = """
uniform shader image;
uniform float3 gains[2];
uniform float4 tone[2];
uniform float4 range[2];
uniform float3 shadowCast;
uniform float3 highlightCast;
uniform float strength;

$COLOR_FUNCTIONS
half4 main(float2 position) {
    half4 pixel = image.eval(position);
    if (pixel.a <= 0.0) return half4(0.0);
    float3 light = SRGB_TO_P3 * float3(toLinearSrgb(pixel.rgb / pixel.a));
    float3 c = develop(light, gains[0], tone[0], range[0], gains[1], tone[1], range[1],
        shadowCast, highlightCast, strength);
    half3 result = fromLinearSrgb(half3(P3_TO_SRGB * decode(c)));
    return half4(clamp(result, 0.0, 1.0) * pixel.a, pixel.a);
}
"""
