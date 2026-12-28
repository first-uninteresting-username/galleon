package io.github.first_uninteresting_username.galleon.editor.video

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.editor.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val STRIP = 60.dp
private val LANE = 14.dp
private val REACH = 22.dp
private val TOP = 8.dp

/**
 * The clips in a row, moving beneath a line in the middle that marks the current time. Drag to go
 * through the video, pinch to see more or less of it, and drag an end of the clip in the middle to
 * shorten or lengthen it.
 */
@Composable
internal fun Timeline(state: VideoEditorState, modifier: Modifier = Modifier) {
    val sources = remember(state.document.clips) { state.document.clips.map(Clip::source).distinctBy(VideoSource::uri) }
    LaunchedEffect(sources) { state.loadThumbnails(sources) }
    val density = LocalDensity.current
    // Pixels per millisecond.
    var scale by remember { mutableFloatStateOf(with(density) { 60.dp.toPx() } / 1000) }
    val colors = MaterialTheme.colorScheme
    val resources = LocalResources.current
    val label = stringResource(R.string.video_timeline)
    val document = state.document
    val lanes = (if (document.marks.isEmpty()) 0 else 1) + (if (document.music == null) 0 else 1)
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(STRIP + TOP * 2 + LANE * lanes)
            .systemGestureExclusion()
            .pointerInput(state) {
                timelineGestures(state, { scale }) { factor ->
                    scale = (scale * factor).coerceIn(4.dp.toPx() / 1000, 600.dp.toPx() / 1000)
                }
            }
            .semantics {
                contentDescription = label
                stateDescription = resources.getString(
                    R.string.video_timeline_state,
                    timeLabel(state.position),
                    state.currentClip + 1,
                    state.document.clips.size,
                )
                val length = state.document.length.toFloat()
                progressBarRangeInfo = ProgressBarRangeInfo(state.position.toFloat(), 0f..length)
                setProgress {
                    state.pause()
                    state.seek(it.toLong())
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(resources.getString(R.string.video_previous_cut)) {
                        state.goToCut(-1)
                        true
                    },
                    CustomAccessibilityAction(resources.getString(R.string.video_next_cut)) {
                        state.goToCut(1)
                        true
                    },
                )
            },
    ) {
        val shown = state.document
        val cuts = shown.cuts
        val current = state.currentClip
        fun x(time: Long) = size.width / 2 + (time - state.position) * scale
        val top = TOP.toPx()
        val height = STRIP.toPx()
        shown.clips.forEachIndexed { index, clip ->
            val left = x(cuts[index])
            val right = x(cuts[index + 1])
            if (right < 0 || left > size.width) return@forEachIndexed
            val gap = 1.dp.toPx()
            val area = RoundRect(left + gap, top, max(right - gap, left + gap + 1), top + height, CornerRadius(8.dp.toPx()))
            clipPath(Path().apply { addRoundRect(area) }) {
                drawRect(colors.surfaceContainerHighest, Offset(left, top), Size(right - left, height))
                state.thumbnails[clip.source.uri]?.let { drawThumbnails(it, clip, left, right, top, height, scale, paint) }
                clip.fade?.let { drawFade(it, left, right, top, height, scale, isIn = true) }
                val next = if (index == shown.clips.lastIndex) shown.ending else shown.clips[index + 1].fade
                next?.let { drawFade(it, left, right, top, height, scale, isIn = false) }
            }
            if (index == current) drawHandles(area, colors)
        }
        var lane = top + height + 4.dp.toPx()
        val thickness = LANE.toPx() - 6.dp.toPx()
        if (shown.marks.isNotEmpty()) {
            for (mark in shown.marks) {
                val color = if (mark == state.selectedMark) colors.primary else colors.tertiary
                drawBar(color.copy(alpha = 0.8f), x(mark.start), x(mark.end), lane, thickness)
            }
            lane += LANE.toPx()
        }
        if (shown.music != null) drawBar(colors.secondary, x(0), x(shown.length), lane, thickness)
        drawLine(Color.White, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.drawBar(color: Color, from: Float, to: Float, y: Float, thickness: Float) {
    drawRoundRect(color, Offset(from, y), Size(max(to - from, thickness), thickness), CornerRadius(thickness / 2))
}

private fun DrawScope.drawThumbnails(
    pictures: Map<Long, Bitmap>,
    clip: Clip,
    left: Float,
    right: Float,
    top: Float,
    height: Float,
    scale: Float,
    paint: Paint,
) {
    if (pictures.isEmpty()) return
    val times = pictures.keys.sorted()
    val width = height * (clip.source.width / clip.source.height.toFloat()).coerceIn(0.4f, 2.5f)
    // Only what is on screen.
    var tile = max(0, ((-left) / width).toInt())
    val target = RectF()
    val part = Rect()
    while (left + tile * width < minOf(right, size.width)) {
        val x = left + tile * width
        val time = clip.start + ((x - left) / scale * clip.speed).toLong()
        val bitmap = pictures.getValue(times.minBy { abs(it - time) })
        // Fills the tile and cuts off the rest.
        val cut = minOf(bitmap.width / width, bitmap.height / height)
        val partWidth = (width * cut / 2).roundToInt()
        val partHeight = (height * cut / 2).roundToInt()
        part.set(
            bitmap.width / 2 - partWidth,
            bitmap.height / 2 - partHeight,
            bitmap.width / 2 + partWidth,
            bitmap.height / 2 + partHeight,
        )
        target.set(x, top, x + width, top + height)
        drawContext.canvas.nativeCanvas.drawBitmap(bitmap, part, target, paint)
        tile++
    }
}

/** A wedge of the color that the clip fades from or to. */
private fun DrawScope.drawFade(
    fade: Fade,
    left: Float,
    right: Float,
    top: Float,
    height: Float,
    scale: Float,
    isIn: Boolean,
) {
    val width = minOf(fade.length / 2 * scale, (right - left) / 2)
    val edge = if (isIn) left else right
    val inner = if (isIn) left + width else right - width
    val wedge = Path().apply {
        moveTo(edge, top)
        lineTo(inner, top)
        lineTo(edge, top + height)
        close()
    }
    drawPath(wedge, if (fade.color == FadeColor.White) Color.White else Color.Black)
}

private fun DrawScope.drawHandles(area: RoundRect, colors: ColorScheme) {
    drawRoundRect(
        colors.primary,
        Offset(area.left, area.top),
        Size(area.width, area.height),
        area.topLeftCornerRadius,
        style = Stroke(3.dp.toPx()),
    )
    val length = 20.dp.toPx()
    val middle = (area.top + area.bottom) / 2
    for (x in listOf(area.left, area.right)) {
        fun bar(color: Color, width: Float) = drawLine(
            color,
            Offset(x, middle - length / 2),
            Offset(x, middle + length / 2),
            width,
            StrokeCap.Round,
        )
        bar(colors.primary, 10.dp.toPx())
        bar(colors.onPrimary, 2.dp.toPx())
    }
}

private suspend fun PointerInputScope.timelineGestures(
    state: VideoEditorState,
    scale: () -> Float,
    onZoom: Density.(Float) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val index = state.currentClip
    val start = state.position
    fun x(time: Long) = size.width / 2 + (time - start) * scale()
    val isOnStrip = down.position.y <= (STRIP + TOP * 2).toPx()
    val toStart = abs(down.position.x - x(state.document.cuts[index]))
    val toEnd = abs(down.position.x - x(state.document.cuts[index + 1]))
    val handle = when {
        !isOnStrip || minOf(toStart, toEnd) > REACH.toPx() -> null
        // Both are near for short clips: the one on the side of the finger.
        else -> if (toStart < toEnd) true else false
    }
    var isDragging = false
    var isZooming = false
    var isFinished = false
    var origin = down.position.x
    var from = start
    try {
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (pressed > 1 && !(isDragging && handle != null)) {
                isZooming = true
                onZoom(event.calculateZoom())
                event.changes.forEach { it.consume() }
                continue
            }
            val finger = event.changes.find { it.id == down.id }
            if (finger == null || !finger.pressed) break
            if (isZooming) {
                // One finger is left. Go on from here instead of jumping.
                isZooming = false
                isDragging = true
                origin = finger.position.x
                from = state.position
            }
            val distance = finger.position.x - origin
            if (!isDragging) {
                if (abs(distance) < viewConfiguration.touchSlop) continue
                isDragging = true
                origin = finger.position.x
                state.pause()
                if (handle != null) state.startTrimming()
                continue
            }
            val time = (distance / scale()).toLong()
            if (handle != null) state.trimBy(index, handle, time) else state.seek(from - time)
            finger.consume()
        }
        isFinished = true
        if (isDragging && handle != null) {
            state.finishTrimming(index, handle)
        } else if (!isDragging && !isZooming) {
            tap(state, start + ((down.position.x - size.width / 2) / scale()).toLong(), isOnStrip)
        }
    } finally {
        if (!isFinished) state.cancelTrimming()
    }
}

private fun tap(state: VideoEditorState, time: Long, isOnStrip: Boolean) {
    if (time !in 0..state.document.length) return
    state.pause()
    if (!isOnStrip) {
        // The shortest one, as it could otherwise never be reached.
        state.document.marks.filter { time in it.start..it.end }.minByOrNull { it.end - it.start }?.let {
            state.selectedMark = it
            state.mode = VideoMode.Markup
        }
    }
    state.seek(time)
}

/** Such as 1:02.5. */
internal fun timeLabel(time: Long): String {
    val tenths = time / 100
    return "%d:%02d.%d".format(tenths / 600, tenths / 10 % 60, tenths % 10)
}
