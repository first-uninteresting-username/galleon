package io.github.first_uninteresting_username.galleon.ui

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.MediaRepository
import io.github.first_uninteresting_username.galleon.media.SimilarState

/** Groups of photos that look nearly the same, to keep the best and trash the others. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SimilarScreen(
    state: SimilarState,
    repository: MediaRepository,
    onOpen: (group: List<MediaItem>, item: MediaItem) -> Unit,
    onBack: () -> Unit,
) {
    val groups = (state as? SimilarState.Found)?.groups.orEmpty()
    val items = remember(groups) { groups.flatten() }
    var selection by rememberSaveable(stateSaver = SelectionSaver) {
        mutableStateOf<Set<Long>?>(null)
    }
    val selectedItems = remember(items, selection) {
        val ids = selection.orEmpty()
        items.filter { it.id in ids }
    }
    val change = rememberMediaChanger(repository, onChanged = { selection = null })
    val gridState = rememberLazyGridState()

    fun select(ids: Set<Long>) {
        selection = ids.ifEmpty { null }
    }

    BackHandler(enabled = selection != null) { selection = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selectedItems.isEmpty()) {
                        Text(stringResource(R.string.similar_photos))
                    } else {
                        SelectionSummary(selectedItems)
                    }
                },
                navigationIcon = {
                    if (selection != null) {
                        ActionButton(R.drawable.ic_close, R.string.cancel_selection) {
                            selection = null
                        }
                    } else {
                        ActionButton(R.drawable.ic_back, R.string.back, onClick = onBack)
                    }
                },
            )
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize()) {
            when {
                state is SimilarState.Scanning -> ScanProgress(state, Modifier.padding(padding))
                groups.isEmpty() -> FullScreenMessage(
                    title = stringResource(R.string.similar_none_title),
                    modifier = Modifier.padding(padding),
                    message = stringResource(R.string.similar_none_message),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .dragToSelect(items, selection.orEmpty(), ::select, gridState),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = padding.calculateStartPadding(direction),
                        end = padding.calculateEndPadding(direction),
                        top = padding.calculateTopPadding(),
                        // Room to scroll the last row out from under the toolbar.
                        bottom = padding.calculateBottomPadding() + 96.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                        Hint(onSelectAll = { select(groups.flatMapTo(HashSet(), ::spares)) })
                    }
                    groups.forEach { group ->
                        // The best photo can change, but the lowest ID only when it is trashed.
                        item(
                            key = "group ${group.minOf(MediaItem::id)}",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "group",
                        ) {
                            GroupHeader(group, Modifier.animateItem()) {
                                select(selection.orEmpty() - group.ids() + spares(group))
                            }
                        }
                        items(group, key = MediaItem::id, contentType = { "media" }) { item ->
                            Box(Modifier.animateItem()) {
                                MediaCell(
                                    item = item,
                                    selected = selection?.contains(item.id),
                                    onClick = {
                                        val ids = selection
                                        when {
                                            ids == null -> onOpen(group, item)
                                            item.id in ids -> select(ids - item.id)
                                            else -> select(ids + item.id)
                                        }
                                    },
                                    onLongClick = {
                                        val ids = selection.orEmpty()
                                        select(if (item.id in ids) ids - item.id else ids + item.id)
                                    },
                                    isSmall = false,
                                )
                                if (item === group.first()) BestBadge(Modifier.align(Alignment.TopEnd))
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = selectedItems.isNotEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = padding.calculateBottomPadding() + 16.dp),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                HorizontalFloatingToolbar(expanded = true) {
                    MediaActionButtons(selectedItems, inTrash = false, change)
                }
            }
        }
    }
}

private fun List<MediaItem>.ids() = mapTo(HashSet(), MediaItem::id)

/** What a group can do without: everything but the best and other favorites. */
private fun spares(group: List<MediaItem>): Set<Long> =
    group.drop(1).filterNot(MediaItem::isFavorite).ids()

@Composable
private fun SelectionSummary(items: List<MediaItem>) {
    val size = Formatter.formatShortFileSize(LocalContext.current, items.sumOf(MediaItem::bytes))
    Column {
        Text(pluralStringResource(R.plurals.selected_count, items.size, items.size))
        Text(size, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScanProgress(state: SimilarState.Scanning, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.similar_scanning), style = MaterialTheme.typography.titleMedium)
        if (state.total > 0) {
            LinearWavyProgressIndicator(progress = { state.done.toFloat() / state.total })
            Text(
                text = stringResource(R.string.similar_progress, state.done, state.total),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Hint(onSelectAll: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            text = stringResource(R.string.similar_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onSelectAll, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.select_others_everywhere))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupHeader(group: List<MediaItem>, modifier: Modifier, onSelectOthers: () -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { heading() },
        ) {
            Text(
                text = pluralStringResource(R.plurals.item_count, group.size, group.size),
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            Text(
                text = dateTimeLabel(group.first().takenAt),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = onSelectOthers) { Text(stringResource(R.string.select_others)) }
    }
}

@Composable
private fun BestBadge(modifier: Modifier) {
    Text(
        text = stringResource(R.string.best_photo),
        modifier = modifier
            .padding(6.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.onPrimary,
        style = MaterialTheme.typography.labelSmall,
    )
}
