package io.github.first_uninteresting_username.galleon.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.editor.EditorState.Companion.MAX_TILT
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val DEGREE_WIDTH = 10.dp
private const val STEP = 0.5f

/** Closer to straight than this counts as straight. */
private const val SNAP = 0.4f

/** A ruler that slides under the finger, with buttons for small steps. */
@Composable
internal fun StraightenDial(state: EditorState, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.editor_degrees, state.tilt + 0f)
    fun change(tilt: Float) {
        state.straighten(tilt)
        state.commit()
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onClick = { change(0f) }, enabled = state.tilt != 0f) { Text(label) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            EditorButton(R.drawable.editor_less, R.string.editor_less_tilt, state.tilt > -MAX_TILT) {
                change(((state.tilt / STEP).roundToInt() - 1) * STEP)
            }
            Ruler(state, label, ::change, Modifier.weight(1f))
            EditorButton(R.drawable.editor_more, R.string.editor_more_tilt, state.tilt < MAX_TILT) {
                change(((state.tilt / STEP).roundToInt() + 1) * STEP)
            }
        }
    }
}

@Composable
private fun Ruler(
    state: EditorState,
    label: String,
    onChange: (Float) -> Unit,
    modifier: Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val degreeWidth = with(LocalDensity.current) { DEGREE_WIDTH.toPx() }
    // Where the finger is, which differs from the tilt while that snaps to zero.
    var dragged by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta ->
        val before = state.tilt.roundToInt()
        dragged = (dragged - delta / degreeWidth).coerceIn(-MAX_TILT, MAX_TILT)
        state.straighten(if (abs(dragged) < SNAP) 0f else dragged)
        if (state.tilt.roundToInt() != before) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    val description = stringResource(R.string.editor_straighten)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val markerColor = MaterialTheme.colorScheme.primary
    Canvas(
        modifier
            .height(48.dp)
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    dragged = state.tilt
                    state.startCropping(holdView = false)
                },
                onDragStopped = { state.finishGesture() },
            )
            .semantics {
                contentDescription = description
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(state.tilt, -MAX_TILT..MAX_TILT)
                setProgress {
                    onChange(it)
                    true
                }
            },
    ) {
        val middle = size.width / 2
        val visible = middle / degreeWidth
        val first = ceil(state.tilt - visible).toInt().coerceAtLeast(-MAX_TILT.toInt())
        val last = floor(state.tilt + visible).toInt().coerceAtMost(MAX_TILT.toInt())
        for (degree in first..last) {
            val x = middle + (degree - state.tilt) * degreeWidth
            val length = (if (degree % 5 == 0) 20.dp else 12.dp).toPx()
            // Fades out towards both ends.
            val alpha = 1 - abs(x - middle) / middle
            drawLine(
                color = color.copy(alpha = alpha),
                start = Offset(x, center.y - length / 2),
                end = Offset(x, center.y + length / 2),
                strokeWidth = (if (degree == 0) 3.dp else 1.5.dp).toPx(),
                cap = StrokeCap.Round,
            )
        }
        drawLine(
            color = markerColor,
            start = Offset(middle, center.y - 18.dp.toPx()),
            end = Offset(middle, center.y + 18.dp.toPx()),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}
