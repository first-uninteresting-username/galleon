package io.github.first_uninteresting_username.galleon.editor

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs

private val MARGIN = 24.dp
private val TOUCH_RADIUS = 28.dp
private val HANDLE_LENGTH = 20.dp

/**
 * The edited image. While cropping it has the crop box over it: drag a handle to resize, or the
 * image to move it. In the markup mode, fingers draw. In the others, holding one on the image shows
 * the colors from before the edit.
 */
@Composable
internal fun ImageCanvas(state: EditorState, modifier: Modifier = Modifier) {
    LaunchedEffect(state, state.transitionCount) {
        // No bounce: the image should settle exactly where it belongs.
        animate(
            initialValue = state.transitionProgress,
            targetValue = 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        ) { value, _ -> state.transitionProgress = value }
    }
    val margin = with(LocalDensity.current) { MARGIN.toPx() }
    val painter = remember(state) { ImagePainter(state.preview.bitmap) }
    val markPainter = remember(state) { MarkPainter(state.preview.bitmap, isOnScreen = true) }
    val mode = state.mode
    val isCropMode = mode == EditorMode.Crop
    val resources = LocalResources.current
    val description = stringResource(
        when (mode) {
            EditorMode.Crop -> R.string.editor_canvas
            EditorMode.Markup -> R.string.editor_markup_photo
            else -> R.string.editor_photo
        },
    )
    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged {
                state.viewport = Size(
                    (it.width - 2 * margin).coerceAtLeast(1f),
                    (it.height - 2 * margin).coerceAtLeast(1f),
                )
            }
            // The handles can be next to the edge, where a drag would otherwise go back.
            .then(if (mode == EditorMode.Crop || mode == EditorMode.Markup) Modifier.systemGestureExclusion() else Modifier)
            .pointerInput(state, mode) {
                when (mode) {
                    EditorMode.Crop -> cropGestures(state)
                    EditorMode.Markup -> markupGestures(state)
                    else -> compareGesture(state)
                }
            }
            .semantics {
                contentDescription = description
                if (state.mode == EditorMode.Markup) {
                    selectionLabel(state.markup, resources)?.let { stateDescription = it }
                }
                customActions = canvasActions(state, resources)
                // Says what an action did.
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        if (state.viewport == Size.Zero) return@Canvas
        val pose = state.pose
        val matrix = state.imageToScreen(size)
        val marksToScreen = state.marksToScreen(size)
        drawIntoCanvas {
            painter.draw(it.nativeCanvas, state.preview.fullSize, matrix, state.shown)
            markPainter.draw(it.nativeCanvas, state.shown, marksToScreen)
            // Read first, so that this is drawn again whenever the stroke grows.
            if (state.markup.strokeVersion >= 0) {
                state.markup.stroke?.let { stroke ->
                    markPainter.draw(it.nativeCanvas, stroke, marksToScreen)
                }
            }
        }
        rotate(pose.rotation) {
            val frame = frame(state, pose, size.center)
            // The rest of the image shows through while the crop changes.
            val shade = if (!isCropMode) 1f else if (state.isCropping) 0.55f else 0.8f
            drawShade(frame, shade)
            if (isCropMode) drawFrame(frame, state.isCropping)
        }
        state.markup.selectedMark?.let { drawSelection(it, marksToScreen) }
    }
}

private fun frame(state: EditorState, pose: ViewPose, screenCenter: Offset): Rect {
    val geometry = state.geometry
    val image = state.preview.fullSize
    val center =
        state.onScreen(geometry.centerX * image.width, geometry.centerY * image.height, pose)
    val (width, height) = state.math.outputSize(geometry)
    val size = Size(width, height) * pose.scale
    return Rect(screenCenter + center - Offset(size.width / 2, size.height / 2), size)
}

/** Darkens everything outside of [frame]. */
private fun DrawScope.drawShade(frame: Rect, alpha: Float) {
    clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) {
        // Larger than the canvas, to cover it while turning.
        drawRect(
            color = Color.Black.copy(alpha = alpha),
            topLeft = Offset(-size.maxDimension, -size.maxDimension),
            size = Size(size.maxDimension * 3, size.maxDimension * 3),
        )
    }
}

private fun DrawScope.drawFrame(frame: Rect, isCropping: Boolean) {
    if (isCropping) {
        for (third in 1..2) {
            val x = frame.left + frame.width * third / 3
            val y = frame.top + frame.height * third / 3
            val color = Color.White.copy(alpha = 0.5f)
            drawLine(color, Offset(x, frame.top), Offset(x, frame.bottom), 1.dp.toPx())
            drawLine(color, Offset(frame.left, y), Offset(frame.right, y), 1.dp.toPx())
        }
    }
    drawRect(
        color = Color.White.copy(alpha = 0.7f),
        topLeft = frame.topLeft,
        size = frame.size,
        style = Stroke(1.dp.toPx()),
    )

    val width = 4.dp.toPx()
    val lengthX = HANDLE_LENGTH.toPx().coerceAtMost(frame.width / 3)
    val lengthY = HANDLE_LENGTH.toPx().coerceAtMost(frame.height / 3)
    fun bar(from: Offset, to: Offset) = drawLine(Color.White, from, to, width, StrokeCap.Round)
    for (x in listOf(-1, 1)) {
        for (y in listOf(-1, 1)) {
            val corner = positionOf(Handle(x, y), frame)
            bar(corner, corner - Offset(x * lengthX, 0f))
            bar(corner, corner - Offset(0f, y * lengthY))
        }
        val side = positionOf(Handle(x, 0), frame)
        bar(side - Offset(0f, lengthY / 2), side + Offset(0f, lengthY / 2))
        val end = positionOf(Handle(0, x), frame)
        bar(end - Offset(lengthX / 2, 0f), end + Offset(lengthX / 2, 0f))
    }
}

private fun positionOf(handle: Handle, frame: Rect) = Offset(
    frame.center.x + handle.x * frame.width / 2,
    frame.center.y + handle.y * frame.height / 2,
)

/** The handle at [point]: a corner if one is near, or else any part of a side. */
private fun handleAt(point: Offset, frame: Rect, radius: Float): Handle? {
    val corners = listOf(Handle(-1, -1), Handle(1, -1), Handle(-1, 1), Handle(1, 1))
    corners.minBy { (positionOf(it, frame) - point).getDistance() }
        .takeIf { (positionOf(it, frame) - point).getDistance() <= radius }
        ?.let { return it }
    // Small boxes keep room in the middle for moving the image.
    val reachX = radius.coerceAtMost(frame.width / 4)
    val reachY = radius.coerceAtMost(frame.height / 4)
    fun near(position: Float, side: Float, isInside: Boolean, reach: Float) =
        abs(position - side) <= if (isInside) reach else radius
    val isInside = frame.contains(point)
    return when {
        point.y in frame.top..frame.bottom ->
            when {
                near(point.x, frame.left, isInside, reachX) -> Handle(-1, 0)
                near(point.x, frame.right, isInside, reachX) -> Handle(1, 0)
                near(point.y, frame.top, isInside, reachY) -> Handle(0, -1)
                near(point.y, frame.bottom, isInside, reachY) -> Handle(0, 1)
                else -> null
            }
        point.x in frame.left..frame.right ->
            when {
                near(point.y, frame.top, isInside, reachY) -> Handle(0, -1)
                near(point.y, frame.bottom, isInside, reachY) -> Handle(0, 1)
                else -> null
            }
        else -> null
    }
}

private suspend fun PointerInputScope.compareGesture(state: EditorState) = awaitEachGesture {
    awaitFirstDown()
    state.isPressed = true
    try {
        do {
            val event = awaitPointerEvent()
        } while (event.changes.any { it.pressed })
    } finally {
        state.isPressed = false
    }
}

private suspend fun PointerInputScope.cropGestures(state: EditorState) = awaitEachGesture {
    val down = awaitFirstDown()
    val center = size.toSize().center
    val handle = handleAt(down.position, frame(state, state.pose, center), TOUCH_RADIUS.toPx())
    val start = state.geometry
    var isActive = false
    try {
        var isPressed = true
        while (isPressed) {
            val event = awaitPointerEvent()
            isPressed = event.changes.any { it.pressed }
            if (event.changes.none { it.positionChanged() }) continue
            if (!isActive) {
                state.startCropping(holdView = handle != null)
                isActive = true
            }
            if (handle == null) {
                state.panAndZoom(event.calculatePan(), event.calculateZoom())
            } else {
                // Other fingers don't matter while a handle is held.
                val finger = event.changes.find { it.id == down.id } ?: break
                state.dragHandle(start, handle, finger.position - down.position)
                if (!finger.pressed) break
            }
            event.changes.forEach { it.consume() }
        }
    } finally {
        if (isActive) state.finishGesture()
    }
}
