package io.github.first_uninteresting_username.galleon.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.media.MediaItem

// How far to pinch for the next size.
private const val PINCH_STEP = 1.25f

/** Two fingers change the size in steps. One finger is left to the grid for scrolling. */
@Composable
fun Modifier.pinchToResize(size: Int, onSizeChange: (Int) -> Unit): Modifier {
    val currentSize by rememberUpdatedState(size)
    val currentOnSizeChange by rememberUpdatedState(onSizeChange)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    zoom *= event.calculateZoom()
                    event.changes.forEach { it.consume() }
                    val step = when {
                        zoom > PINCH_STEP -> 1
                        zoom < 1 / PINCH_STEP -> -1
                        else -> 0
                    }
                    if (step != 0) {
                        zoom = 1f
                        val next = currentSize + step
                        if (next in thumbnailWidths.indices) currentOnSizeChange(next)
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

/**
 * Holding an item selects it, and moving on from there selects everything in between. Starting on
 * a selected item deselects instead. Near the top or bottom edge the grid scrolls along.
 */
@Composable
fun Modifier.dragToSelect(
    items: List<MediaItem>,
    selected: Set<Long>,
    onSelect: (Set<Long>) -> Unit,
    state: LazyGridState,
): Modifier {
    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val haptics = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current

    // Where the finger is while selecting.
    var pointer by remember { mutableStateOf<Offset?>(null) }
    val isSelecting = pointer != null
    LaunchedEffect(isSelecting, state, isRtl) {
        val start = pointer ?: return@LaunchedEffect
        val firstId = state.itemAt(start, isRtl) ?: return@LaunchedEffect
        val before = currentSelected
        val deselect = firstId in before
        var lastId: Long? = null
        var lastFrame = withFrameNanos { it }
        while (true) {
            val position = pointer ?: break
            val id = state.itemAt(position, isRtl)
            if (id != null && id != lastId) {
                if (lastId != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                lastId = id
                val range = currentItems.idsBetween(firstId, id)
                currentOnSelect(if (deselect) before - range else before + range)
            }
            val frame = withFrameNanos { it }
            val speed = with(density) { state.edgeScrollSpeed(position.y, 88.dp.toPx(), 1400.dp.toPx()) }
            if (speed != 0f) state.scrollBy(speed * (frame - lastFrame) / 1e9f)
            lastFrame = frame
        }
    }

    return pointerInput(state, isRtl) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (state.itemAt(down.position, isRtl, exact = true) == null) return@awaitEachGesture
            if (!awaitHold(down)) return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                pointer = down.position
                // Consuming in the first pass keeps the grid from scrolling and items from
                // treating the release as a click.
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.find { it.id == down.id }
                    if (change != null) pointer = change.position
                    event.changes.forEach { it.consume() }
                } while (change?.pressed == true)
            } finally {
                pointer = null
            }
        }
    }
}

/** False if the finger moves, lifts or is joined by another before the hold is long enough. */
private suspend fun AwaitPointerEventScope.awaitHold(down: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.singleOrNull() ?: break
            val moved = (change.position - down.position).getDistance()
            // The item itself consumes the first event, when it is pressed.
            val isTaken = change.isConsumed && change.uptimeMillis != down.uptimeMillis
            if (!change.pressed || isTaken || moved > viewConfiguration.touchSlop) break
        }
        false
    } ?: true

/**
 * The ID of the media item at [position], or of the last one before it in reading order. With
 * [exact], null unless the position is on an item.
 */
private fun LazyGridState.itemAt(position: Offset, isRtl: Boolean, exact: Boolean = false): Long? {
    val y = position.y + layoutInfo.viewportStartOffset
    // Media items have Long keys. Headers do not.
    val media = layoutInfo.visibleItemsInfo.filter { it.key is Long }
    val hit = if (exact) {
        media.find {
            y.toInt() in it.offset.y..<it.offset.y + it.size.height &&
                position.x.toInt() in it.offset.x..<it.offset.x + it.size.width
        }
    } else {
        media.lastOrNull {
            val isReached = if (isRtl) {
                position.x <= it.offset.x + it.size.width
            } else {
                position.x >= it.offset.x
            }
            y > it.offset.y + it.size.height || (y >= it.offset.y && isReached)
        } ?: media.firstOrNull()
    }
    return hit?.key as Long?
}

/** Rises from zero at [zone] pixels from an edge to [maxSpeed] pixels per second at the edge. */
private fun LazyGridState.edgeScrollSpeed(y: Float, zone: Float, maxSpeed: Float): Float {
    val top = layoutInfo.beforeContentPadding.toFloat()
    val bottom = layoutInfo.viewportSize.height.toFloat()
    val depth = when {
        y < top + zone -> -(top + zone - y)
        y > bottom - zone -> y - (bottom - zone)
        else -> 0f
    }
    return (depth / zone).coerceIn(-1f, 1f) * maxSpeed
}

internal fun List<MediaItem>.idsBetween(first: Long, last: Long): Set<Long> {
    val from = indexOfFirst { it.id == first }
    val to = indexOfFirst { it.id == last }
    if (from < 0 || to < 0) return emptySet()
    return subList(minOf(from, to), maxOf(from, to) + 1).mapTo(HashSet()) { it.id }
}
