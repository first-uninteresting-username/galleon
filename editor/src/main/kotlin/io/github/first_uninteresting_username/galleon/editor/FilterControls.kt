package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The longest side of the image shown in all filter samples. */
private const val SAMPLE_PIXELS = 512f

/** A sample of the image for each filter, and a slider for the strength of the chosen one. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FilterControls(state: EditorState) {
    StrengthSlider(state)

    val bitmap = state.preview.bitmap
    val sample by produceState<Bitmap?>(null, bitmap) {
        value = withContext(Dispatchers.Default) {
            val scale = min(1f, SAMPLE_PIXELS / max(bitmap.width, bitmap.height))
            bitmap.scale(
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
    val selected by remember(state) { derivedStateOf { state.filter?.filter } }
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf(null) + Filter.entries).forEach { filter ->
            FilterChoice(
                state = state,
                filter = filter,
                sample = sample,
                isSelected = selected == filter,
            )
        }
    }
    HorizontalFloatingToolbar(expanded = true) { CompareButton(state) }
}

@Composable
private fun StrengthSlider(state: EditorState) {
    val strength = state.filter?.strength
    val percent = stringResource(R.string.editor_percent, ((strength ?: 0f) * 100).roundToInt())
    Row(
        modifier = Modifier.padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorSlider(
            value = strength ?: 0f,
            label = stringResource(R.string.editor_strength),
            valueLabel = percent,
            isCentered = false,
            onChange = state::setFilterStrength,
            onFinish = state::commit,
            modifier = Modifier.weight(1f),
            enabled = strength != null,
        )
        Text(percent, modifier = Modifier.widthIn(min = 48.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun FilterChoice(
    state: EditorState,
    filter: Filter?,
    sample: Bitmap?,
    isSelected: Boolean,
) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier = Modifier
            .clip(shape)
            .selectable(isSelected, role = Role.RadioButton) { state.chooseFilter(filter) }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val painter = remember(sample) { sample?.let(::ImagePainter) }
        Canvas(
            Modifier
                .size(64.dp)
                .clip(shape)
                .border(
                    width = 3.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = shape,
                ),
        ) {
            if (painter == null) return@Canvas
            val geometry = state.geometry
            val image = state.preview.fullSize
            val (width, height) = state.math.outputSize(geometry)
            // The middle of the crop, filling the square.
            val scale = max(size.width / width, size.height / height)
            val matrix = outputMatrix(
                geometry,
                geometry.centerX * image.width,
                geometry.centerY * image.height,
            ).apply {
                postScale(scale, scale)
                postTranslate(size.width / 2, size.height / 2)
            }
            val document = EditDocument(
                adjustments = state.adjustments,
                filter = filter?.let { AppliedFilter(it) },
            )
            drawIntoCanvas { painter.draw(it.nativeCanvas, image, matrix, document) }
        }
        Text(
            stringResource(filter?.label ?: R.string.editor_filter_none),
            modifier = Modifier.padding(top = 4.dp),
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
