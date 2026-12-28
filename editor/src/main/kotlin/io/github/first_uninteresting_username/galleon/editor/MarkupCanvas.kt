package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Matrix
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

private val REACH = 24.dp

/** Until a finger has moved this far, a second one means zooming. */
private val ZOOM_START = 24.dp

/** One finger uses the tool or changes the selected mark, and two move and enlarge the image. */
internal suspend fun PointerInputScope.markupGestures(state: EditorState) = awaitEachGesture {
    val markup = state.markup
    val down = awaitFirstDown()
    down.consume()
    val screen = size.toSize()
    val view = state.markView(REACH.toPx(), viewConfiguration.touchSlop / 2)
    val toMarks = Matrix().also { state.marksToScreen(screen).invert(it) }
    fun onMarks(position: Offset): Vector {
        val point = floatArrayOf(position.x, position.y)
        toMarks.mapPoints(point)
        return Vector(point[0], point[1])
    }
    markup.start(onMarks(down.position), down.uptimeMillis, view)
    var isZooming = false
    var isFinished = false
    var farthest = 0f
    try {
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (!isZooming && pressed > 1 && farthest < ZOOM_START.toPx()) {
                markup.cancel()
                isZooming = true
            }
            if (isZooming) {
                val focus = event.calculateCentroid(useCurrent = false)
                if (focus != Offset.Unspecified) {
                    state.zoomBy(focus - screen.center, event.calculatePan(), event.calculateZoom())
                }
            } else {
                val finger = event.changes.find { it.id == down.id }
                if (finger == null || !finger.pressed) {
                    // Another finger may still rest on the screen, but it does nothing.
                    if (!isFinished) markup.end(view)
                    isFinished = true
                } else {
                    // Fast movements are reported in batches.
                    for (past in finger.historical) {
                        markup.move(onMarks(past.position), past.uptimeMillis, view)
                    }
                    markup.move(onMarks(finger.position), finger.uptimeMillis, view)
                    farthest = maxOf(farthest, (finger.position - down.position).getDistance())
                }
            }
            event.changes.forEach { it.consume() }
            if (pressed == 0) break
        }
    } finally {
        if (!isFinished) markup.cancel()
    }
}

/** The frame and handles around the selected mark, in the same size at every zoom. */
internal fun DrawScope.drawSelection(mark: Mark, toScreen: Matrix) {
    fun onScreen(point: Vector): Offset {
        val position = floatArrayOf(point.x, point.y)
        toScreen.mapPoints(position)
        return Offset(position[0], position[1])
    }
    if (mark !is LineMark) {
        val corners = mark.frame.corners.map(::onScreen)
        val outline = Path().apply {
            moveTo(corners[0].x, corners[0].y)
            corners.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        // Dark below light, to be visible on any image.
        drawPath(outline, Color.Black.copy(alpha = 0.5f), style = Stroke(3.dp.toPx()))
        drawPath(outline, Color.White, style = Stroke(1.5.dp.toPx()))
    }
    for (handle in mark.handles.map(::onScreen)) {
        drawCircle(Color.Black.copy(alpha = 0.5f), 9.dp.toPx(), handle)
        drawCircle(Color.White, 8.dp.toPx(), handle)
    }
}
