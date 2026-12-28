package io.github.first_uninteresting_username.galleon.editor

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val COLORS = listOf(
    0xFFFFFFFF to R.string.editor_white,
    0xFF000000 to R.string.editor_black,
    0xFFE53935 to R.string.editor_red,
    0xFFFB8C00 to R.string.editor_orange,
    0xFFFDD835 to R.string.editor_yellow,
    0xFF43A047 to R.string.editor_green,
    0xFF1E88E5 to R.string.editor_blue,
    0xFF8E24AA to R.string.editor_purple,
    0xFFF06292 to R.string.editor_pink,
).map { (color, label) -> color.toInt() to label }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MarkupControls(state: EditorState) {
    val markup = state.markup
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (markup.currentHideStyle != null) {
            HideStyles(markup)
        } else {
            SizeSlider(state, Modifier.weight(1f))
        }
        if (markup.selectedMark is TextMark) {
            EditorButton(
                R.drawable.editor_edit_text,
                R.string.editor_edit_text,
                onClick = markup::editSelectedText,
            )
        }
        if (markup.selected != null) {
            EditorButton(
                R.drawable.editor_delete,
                R.string.editor_delete,
                onClick = markup::deleteSelected,
            )
        }
    }
    Colors(markup)
    Surface(
        modifier = Modifier.padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
        ) {
            Tool.entries.forEach { tool ->
                ToolChoice(tool, markup.tool == tool) { markup.chooseTool(tool) }
            }
        }
    }
    markup.textEntry?.let { TextDialog(state, it) }
}

/** Shows the name of the tool, as icons alone don't tell the ways to hide an area apart. */
@Composable
private fun ToolChoice(tool: Tool, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .widthIn(min = 60.dp)
            .heightIn(min = 64.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp, 32.dp)
                .background(if (isSelected) colors.primary else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconOf(tool)),
                contentDescription = null,
                tint = if (isSelected) colors.onPrimary else colors.onSurface,
            )
        }
        Text(
            text = stringResource(tool.label),
            color = if (isSelected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun SizeSlider(state: EditorState, modifier: Modifier) {
    val markup = state.markup
    val level = markup.level(state.markView())
    if (level == null) {
        Text(
            stringResource(
                if (markup.tool == Tool.Eraser) {
                    R.string.editor_eraser_hint
                } else {
                    R.string.editor_select_hint
                },
            ),
            modifier = modifier,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    } else {
        EditorSlider(
            value = level,
            label = stringResource(R.string.editor_size),
            valueLabel = stringResource(R.string.editor_percent, (level * 100).roundToInt()),
            isCentered = false,
            onChange = { markup.changeLevel(it, state.markView()) },
            onFinish = markup::finish,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HideStyles(markup: MarkupState) {
    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        HideStyle.entries.forEach { style ->
            ToggleButton(
                checked = markup.currentHideStyle == style,
                onCheckedChange = { markup.chooseHideStyle(style) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (style) {
                    HideStyle.Solid -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    HideStyle.Blur -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    HideStyle.Pixelate -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
            ) {
                Text(
                    stringResource(
                        when (style) {
                            HideStyle.Solid -> R.string.editor_hide_solid
                            HideStyle.Blur -> R.string.editor_hide_blur
                            HideStyle.Pixelate -> R.string.editor_hide_pixelate
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun Colors(markup: MarkupState) {
    val current = markup.currentColor
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        if (current != null) {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(horizontal = 16.dp),
            ) {
                COLORS.forEach { (color, label) ->
                    ColorChoice(color, stringResource(label), color == current) {
                        markup.chooseColor(color)
                    }
                }
            }
        } else if (markup.currentHideStyle != null) {
            Text(
                stringResource(R.string.editor_hide_warning),
                modifier = Modifier.padding(horizontal = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ColorChoice(color: Int, label: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp, 48.dp)
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Box(
                Modifier
                    .size(38.dp)
                    .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape),
            )
        }
        Box(
            Modifier
                .size(28.dp)
                .background(Color(color), CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
        )
    }
}

@Composable
private fun TextDialog(state: EditorState, entry: TextEntry) {
    val markup = state.markup
    var value by remember(entry) {
        mutableStateOf(TextFieldValue(entry.text, TextRange(entry.text.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(entry) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = { markup.textEntry = null },
        confirmButton = {
            TextButton(onClick = { markup.finishText(value.text, state.markView()) }) {
                Text(stringResource(R.string.editor_done))
            }
        },
        dismissButton = {
            TextButton(onClick = { markup.textEntry = null }) {
                Text(stringResource(R.string.editor_cancel))
            }
        },
        title = { Text(stringResource(R.string.editor_tool_text)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
    )
}

@DrawableRes
private fun iconOf(tool: Tool) = when (tool) {
    Tool.Select -> R.drawable.editor_select
    Tool.Pen -> R.drawable.editor_pen
    Tool.Highlighter -> R.drawable.editor_highlighter
    Tool.Eraser -> R.drawable.editor_eraser
    Tool.Blur -> R.drawable.editor_blur
    Tool.Pixelate -> R.drawable.editor_pixelate
    Tool.Cover -> R.drawable.editor_cover
    Tool.Text -> R.drawable.editor_text
    Tool.Arrow -> R.drawable.editor_arrow
    Tool.Line -> R.drawable.editor_line
    Tool.Rectangle -> R.drawable.editor_rectangle
    Tool.Ellipse -> R.drawable.editor_ellipse
}
