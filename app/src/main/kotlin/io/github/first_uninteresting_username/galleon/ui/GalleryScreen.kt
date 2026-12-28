package io.github.first_uninteresting_username.galleon.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.edit.EditVideos
import io.github.first_uninteresting_username.galleon.media.Section
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.MediaRepository

internal val SelectionSaver = Saver<Set<Long>?, LongArray>(
    save = { it?.toLongArray() },
    restore = { it.toSet() },
)

/** A date grid with selection. Shows [empty] in place of the grid when there are no items. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GalleryScreen(
    title: String,
    sections: List<Section>,
    inTrash: Boolean,
    repository: MediaRepository,
    thumbnailSize: Int,
    onThumbnailSizeChange: (Int) -> Unit,
    returnToId: Long?,
    onOpen: (MediaItem) -> Unit,
    empty: @Composable (Modifier) -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
) {
    var selection by rememberSaveable(stateSaver = SelectionSaver) {
        mutableStateOf<Set<Long>?>(null)
    }
    // Leaves out items that have been moved or deleted since they were selected.
    val selectedItems = remember(sections, selection) {
        val ids = selection.orEmpty()
        if (ids.isEmpty()) emptyList() else sections.flatMap(Section::items).filter { it.id in ids }
    }
    val change = rememberMediaChanger(repository, onChanged = { selection = null })
    val editVideos = rememberLauncherForActivityResult(EditVideos()) { if (it != null) selection = null }
    val gridState = rememberLazyGridState()
    ReturnToItem(returnToId, sections, header != null, gridState)

    // Deselecting the last item ends selecting.
    fun select(ids: Set<Long>) {
        selection = ids.ifEmpty { null }
    }

    BackHandler(enabled = selection != null) { selection = null }

    Scaffold(
        topBar = {
            if (selection != null) {
                TopAppBar(
                    title = {
                        Text(
                            if (selection.isNullOrEmpty()) {
                                stringResource(R.string.select_items)
                            } else {
                                pluralStringResource(
                                    R.plurals.selected_count,
                                    selectedItems.size,
                                    selectedItems.size,
                                )
                            },
                        )
                    },
                    navigationIcon = {
                        ActionButton(R.drawable.ic_close, R.string.cancel_selection) {
                            selection = null
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (onBack != null) {
                            ActionButton(R.drawable.ic_back, R.string.back, onClick = onBack)
                        }
                    },
                    actions = {
                        if (onOpenSettings != null) {
                            ActionButton(
                                R.drawable.ic_settings,
                                R.string.settings,
                                onClick = onOpenSettings,
                            )
                        }
                        if (sections.isNotEmpty()) {
                            GridMenu(
                                thumbnailSize = thumbnailSize,
                                onThumbnailSizeChange = onThumbnailSizeChange,
                                onSelect = { selection = emptySet() },
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize()) {
            if (sections.isEmpty()) {
                empty(Modifier.padding(padding))
            } else {
                MediaGrid(
                    sections = sections,
                    selected = selection,
                    onClick = { item ->
                        val ids = selection
                        when {
                            ids == null -> onOpen(item)
                            item.id in ids -> select(ids - item.id)
                            else -> select(ids + item.id)
                        }
                    },
                    onSelect = ::select,
                    thumbnailSize = thumbnailSize,
                    onThumbnailSizeChange = onThumbnailSizeChange,
                    state = gridState,
                    contentPadding = PaddingValues(
                        // A camera cutout or the navigation buttons, when turned sideways.
                        start = padding.calculateStartPadding(direction),
                        end = padding.calculateEndPadding(direction),
                        top = padding.calculateTopPadding(),
                        // Room to scroll the last row out from under the toolbar.
                        bottom = padding.calculateBottomPadding() + 96.dp,
                    ),
                    header = header,
                )
                FastScroller(
                    state = gridState,
                    label = { index ->
                        monthLabel(sections.sectionAt(index, header != null).start, withYear = true)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            top = padding.calculateTopPadding() + 8.dp,
                            end = padding.calculateEndPadding(direction),
                            bottom = padding.calculateBottomPadding() + 8.dp,
                        ),
                )
            }
            AnimatedVisibility(
                visible = !selection.isNullOrEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = padding.calculateBottomPadding() + 16.dp),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                HorizontalFloatingToolbar(expanded = true) {
                    if (!inTrash && selectedItems.isNotEmpty() && selectedItems.all(MediaItem::isVideo)) {
                        ActionButton(
                            R.drawable.ic_edit,
                            if (selectedItems.size > 1) R.string.join_videos else R.string.edit,
                            enabled = selectedItems.size <= EditVideos.MAX,
                        ) {
                            // In the order in which they were recorded.
                            editVideos.launch(selectedItems.sortedBy(MediaItem::takenAt).map(MediaItem::uri))
                        }
                    }
                    MediaActionButtons(selectedItems, inTrash, change)
                }
            }
        }
    }
}

/** After swiping in the viewer, scrolls to the item it closed on unless it is in view. */
@Composable
private fun ReturnToItem(id: Long?, sections: List<Section>, hasHeader: Boolean, state: LazyGridState) {
    LaunchedEffect(Unit) {
        if (id == null || state.layoutInfo.visibleItemsInfo.any { it.key == id }) return@LaunchedEffect
        sections.gridIndexOf(id, hasHeader)?.let { state.scrollToItem(it) }
    }
}

@Composable
private fun GridMenu(
    thumbnailSize: Int,
    onThumbnailSizeChange: (Int) -> Unit,
    onSelect: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_more, R.string.more_options) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.select_items)) },
                onClick = {
                    open = false
                    onSelect()
                },
            )
            // The menu stays open so that the size can be changed more than once.
            DropdownMenuItem(
                text = { Text(stringResource(R.string.larger_thumbnails)) },
                onClick = { onThumbnailSizeChange(thumbnailSize + 1) },
                enabled = thumbnailSize < thumbnailWidths.lastIndex,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.smaller_thumbnails)) },
                onClick = { onThumbnailSizeChange(thumbnailSize - 1) },
                enabled = thumbnailSize > 0,
            )
        }
    }
}
