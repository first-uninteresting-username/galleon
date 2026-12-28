package io.github.first_uninteresting_username.galleon.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val HANDLE_HEIGHT = 64.dp
private const val HIDE_DELAY_MS = 1500L

// Below this many screens of content, scrolling normally is quick enough.
private const val MIN_SCREENS = 3

/** A handle at the edge of the grid that appears while scrolling. [label] names what is at an index. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FastScroller(
    state: LazyGridState,
    label: @Composable (index: Int) -> String,
    modifier: Modifier = Modifier,
) {
    val isUseful by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            info.totalItemsCount > info.visibleItemsInfo.size * MIN_SCREENS
        }
    }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var isVisible by remember { mutableStateOf(false) }
    val isActive = isDragging || state.isScrollInProgress
    LaunchedEffect(isActive) {
        if (isActive) {
            isVisible = true
        } else {
            delay(HIDE_DELAY_MS)
            isVisible = false
        }
    }

    // TalkBack scrolls the grid itself.
    var track by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
    BoxWithConstraints(
        modifier
            .fillMaxHeight()
            .onGloballyPositioned { track = it }
            .clearAndSetSemantics {},
    ) {
        val travel = with(LocalDensity.current) { (maxHeight - HANDLE_HEIGHT).toPx() }
        val currentTravel by rememberUpdatedState(travel)
        fun handleOffset() =
            ((if (isDragging) dragFraction else state.scrollFraction()) * travel).roundToInt()

        AnimatedVisibility(
            visible = isVisible && isUseful,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, handleOffset()) },
            enter = fadeIn() + slideInHorizontally { it },
            exit = fadeOut() + slideOutHorizontally { it },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(isDragging, enter = fadeIn(), exit = fadeOut()) {
                    val index by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        shadowElevation = 3.dp,
                    ) {
                        Text(
                            text = label(index),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.titleMediumEmphasized,
                        )
                    }
                }
                val width by animateDpAsState(
                    if (isDragging) 14.dp else 6.dp,
                    MaterialTheme.motionScheme.fastSpatialSpec(),
                )
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = HANDLE_HEIGHT)
                        // Otherwise a drag from the edge would go back.
                        .systemGestureExclusion()
                        .onGloballyPositioned { handle = it }
                        .pointerInput(state) {
                            awaitEachGesture {
                                // The handle moves with the finger, so measure along the track.
                                fun PointerInputChange.trackY(): Float {
                                    val from = handle ?: return position.y
                                    return track?.localPositionOf(from, position)?.y ?: position.y
                                }
                                val down = awaitFirstDown()
                                down.consume()
                                val startY = down.trackY()
                                val startFraction = state.scrollFraction()
                                dragFraction = startFraction
                                isDragging = true
                                try {
                                    drag(down.id) { change ->
                                        val moved = change.trackY() - startY
                                        change.consume()
                                        dragFraction =
                                            (startFraction + moved / currentTravel).coerceIn(0f, 1f)
                                        state.scrollToFraction(dragFraction)
                                    }
                                } finally {
                                    isDragging = false
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(
                        Modifier
                            .padding(end = 4.dp)
                            .width(width.coerceAtLeast(0.dp))
                            .height(HANDLE_HEIGHT)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    )
                }
            }
        }
    }
}

/** How far down the grid is, from 0 to 1. Counts items, since most of them have no height yet. */
private fun LazyGridState.scrollFraction(): Float {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return 0f
    val rowSize = info.visibleItemsInfo.count { it.row == first.row }
    val rowProgress = firstVisibleItemScrollOffset.toFloat() / first.size.height.coerceAtLeast(1)
    val hidden = (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)
    return ((firstVisibleItemIndex + rowProgress * rowSize) / hidden).coerceIn(0f, 1f)
}

private fun LazyGridState.scrollToFraction(fraction: Float) {
    val last = layoutInfo.totalItemsCount - 1
    val hidden = (last + 1 - layoutInfo.visibleItemsInfo.size).coerceAtLeast(0)
    // The very end needs the last item, as the number of visible items varies.
    requestScrollToItem(if (fraction == 1f) last else (fraction * hidden).roundToInt())
}
