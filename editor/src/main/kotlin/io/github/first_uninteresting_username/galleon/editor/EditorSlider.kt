package io.github.first_uninteresting_username.galleon.editor

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.abs

/** Closer to the middle than this counts as the middle. */
private const val SNAP = 0.025f

/** A slider from 0 to 1 or, if [isCentered], from -1 to 1 with a stop in the middle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSlider(
    value: Float,
    label: String,
    valueLabel: String,
    isCentered: Boolean,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val slider = remember(label) {
        SliderState(value, trackRange = if (isCentered) -1f..1f else 0f..1f)
    }
    // Undo and reset change the value from outside.
    SideEffect { if (slider.value != value) slider.value = value }
    Slider(
        state = slider,
        onValueChange = {
            val new = if (isCentered && abs(it) < SNAP) 0f else it
            if (isCentered && new == 0f && slider.value != 0f) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            slider.value = new
            onChange(new)
        },
        modifier = modifier.semantics {
            contentDescription = label
            stateDescription = valueLabel
        },
        enabled = enabled,
        onValueChangeFinished = onFinish,
        track = {
            if (isCentered) {
                SliderDefaults.CenteredTrack(it)
            } else {
                SliderDefaults.Track(it, enabled = enabled)
            }
        },
    )
}
