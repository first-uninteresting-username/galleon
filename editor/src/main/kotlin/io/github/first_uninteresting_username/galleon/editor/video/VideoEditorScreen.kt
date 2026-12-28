package io.github.first_uninteresting_username.galleon.editor.video

import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.first_uninteresting_username.galleon.editor.ConfirmDialog
import io.github.first_uninteresting_username.galleon.editor.Controls
import io.github.first_uninteresting_username.galleon.editor.EditorButton
import io.github.first_uninteresting_username.galleon.editor.ImageCanvas
import io.github.first_uninteresting_username.galleon.editor.R

/** Expects a dark theme, like the photo editor. */
@Composable
fun VideoEditorScreen(
    state: VideoEditorState,
    /** The document as opened. Leaving with any other asks first. */
    opened: VideoDocument,
    exporter: VideoExporter,
    /** How much of a save is done, or null if there is none. */
    savingProgress: Float?,
    onSave: (VideoOutput) -> Unit,
    onCancelSaving: () -> Unit,
    onAddVideos: () -> Unit,
    onAddMusic: () -> Unit,
    onClose: () -> Unit,
) {
    val isSaving = savingProgress != null
    // Saving needs the decoders for itself.
    LifecycleStartEffect(state, isSaving) {
        if (!isSaving) state.start()
        onStopOrDispose { state.stop() }
    }
    if (state.isPlaying) {
        LaunchedEffect(state) { while (true) withFrameMillis { state.followPlayer() } }
    }
    val isChanged = state.history.current != opened
    var askToDiscard by rememberSaveable { mutableStateOf(false) }
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    fun close() {
        if (isChanged) askToDiscard = true else onClose()
    }
    // While saving, going back leaves the editor and the save continues.
    BackHandler(enabled = isChanged && !isSaving) { close() }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            BoxWithConstraints(
                Modifier
                    .safeDrawingPadding()
                    .then(if (isSaving || state.session != null) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                val isWide = maxWidth > maxHeight
                val maxControlsHeight = maxHeight * 0.52f
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TopBar(state, ::close) {
                        state.pause()
                        showSaveDialog = true
                    }
                    if (isWide) {
                        Row(Modifier.weight(1f)) {
                            // Below the picture, as a phone on its side has little height for tools.
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Picture(
                                    state,
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                )
                                Transport(state)
                            }
                            Tools(
                                state,
                                onAddVideos,
                                onAddMusic,
                                Modifier
                                    .width(400.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    } else {
                        Picture(
                            state,
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                        Transport(state)
                        Tools(
                            state,
                            onAddVideos,
                            onAddMusic,
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxControlsHeight),
                        )
                    }
                }
            }
            state.session?.let { FrameTools(state, it) }
            if (state.isLoadingFrame) Loading()
            if (savingProgress != null) Saving(savingProgress, onCancelSaving)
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
    if (showSaveDialog) {
        SaveDialog(
            document = state.history.current,
            exporter = exporter,
            onSave = {
                showSaveDialog = false
                onSave(it)
            },
            onDismiss = { showSaveDialog = false },
        )
    }
}

@Composable
private fun TopBar(state: VideoEditorState, onClose: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorButton(R.drawable.editor_close, R.string.editor_close, onClick = onClose)
        Spacer(Modifier.weight(1f))
        EditorButton(R.drawable.editor_undo, R.string.editor_undo, state.history.canUndo, state::undo)
        EditorButton(R.drawable.editor_redo, R.string.editor_redo, state.history.canRedo, state::redo)
        Spacer(Modifier.weight(1f))
        Button(onClick = onSave) { Text(stringResource(R.string.video_save)) }
    }
}

@Composable
private fun Picture(state: VideoEditorState, modifier: Modifier) {
    val label = stringResource(R.string.video_preview)
    val frame = state.document.frameSize()
    Box(modifier.padding(8.dp), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context -> SurfaceView(context).also(state::attach) },
            modifier = Modifier
                .aspectRatio(frame.width / frame.height.toFloat())
                .semantics { contentDescription = label },
        )
        if (state.hasPreviewFailed || state.isFrameMissing) {
            Text(
                stringResource(
                    if (state.isFrameMissing) R.string.video_frame_failed else R.string.video_preview_failed,
                ),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.large)
                    .padding(16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Tools(
    state: VideoEditorState,
    onAddVideos: () -> Unit,
    onAddMusic: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Timeline(state)
        Column(
            // Only this part scrolls, so that the modes stay in reach. Mostly the same height, so
            // that the picture stays in place.
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .heightIn(min = 148.dp)
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state.mode) {
                VideoMode.Cut -> CutTools(state, onAddVideos)
                VideoMode.Picture -> PictureTools(state)
                VideoMode.Speed -> SpeedTools(state)
                VideoMode.Sound -> SoundTools(state, onAddMusic)
                VideoMode.Fades -> FadeTools(state)
                VideoMode.Markup -> MarkTools(state)
            }
        }
        Row(
            modifier = Modifier
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            VideoMode.entries.forEach { mode ->
                ToggleButton(
                    checked = state.mode == mode,
                    onCheckedChange = { state.mode = mode },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    shapes = when (mode) {
                        VideoMode.entries.first() -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        VideoMode.entries.last() -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) { Text(stringResource(labelOf(mode))) }
            }
        }
    }
}

private fun labelOf(mode: VideoMode) = when (mode) {
    VideoMode.Cut -> R.string.video_mode_cut
    VideoMode.Picture -> R.string.video_mode_picture
    VideoMode.Speed -> R.string.video_mode_speed
    VideoMode.Sound -> R.string.video_mode_sound
    VideoMode.Fades -> R.string.video_mode_fades
    VideoMode.Markup -> R.string.editor_markup
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Transport(state: VideoEditorState) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorButton(R.drawable.video_previous_frame, R.string.video_previous_frame) { state.step(-1) }
        FilledIconButton(
            onClick = state::togglePlaying,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
        ) {
            Icon(
                painterResource(if (state.isPlaying) R.drawable.video_pause else R.drawable.video_play),
                stringResource(if (state.isPlaying) R.string.video_pause else R.string.video_play),
            )
        }
        EditorButton(R.drawable.video_next_frame, R.string.video_next_frame) { state.step(1) }
        TimeText(state)
    }
}

/** Apart from the buttons, because it changes with every frame. */
@Composable
private fun TimeText(state: VideoEditorState) = Text(
    stringResource(R.string.video_time, timeLabel(state.position), timeLabel(state.document.length)),
    // The timeline reports the same.
    modifier = Modifier.clearAndSetSemantics {},
    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
)

/** The photo tools for one frame, over everything else. */
@Composable
private fun FrameTools(state: VideoEditorState, session: FrameSession) {
    val editor = session.editor
    BackHandler { state.closeSession() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding(),
    ) {
        val isWide = maxWidth > maxHeight
        val maxControlsHeight = maxHeight * 0.55f
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorButton(R.drawable.editor_close, R.string.editor_cancel, onClick = state::closeSession)
                Spacer(Modifier.weight(1f))
                EditorButton(R.drawable.editor_undo, R.string.editor_undo, editor.history.canUndo, editor::undo)
                EditorButton(R.drawable.editor_redo, R.string.editor_redo, editor.history.canRedo, editor::redo)
                Spacer(Modifier.weight(1f))
                Button(onClick = state::finishSession) { Text(stringResource(R.string.video_done)) }
            }
            if (isWide) {
                Row(Modifier.weight(1f)) {
                    ImageCanvas(
                        editor,
                        Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    Controls(
                        editor,
                        Modifier
                            .width(360.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        session.modes,
                    )
                }
            } else {
                ImageCanvas(
                    editor,
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                Controls(
                    editor,
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxControlsHeight)
                        .verticalScroll(rememberScrollState()),
                    session.modes,
                )
            }
        }
    }
}

/** Covers everything and swallows touches. */
@Composable
private fun Cover(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Loading() = Cover {
    val label = stringResource(R.string.video_loading)
    LoadingIndicator(Modifier.semantics { contentDescription = label })
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Saving(progress: Float, onCancel: () -> Unit) = Cover {
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 400.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.video_saving),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge,
        )
        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.video_saving_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onCancel) { Text(stringResource(R.string.editor_cancel)) }
    }
}
