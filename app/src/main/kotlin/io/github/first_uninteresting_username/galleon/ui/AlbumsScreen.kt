package io.github.first_uninteresting_username.galleon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.Album
import io.github.first_uninteresting_username.galleon.navigation.MediaSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumsScreen(
    albums: List<Album>,
    onOpen: (MediaSource) -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenSettings: () -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.albums)) },
                actions = {
                    ActionButton(R.drawable.ic_settings, R.string.settings, onClick = onOpenSettings)
                },
            )
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction) + 16.dp,
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction) + 16.dp,
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (header != null) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
            }
            item(key = "collections", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CollectionButton(R.drawable.ic_favorite, R.string.favorites, Modifier.weight(1f)) {
                            onOpen(MediaSource.Favorites)
                        }
                        CollectionButton(R.drawable.ic_trash, R.string.trash, Modifier.weight(1f)) {
                            onOpen(MediaSource.Trash)
                        }
                    }
                    CollectionButton(
                        icon = R.drawable.ic_similar,
                        label = R.string.similar_photos,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onOpenSimilar,
                    )
                }
            }
            items(albums, key = Album::id) { album ->
                AlbumCard(album, Modifier.animateItem()) { onOpen(MediaSource.Album(album.id)) }
            }
        }
    }
}

@Composable
private fun CollectionButton(icon: Int, label: Int, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(16.dp)) {
        Icon(painterResource(icon), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun AlbumCard(album: Album, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
    ) {
        ThumbnailImage(
            item = album.items.first(),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MaterialTheme.shapes.large),
        )
        Text(
            text = album.name ?: stringResource(R.string.unnamed_album),
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = pluralStringResource(R.plurals.item_count, album.items.size, album.items.size),
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
