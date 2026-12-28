package io.github.first_uninteresting_username.galleon.editor.video

import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.editor.EditorButton
import io.github.first_uninteresting_username.galleon.editor.EditorMode
import io.github.first_uninteresting_username.galleon.editor.EditorSlider
import io.github.first_uninteresting_username.galleon.editor.HiddenMark
import io.github.first_uninteresting_username.galleon.editor.LineMark
import io.github.first_uninteresting_username.galleon.editor.Mark
import io.github.first_uninteresting_username.galleon.editor.R
import io.github.first_uninteresting_username.galleon.editor.ShapeMark
import io.github.first_uninteresting_username.galleon.editor.StrokeMark
import io.github.first_uninteresting_username.galleon.editor.TextMark
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** An icon with its name below, as these actions are hard to tell apart by icons alone. */
@Composable
private fun Action(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.38f)
            .semantics { role = Role.Button },
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .widthIn(min = 72.dp, max = 112.dp)
                .heightIn(min = 72.dp)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(icon), contentDescription = null)
            Text(
                stringResource(label),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun Scrolling(isGroup: Boolean = false, content: @Composable () -> Unit) = Row(
    modifier = Modifier
        .then(if (isGroup) Modifier.selectableGroup() else Modifier)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) { content() }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Choice(label: String, isSelected: Boolean, onClick: () -> Unit) = ToggleButton(
    checked = isSelected,
    onCheckedChange = { onClick() },
    modifier = Modifier.semantics { role = Role.RadioButton },
) { Text(label) }

@Composable
private fun Hint(@StringRes text: Int) = Text(
    stringResource(text),
    modifier = Modifier.padding(horizontal = 24.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.bodySmall,
)

@Composable
internal fun CutTools(state: VideoEditorState, onAddVideos: () -> Unit) {
    val index = state.currentClip
    val last = state.document.clips.lastIndex
    Scrolling {
        Action(R.drawable.video_split, R.string.video_split, state.canSplit) { state.split() }
        Action(R.drawable.video_start, R.string.video_start_here, onClick = state::startHere)
        Action(R.drawable.video_end, R.string.video_end_here, onClick = state::endHere)
        Action(R.drawable.editor_delete, R.string.video_delete_clip, last > 0, state::delete)
        Action(R.drawable.video_add, R.string.video_add) {
            state.pause()
            onAddVideos()
        }
        if (last > 0) {
            Action(R.drawable.video_earlier, R.string.video_move_earlier, index > 0) { state.move(-1) }
            Action(R.drawable.video_later, R.string.video_move_later, index < last) { state.move(1) }
        }
    }
}

@Composable
internal fun PictureTools(state: VideoEditorState) {
    Scrolling {
        Action(R.drawable.video_crop, R.string.editor_crop) { state.openPicture(EditorMode.Crop) }
        Action(R.drawable.video_adjust, R.string.editor_adjust) { state.openPicture(EditorMode.Adjust) }
        Action(R.drawable.video_filters, R.string.editor_filters) { state.openPicture(EditorMode.Filter) }
        if (state.document.clips.size > 1) {
            Action(R.drawable.video_all, R.string.video_colors_everywhere, onClick = state::useColorsEverywhere)
        }
    }
}

@Composable
internal fun SpeedTools(state: VideoEditorState) {
    val current = state.document.clips[state.currentClip].speed
    Scrolling(isGroup = true) {
        SPEEDS.forEach { speed ->
            Choice(stringResource(R.string.video_speed, decimal(speed)), speed == current) { state.changeSpeed(speed) }
        }
    }
}

/** Without a decimal point where it isn't needed. */
private fun decimal(number: Float) =
    if (number % 1 == 0f) number.toInt().toString() else "%.2f".format(number).trimEnd('0')

/** A slider whose value only counts when the finger is lifted, as every change restarts the preview. */
@Composable
private fun LateSlider(value: Float, @StringRes label: Int, valueLabel: (Float) -> String, onChange: (Float) -> Unit) {
    var dragged by remember { mutableFloatStateOf(-1f) }
    val shown = if (dragged >= 0) dragged else value
    val name = stringResource(label)
    Column(Modifier.padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(name, style = MaterialTheme.typography.labelLarge)
            Text(valueLabel(shown), style = MaterialTheme.typography.labelLarge)
        }
        EditorSlider(
            value = shown,
            label = name,
            valueLabel = valueLabel(shown),
            isCentered = false,
            onChange = { dragged = it },
            onFinish = {
                if (dragged >= 0) onChange(dragged)
                dragged = -1f
            },
        )
    }
}

@Composable
internal fun SoundTools(state: VideoEditorState, onAddMusic: () -> Unit) {
    val document = state.document
    val clip = document.clips[state.currentClip]
    val resources = LocalResources.current
    val percent = { part: Float -> resources.getString(R.string.editor_percent, (part * 100).roundToInt()) }
    if (clip.source.hasSound) {
        LateSlider(clip.volume, R.string.video_clip_volume, percent) { volume ->
            state.changeClip { it.copy(volume = volume) }
        }
    } else {
        Hint(R.string.video_clip_silent)
    }
    val music = document.music
    if (music == null) {
        TextButton(
            onClick = {
                state.pause()
                onAddMusic()
            },
        ) {
            Icon(painterResource(R.drawable.video_music), contentDescription = null)
            Text(stringResource(R.string.video_add_music), Modifier.padding(start = 8.dp))
        }
        return
    }
    Row(
        modifier = Modifier.padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.video_music), contentDescription = null)
        Text(
            music.name,
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            maxLines = 1,
        )
        EditorButton(R.drawable.editor_delete, R.string.video_remove_music) { state.setMusic(null) }
    }
    LateSlider(music.volume, R.string.video_music_volume, percent) { state.setMusic(music.copy(volume = it)) }
    val latest = (music.duration - 1000).coerceAtLeast(1)
    LateSlider(
        music.start / latest.toFloat(),
        R.string.video_music_position,
        { timeLabel((it * latest).roundToLong()) },
    ) { state.setMusic(music.copy(start = (it * latest).roundToLong())) }
    Scrolling {
        FilterChip(
            selected = music.fadesIn,
            onClick = { state.setMusic(music.copy(fadesIn = !music.fadesIn)) },
            label = { Text(stringResource(R.string.video_music_fade_in)) },
        )
        FilterChip(
            selected = music.fadesOut,
            onClick = { state.setMusic(music.copy(fadesOut = !music.fadesOut)) },
            label = { Text(stringResource(R.string.video_music_fade_out)) },
        )
    }
}

@Composable
internal fun FadeTools(state: VideoEditorState) {
    val document = state.document
    val index = state.currentClip
    FadeChoice(
        if (index == 0) R.string.video_fade_opening else R.string.video_fade_between,
        document.clips[index].fade,
    ) { fade -> state.changeClip { it.copy(fade = fade) } }
    if (index == document.clips.lastIndex) {
        FadeChoice(R.string.video_fade_ending, document.ending) { state.change(document.copy(ending = it)) }
    }
}

@Composable
private fun FadeChoice(@StringRes title: Int, fade: Fade?, onChange: (Fade?) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
    Scrolling {
        Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.video_fade_none), fade == null) { onChange(null) }
            for ((color, label) in listOf(
                FadeColor.Black to R.string.editor_black,
                FadeColor.White to R.string.editor_white,
            )) {
                Choice(stringResource(label), fade?.color == color) { onChange(fade?.copy(color = color) ?: Fade(color)) }
            }
        }
        if (fade != null) {
            Text(stringResource(R.string.video_fade_length), Modifier.padding(start = 8.dp))
            Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                for (length in listOf(500L, 1000L, 2000L)) {
                    Choice(stringResource(R.string.video_seconds, decimal(length / 1000f)), fade.length == length) {
                        onChange(fade.copy(length = length))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MarkTools(state: VideoEditorState) {
    val document = state.document
    val selected = state.selectedMark
    if (document.marks.isNotEmpty()) {
        Scrolling(isGroup = true) {
            document.marks.forEach { mark ->
                Choice(
                    stringResource(R.string.video_mark_time, nameOf(mark.mark), timeLabel(mark.start), timeLabel(mark.end)),
                    mark == selected,
                ) {
                    state.selectedMark = mark
                    // Go to where it can be seen.
                    if (state.position !in mark.start until mark.end) state.seek(mark.start)
                }
            }
        }
    } else {
        Hint(R.string.video_marks_hint)
    }
    Scrolling {
        Action(R.drawable.editor_pen, R.string.video_draw, onClick = state::openMarkup)
        if (selected != null) {
            val time = state.position
            Action(R.drawable.video_start, R.string.video_start_here, time < selected.end - 1) {
                state.changeMark(selected, selected.copy(start = time))
            }
            Action(R.drawable.video_end, R.string.video_end_here, time > selected.start) {
                state.changeMark(selected, selected.copy(end = time))
            }
            Action(R.drawable.video_all, R.string.video_mark_always) {
                state.changeMark(selected, selected.copy(start = 0, end = document.length))
            }
            Action(R.drawable.editor_delete, R.string.editor_delete) { state.changeMark(selected, null) }
        }
    }
}

@Composable
private fun nameOf(mark: Mark): String = when (mark) {
    is StrokeMark -> stringResource(if (mark.isHighlighter) R.string.editor_tool_highlighter else R.string.editor_tool_pen)
    is LineMark -> stringResource(if (mark.isArrow) R.string.editor_tool_arrow else R.string.editor_tool_line)
    is ShapeMark -> stringResource(if (mark.isEllipse) R.string.editor_tool_ellipse else R.string.editor_tool_rectangle)
    is TextMark -> mark.text.take(20)
    is HiddenMark -> stringResource(R.string.editor_hidden_area)
}

@Composable
internal fun SaveDialog(
    document: VideoDocument,
    exporter: VideoExporter,
    onSave: (VideoOutput) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val choices = remember(document) { exporter.choicesFor(document) }
    var kind by remember { mutableStateOf(choices.kinds.firstOrNull()) }
    var shortSide by remember { mutableStateOf<Int?>(null) }
    var keepsHdr by remember { mutableStateOf(choices.canKeepHdr) }
    val isVideo = kind == VideoKind.H264 || kind == VideoKind.H265
    val output = kind?.let { VideoOutput(it, shortSide, keepsHdr && choices.canKeepHdr && it == VideoKind.H265) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(onClick = { output?.let(onSave) }, enabled = output != null) {
                Text(stringResource(R.string.video_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
        title = { Text(stringResource(R.string.video_save_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Column(Modifier.selectableGroup()) {
                    choices.kinds.forEach { KindChoice(it, it == kind) { kind = it } }
                }
                if (isVideo && choices.shortSides.size > 1) {
                    Text(stringResource(R.string.video_resolution), style = MaterialTheme.typography.labelLarge)
                    Row(
                        Modifier
                            .selectableGroup()
                            .horizontalScroll(rememberScrollState()),
                        Arrangement.spacedBy(8.dp),
                    ) {
                        choices.shortSides.forEach { side ->
                            FilterChip(
                                selected = side == shortSide,
                                onClick = { shortSide = side },
                                label = {
                                    Text(
                                        if (side == null) {
                                            stringResource(R.string.video_resolution_original)
                                        } else {
                                            stringResource(R.string.video_resolution_lines, side)
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
                if (kind == VideoKind.H265 && choices.canKeepHdr) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(keepsHdr, role = Role.Switch) { keepsHdr = it }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.video_keep_hdr), Modifier.weight(1f))
                        Switch(keepsHdr, onCheckedChange = null)
                    }
                }
                if (isVideo && document.hasMixedBrightness) Text(stringResource(R.string.video_mixed_hdr))
                if (output != null) {
                    val size = Formatter.formatShortFileSize(context, exporter.estimate(document, output))
                    Text(stringResource(R.string.video_estimate, size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}

@Composable
private fun KindChoice(kind: VideoKind, isSelected: Boolean, onClick: () -> Unit) {
    val (label, hint) = when (kind) {
        VideoKind.H264 -> R.string.video_format_h264 to R.string.video_format_h264_hint
        VideoKind.H265 -> R.string.video_format_h265 to R.string.video_format_h265_hint
        VideoKind.Gif -> R.string.video_format_gif to R.string.video_format_gif_hint
        VideoKind.Sound -> R.string.video_format_sound to R.string.video_format_sound_hint
    }
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(isSelected, onClick = null)
        Column {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
