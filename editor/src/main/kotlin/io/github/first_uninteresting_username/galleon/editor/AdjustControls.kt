package io.github.first_uninteresting_username.galleon.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * One slider for whichever adjustment is selected below it.
 *
 * Only the parts that show a value read it, so that the rest isn't composed again for every frame
 * of a drag.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AdjustControls(state: EditorState) {
    ValueSlider(state)
    Row(
        modifier = Modifier
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Adjustment.entries.forEach { AdjustmentButton(state, it) }
    }
    val canReset by remember(state) { derivedStateOf { state.adjustments != Adjustments() } }
    HorizontalFloatingToolbar(expanded = true) {
        CompareButton(state)
        TextButton(onClick = state::resetAdjustments, enabled = canReset) {
            Text(stringResource(R.string.editor_reset))
        }
    }
}

@Composable
private fun ValueSlider(state: EditorState) {
    val selected = state.selectedAdjustment
    val value = selected.get(state.adjustments)
    val valueLabel = labelOf(value)
    Column(
        modifier = Modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TextButton(
            onClick = {
                state.adjust(selected, 0f)
                state.commit()
            },
            enabled = value != 0f,
        ) { Text(valueLabel) }
        EditorSlider(
            value = value,
            label = stringResource(selected.label),
            valueLabel = valueLabel,
            isCentered = true,
            onChange = { state.adjust(selected, it) },
            onFinish = state::commit,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AdjustmentButton(state: EditorState, adjustment: Adjustment) {
    // As of the last step, because the slider already shows the value during a drag.
    val value = adjustment.get(state.history.current.adjustments)
    val label = stringResource(adjustment.label)
    val valueLabel = labelOf(value)
    ToggleButton(
        checked = state.selectedAdjustment == adjustment,
        onCheckedChange = { state.selectedAdjustment = adjustment },
        modifier = Modifier.semantics {
            role = Role.RadioButton
            // Not the state, which tells whether this is the selected one.
            contentDescription = "$label, $valueLabel"
        },
    ) {
        Box {
            Text(label)
            if (value != 0f) {
                // Marks what has been changed.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 9.dp)
                        .size(6.dp)
                        .background(LocalContentColor.current, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun labelOf(value: Float): String {
    val percent = (value * 100).roundToInt()
    return if (percent == 0) "0" else stringResource(R.string.editor_signed, percent)
}
