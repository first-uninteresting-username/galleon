package io.github.first_uninteresting_username.galleon.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.Section

/** The least width of a thumbnail for each size the user can choose, from small to large. */
val thumbnailWidths = listOf(24.dp, 36.dp, 52.dp, 72.dp, 96.dp, 128.dp, 180.dp, 280.dp)

// Enough for the largest of the small sizes on a dense screen.
private const val SMALL_THUMBNAIL_PIXELS = 192

/** Small thumbnails are grouped by month, as headers for days would take most of the space. */
fun groupsByMonth(thumbnailSize: Int) = thumbnailWidths[thumbnailSize] < 60.dp


/** [selected] is null when the user is not selecting. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaGrid(
    sections: List<Section>,
    selected: Set<Long>?,
    onClick: (MediaItem) -> Unit,
    onSelect: (Set<Long>) -> Unit,
    thumbnailSize: Int,
    onThumbnailSizeChange: (Int) -> Unit,
    state: LazyGridState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val byMonth = groupsByMonth(thumbnailSize)
    val gap = if (byMonth) 1.dp else 2.dp
    val items = remember(sections) { sections.flatMap(Section::items) }
    KeepPosition(sections, byMonth, header != null, state)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(thumbnailWidths[thumbnailSize]),
        modifier = modifier
            .fillMaxSize()
            .pinchToResize(thumbnailSize, onThumbnailSizeChange)
            .dragToSelect(items, selected.orEmpty(), onSelect, state),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        if (header != null) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        sections.forEach { section ->
            item(
                key = "$byMonth ${section.start}",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "section",
            ) {
                Text(
                    text = if (byMonth) monthLabel(section.start) else dayLabel(section.start),
                    modifier = Modifier
                        .animateItem()
                        .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 8.dp)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleMediumEmphasized,
                )
            }
            items(section.items, key = MediaItem::id, contentType = { "media" }) { item ->
                MediaCell(
                    item = item,
                    selected = selected?.contains(item.id),
                    onClick = { onClick(item) },
                    onLongClick = {
                        val ids = selected.orEmpty()
                        onSelect(if (item.id in ids) ids - item.id else ids + item.id)
                    },
                    isSmall = byMonth,
                    modifier = if (byMonth) Modifier else Modifier.animateItem(),
                )
            }
        }
    }
}

/**
 * Stays at the same item when days are regrouped into months, which moves every index, and at the
 * top when new items arrive there.
 */
@Composable
private fun KeepPosition(
    sections: List<Section>,
    byMonth: Boolean,
    hasHeader: Boolean,
    state: LazyGridState,
) {
    val previous = remember { arrayOf(sections, byMonth) }
    SideEffect {
        if (previous[0] === sections) return@SideEffect
        val isRegrouped = previous[1] != byMonth
        previous[0] = sections
        previous[1] = byMonth
        // The state still describes the old items, because the new ones have not been laid out.
        if (!state.canScrollBackward) {
            state.requestScrollToItem(0)
        } else if (isRegrouped) {
            val id = state.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { it.key as? Long }
            id?.let { sections.gridIndexOf(it, hasHeader) }?.let { state.requestScrollToItem(it) }
        }
    }
}

/** The position in the grid of an item, counting the headers before it. */
fun List<Section>.gridIndexOf(id: Long, hasHeader: Boolean): Int? {
    var index = if (hasHeader) 1 else 0
    for (section in this) {
        val position = section.items.indexOfFirst { it.id == id }
        if (position >= 0) return index + 1 + position
        index += 1 + section.items.size
    }
    return null
}

/** The section that a position in the grid belongs to. */
fun List<Section>.sectionAt(gridIndex: Int, hasHeader: Boolean): Section {
    var end = if (hasHeader) 1 else 0
    return firstOrNull { section ->
        end += 1 + section.items.size
        gridIndex < end
    } ?: last()
}

/** With [isSmall] it leaves out badges and motion, as hundreds of cells can be on screen. */
@Composable
private fun MediaCell(
    item: MediaItem,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    isSmall: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val cellModifier = modifier
        .aspectRatio(1f)
        .clickable(onClick = onClick)
        .semantics {
            contentDescription = resources.getString(
                if (item.isVideo) R.string.video_description else R.string.photo_description,
                formatDateTime(context, item.takenAt),
            )
            // For accessibility services. Touch is handled by dragToSelect.
            onLongClick(resources.getString(R.string.select_items)) {
                onLongClick()
                true
            }
            if (selected != null) this.selected = selected
        }
    if (isSmall) {
        SmallCell(item, selected == true, cellModifier)
    } else {
        LargeCell(item, selected == true, cellModifier)
    }
}

@Composable
private fun SmallCell(item: MediaItem, isSelected: Boolean, modifier: Modifier) {
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    if (!isSelected) {
        ThumbnailImage(item, modifier.background(background), pixels = SMALL_THUMBNAIL_PIXELS)
        return
    }
    Box(modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
        ThumbnailImage(
            item = item,
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .clip(RoundedCornerShape(6.dp)),
            pixels = SMALL_THUMBNAIL_PIXELS,
        )
        SelectedMark(Modifier.padding(1.dp).size(14.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LargeCell(item: MediaItem, isSelected: Boolean, modifier: Modifier) {
    val motion = MaterialTheme.motionScheme
    val inset by animateDpAsState(if (isSelected) 10.dp else 0.dp, motion.fastSpatialSpec())
    val corner by animateDpAsState(if (isSelected) 20.dp else 4.dp, motion.fastSpatialSpec())
    Box(
        modifier.background(
            if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            RoundedCornerShape(4.dp),
        ),
    ) {
        ThumbnailImage(
            item = item,
            modifier = Modifier
                .sharedMedia(item.id)
                .fillMaxSize()
                // The bouncy motion can overshoot below zero.
                .padding(inset.coerceAtLeast(0.dp))
                .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        if (isSelected) SelectedMark(Modifier.padding(4.dp).size(24.dp))
        if (item.isVideo || item.isFavorite) CellBadge(item, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun SelectedMark(modifier: Modifier) {
    Icon(
        painter = painterResource(R.drawable.ic_check),
        contentDescription = null,
        modifier = modifier.background(MaterialTheme.colorScheme.surface, CircleShape),
        tint = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun CellBadge(item: MediaItem, modifier: Modifier) {
    Row(
        modifier = modifier
            .padding(4.dp)
            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.isFavorite) {
            Icon(
                painter = painterResource(R.drawable.ic_favorite),
                contentDescription = stringResource(R.string.favorites),
                modifier = Modifier.size(12.dp),
                tint = Color.White,
            )
        }
        if (item.isVideo) {
            Text(
                text = DateUtils.formatElapsedTime(item.duration / 1000),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
