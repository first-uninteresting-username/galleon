package io.github.first_uninteresting_username.galleon.editor

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable

/** Changes to light and color. Each goes from -1 to 1, and 0 changes nothing. */
@Serializable
data class Adjustments(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
)

/** One of the values in [Adjustments], in the order shown. */
internal enum class Adjustment(
    @param:StringRes val label: Int,
    val get: (Adjustments) -> Float,
    val set: Adjustments.(Float) -> Adjustments,
) {
    Exposure(R.string.editor_exposure, { it.exposure }, { copy(exposure = it) }),
    Contrast(R.string.editor_contrast, { it.contrast }, { copy(contrast = it) }),
    Highlights(R.string.editor_highlights, { it.highlights }, { copy(highlights = it) }),
    Shadows(R.string.editor_shadows, { it.shadows }, { copy(shadows = it) }),
    Whites(R.string.editor_whites, { it.whites }, { copy(whites = it) }),
    Blacks(R.string.editor_blacks, { it.blacks }, { copy(blacks = it) }),
    Warmth(R.string.editor_warmth, { it.warmth }, { copy(warmth = it) }),
    Tint(R.string.editor_tint, { it.tint }, { copy(tint = it) }),
    Saturation(R.string.editor_saturation, { it.saturation }, { copy(saturation = it) }),
    Vibrance(R.string.editor_vibrance, { it.vibrance }, { copy(vibrance = it) }),
}

/**
 * A ready-made look: adjustments made after the user's own, then a color cast.
 *
 * Saved edits refer to filters by name, so don't rename any.
 */
@Serializable
enum class Filter(
    @param:StringRes internal val label: Int,
    internal val look: Adjustments,
    internal val shadowCast: Cast = Cast.None,
    internal val highlightCast: Cast = Cast.None,
) {
    Vivid(
        R.string.editor_filter_vivid,
        Adjustments(contrast = 0.3f, shadows = 0.1f, saturation = 0.15f, vibrance = 0.4f),
    ),
    Golden(
        R.string.editor_filter_golden,
        Adjustments(exposure = 0.08f, contrast = 0.1f, warmth = 0.45f, vibrance = 0.15f),
        highlightCast = Cast(0.02f, 0.01f, -0.04f),
    ),
    Cool(
        R.string.editor_filter_cool,
        Adjustments(contrast = 0.15f, warmth = -0.4f, saturation = -0.1f),
        shadowCast = Cast(-0.02f, 0f, 0.04f),
    ),
    Fade(
        R.string.editor_filter_fade,
        Adjustments(contrast = -0.25f, blacks = 0.6f, saturation = -0.25f),
    ),
    Film(
        R.string.editor_filter_film,
        Adjustments(contrast = 0.35f, highlights = -0.3f, blacks = 0.3f, saturation = -0.1f),
        shadowCast = Cast(-0.03f, 0.02f, 0.04f),
        highlightCast = Cast(0.04f, 0.01f, -0.05f),
    ),
    Drama(
        R.string.editor_filter_drama,
        Adjustments(
            contrast = 0.7f,
            highlights = -0.6f,
            shadows = 0.3f,
            blacks = -0.3f,
            saturation = -0.3f,
        ),
    ),
    Mono(R.string.editor_filter_mono, Adjustments(contrast = 0.1f, saturation = -1f)),
    Noir(
        R.string.editor_filter_noir,
        Adjustments(contrast = 1f, whites = 0.3f, blacks = -0.6f, saturation = -1f),
    ),
    Sepia(
        R.string.editor_filter_sepia,
        Adjustments(contrast = -0.1f, blacks = 0.2f, saturation = -1f),
        shadowCast = Cast(0.07f, 0.01f, -0.06f),
        highlightCast = Cast(0.04f, 0f, -0.12f),
    ),
}

/** Added to the red, green and blue of a pixel. */
internal class Cast(val red: Float, val green: Float, val blue: Float) {
    companion object {
        val None = Cast(0f, 0f, 0f)
    }
}

@Serializable
data class AppliedFilter(
    val filter: Filter,
    /** From 0, where it can't be seen, to 1. */
    val strength: Float = 1f,
)
