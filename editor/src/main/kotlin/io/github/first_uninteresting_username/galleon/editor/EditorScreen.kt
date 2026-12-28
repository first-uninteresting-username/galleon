package io.github.first_uninteresting_username.galleon.editor

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val CONTROLS_HEIGHT = 224.dp

/** Longer sliders are harder to use on a tablet, not easier. */
private val CONTROLS_WIDTH = 600.dp

/** What can be done with an edit besides saving a copy. */
data class SaveOptions(val canOverwrite: Boolean, val canRevert: Boolean)

/** Expects a dark theme, so that the surroundings don't affect how the image looks. */
@Composable
fun EditorScreen(
    state: EditorState,
    /** The document as last saved. Leaving with any other asks first. */
    saved: EditDocument,
    options: SaveOptions,
    isSaving: Boolean,
    onSaveCopy: () -> Unit,
    onOverwrite: () -> Unit,
    onRevert: () -> Unit,
    onClose: () -> Unit,
) {
    val isChanged = state.history.current != saved
    var askToDiscard by rememberSaveable { mutableStateOf(false) }
    fun close() {
        if (isChanged) askToDiscard = true else onClose()
    }
    BackHandler(enabled = isChanged || isSaving) { if (!isSaving) close() }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding(),
        ) {
            val isWide = maxWidth > maxHeight
            // With large text the controls scroll, so that the image keeps its share.
            val maxControlsHeight = maxHeight * 0.55f
            Column(if (isSaving) Modifier.clearAndSetSemantics {} else Modifier) {
                TopBar(state, isChanged, options, onSaveCopy, onOverwrite, onRevert, ::close)
                if (isWide) {
                    Row(Modifier.weight(1f)) {
                        ImageCanvas(
                            state,
                            Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        Controls(
                            state,
                            Modifier
                                .width(360.dp)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                } else {
                    ImageCanvas(
                        state,
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    Controls(
                        state,
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxControlsHeight)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
            if (isSaving) SavingOverlay()
        }
    }
    if (askToDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.editor_discard_title),
            confirm = stringResource(R.string.editor_discard),
            onConfirm = onClose,
            onDismiss = { askToDiscard = false },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopBar(
    state: EditorState,
    isChanged: Boolean,
    options: SaveOptions,
    onSaveCopy: () -> Unit,
    onOverwrite: () -> Unit,
    onRevert: () -> Unit,
    onClose: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    var askToRevert by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorButton(R.drawable.editor_close, R.string.editor_close, onClick = onClose)
        Spacer(Modifier.weight(1f))
        EditorButton(
            R.drawable.editor_undo,
            R.string.editor_undo,
            state.history.canUndo,
            state::undo,
        )
        EditorButton(
            R.drawable.editor_redo,
            R.string.editor_redo,
            state.history.canRedo,
            state::redo,
        )
        Spacer(Modifier.weight(1f))
        Box {
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.LeadingButton(onClick = onSaveCopy, enabled = isChanged) {
                        Text(stringResource(R.string.editor_save_copy))
                    }
                },
                trailingButton = {
                    val label = stringResource(R.string.editor_more_save_options)
                    SplitButtonDefaults.TrailingButton(
                        checked = showMenu,
                        onCheckedChange = { showMenu = it },
                        modifier = Modifier.semantics { contentDescription = label },
                        enabled = isChanged || options.canRevert,
                    ) {
                        Icon(painterResource(R.drawable.editor_menu), contentDescription = null)
                    }
                },
            )
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.editor_overwrite))
                            if (!options.canOverwrite) {
                                Text(
                                    stringResource(R.string.editor_overwrite_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    },
                    onClick = {
                        showMenu = false
                        onOverwrite()
                    },
                    enabled = isChanged && options.canOverwrite,
                )
                if (options.canRevert) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_revert)) },
                        onClick = {
                            showMenu = false
                            askToRevert = true
                        },
                    )
                }
            }
        }
    }
    if (askToRevert) {
        ConfirmDialog(
            title = stringResource(R.string.editor_revert),
            message = stringResource(R.string.editor_revert_message),
            confirm = stringResource(R.string.editor_revert_confirm),
            onConfirm = {
                askToRevert = false
                onRevert()
            },
            onDismiss = { askToRevert = false },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Controls(
    state: EditorState,
    modifier: Modifier,
    modes: List<EditorMode> = EditorMode.entries,
) {
    Column(
        modifier = modifier.padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            // The same height for all, so that the image stays in place.
            modifier = Modifier
                .heightIn(min = CONTROLS_HEIGHT)
                .widthIn(max = CONTROLS_WIDTH),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state.mode) {
                EditorMode.Crop -> CropControls(state)
                EditorMode.Adjust -> AdjustControls(state)
                EditorMode.Filter -> FilterControls(state)
                EditorMode.Markup -> MarkupControls(state)
            }
        }
        if (modes.size > 1) ModeButtons(state, modes)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeButtons(state: EditorState, modes: List<EditorMode>) {
    Row(
        modifier = Modifier
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        modes.forEachIndexed { index, mode ->
            ToggleButton(
                checked = state.mode == mode,
                onCheckedChange = { state.switchTo(mode) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex ->
                        ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Text(
                    stringResource(
                        when (mode) {
                            EditorMode.Crop -> R.string.editor_crop
                            EditorMode.Adjust -> R.string.editor_adjust
                            EditorMode.Filter -> R.string.editor_filters
                            EditorMode.Markup -> R.string.editor_markup
                        },
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CropControls(state: EditorState) {
    StraightenDial(state, Modifier.padding(horizontal = 8.dp))
    Row(
        modifier = Modifier
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CropShape.entries.forEach { shape ->
            ToggleButton(
                checked = state.shape == shape,
                onCheckedChange = { state.chooseShape(shape) },
                modifier = Modifier.semantics { role = Role.RadioButton },
            ) { Text(labelOf(shape)) }
        }
    }
    HorizontalFloatingToolbar(expanded = true) {
        EditorButton(
            R.drawable.editor_rotate_left,
            R.string.editor_rotate_left,
            onClick = state::rotateLeft,
        )
        EditorButton(R.drawable.editor_flip, R.string.editor_flip, onClick = state::flip)
        TextButton(onClick = state::reset, enabled = state.geometry != Geometry()) {
            Text(stringResource(R.string.editor_reset))
        }
    }
}

/** Shows the colors from before the edit, like holding a finger on the image does. */
@Composable
internal fun CompareButton(state: EditorState) {
    val hasColors by remember(state) { derivedStateOf { !state.document.keepsColors } }
    IconToggleButton(
        checked = state.isComparing,
        onCheckedChange = { state.isComparing = it },
        enabled = hasColors,
    ) {
        Icon(painterResource(R.drawable.editor_compare), stringResource(R.string.editor_compare))
    }
}

@Composable
private fun labelOf(shape: CropShape) = when (shape) {
    CropShape.Free -> stringResource(R.string.editor_shape_free)
    CropShape.Original -> stringResource(R.string.editor_shape_original)
    CropShape.Square -> stringResource(R.string.editor_shape_square)
    else -> stringResource(R.string.editor_shape_ratio, shape.width, shape.height)
}

/** Covers the editor and swallows touches, so that nothing changes during a save. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SavingOverlay() {
    val label = stringResource(R.string.editor_saving)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        LoadingIndicator(
            Modifier.semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        )
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    message: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        },
        title = { Text(title) },
        text = message?.let { { Text(it) } },
    )
}

@Composable
internal fun EditorButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), stringResource(label))
    }
}
