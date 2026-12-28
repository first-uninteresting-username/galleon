package io.github.first_uninteresting_username.galleon.ui

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import io.github.first_uninteresting_username.galleon.GalleryViewModel
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.Library
import io.github.first_uninteresting_username.galleon.media.MediaAccess
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.groupByDay
import io.github.first_uninteresting_username.galleon.media.groupByMonth
import io.github.first_uninteresting_username.galleon.navigation.Albums
import io.github.first_uninteresting_username.galleon.navigation.Collection
import io.github.first_uninteresting_username.galleon.navigation.MediaSource
import io.github.first_uninteresting_username.galleon.navigation.Photos
import io.github.first_uninteresting_username.galleon.navigation.Settings
import io.github.first_uninteresting_username.galleon.navigation.Similar
import io.github.first_uninteresting_username.galleon.navigation.Viewer
import io.github.first_uninteresting_username.galleon.navigation.rememberNavigator

private data class TopLevelItem(
    val destination: NavKey,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
)

private val topLevelItems = listOf(
    TopLevelItem(Photos, R.string.photos, R.drawable.ic_photos),
    TopLevelItem(Albums, R.string.albums, R.drawable.ic_albums),
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun GalleonApp(viewModel: GalleryViewModel = viewModel()) {
    val navigator = rememberNavigator(
        start = Photos,
        topLevels = topLevelItems.map(TopLevelItem::destination),
    )
    val library by viewModel.library.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val thumbnailSize by viewModel.thumbnailSize.collectAsStateWithLifecycle()
    val requestAccess = rememberAccessRequest(viewModel)
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    val isViewing = navigator.destinations.last() is Viewer
    val suiteState = rememberNavigationSuiteScaffoldState(
        if (isViewing) NavigationSuiteScaffoldValue.Hidden else NavigationSuiteScaffoldValue.Visible,
    )
    LaunchedEffect(isViewing) { if (isViewing) suiteState.hide() else suiteState.show() }

    val accessBanner: (@Composable () -> Unit)? = when (access) {
        MediaAccess.None -> {
            {
                AccessBanner(
                    message = stringResource(R.string.no_access_title),
                    action = stringResource(R.string.allow_access),
                    onAction = requestAccess,
                )
            }
        }
        MediaAccess.Partial -> {
            {
                AccessBanner(
                    message = stringResource(R.string.partial_access_message),
                    action = stringResource(R.string.change_access),
                    onAction = requestAccess,
                )
            }
        }
        MediaAccess.Full -> null
    }

    NavigationSuiteScaffold(
        state = suiteState,
        navigationItems = {
            topLevelItems.forEach { item ->
                NavigationSuiteItem(
                    selected = navigator.topLevel == item.destination,
                    onClick = { navigator.selectTopLevel(item.destination) },
                    icon = { Icon(painterResource(item.icon), contentDescription = null) },
                    label = { Text(stringResource(item.label)) },
                )
            }
        },
    ) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                NavDisplay(
                    entries = navigator.entries(
                        entryProvider {
                            entry<Photos> {
                                // Blank for the moment that the first query takes.
                                val loaded = library ?: return@entry
                                GalleryScreen(
                                    title = stringResource(R.string.photos),
                                    sections = if (groupsByMonth(thumbnailSize)) loaded.months else loaded.days,
                                    inTrash = false,
                                    repository = viewModel.repository,
                                    thumbnailSize = thumbnailSize,
                                    onThumbnailSizeChange = viewModel::setThumbnailSize,
                                    returnToId = viewModel.lastViewedId,
                                    onOpen = { navigator.open(Viewer(MediaSource.All, it.id)) },
                                    empty = { EmptyLibrary(access, requestAccess, it) },
                                    onOpenSettings = { navigator.open(Settings) },
                                    header = accessBanner,
                                )
                            }
                            entry<Albums> {
                                AlbumsScreen(
                                    albums = library?.albums.orEmpty(),
                                    onOpen = {
                                        viewModel.lastViewedId = null
                                        navigator.open(Collection(it))
                                    },
                                    onOpenSimilar = { navigator.open(Similar) },
                                    onOpenSettings = { navigator.open(Settings) },
                                    header = accessBanner,
                                )
                            }
                            entry<Similar> {
                                val similar by viewModel.similar.collectAsStateWithLifecycle()
                                SimilarScreen(
                                    state = similar,
                                    repository = viewModel.repository,
                                    onOpen = { group, item ->
                                        val source = MediaSource.Group(group.map(MediaItem::id))
                                        navigator.open(Viewer(source, item.id))
                                    },
                                    onBack = navigator::back,
                                )
                            }
                            entry<Collection> { (source) ->
                                val loaded = library ?: return@entry
                                val items = loaded.itemsIn(source)
                                val days = remember(items) { groupByDay(items) }
                                val months = remember(days) { groupByMonth(days) }
                                GalleryScreen(
                                    title = titleOf(source, loaded),
                                    sections = if (groupsByMonth(thumbnailSize)) months else days,
                                    inTrash = source == MediaSource.Trash,
                                    repository = viewModel.repository,
                                    thumbnailSize = thumbnailSize,
                                    onThumbnailSizeChange = viewModel::setThumbnailSize,
                                    returnToId = viewModel.lastViewedId,
                                    onOpen = { navigator.open(Viewer(source, it.id)) },
                                    empty = {
                                        FullScreenMessage(stringResource(R.string.empty_collection), it)
                                    },
                                    onBack = navigator::back,
                                    header = if (source == MediaSource.Trash) {
                                        { TrashHint() }
                                    } else {
                                        null
                                    },
                                )
                            }
                            entry<Viewer>(
                                metadata = NavDisplay.transitionSpec { fadeIn() togetherWith fadeOut() } +
                                    NavDisplay.popTransitionSpec { fadeIn() togetherWith fadeOut() } +
                                    NavDisplay.predictivePopTransitionSpec {
                                        fadeIn() togetherWith fadeOut()
                                    },
                            ) { (source, itemId) ->
                                val loaded = library ?: return@entry
                                ViewerScreen(
                                    items = loaded.itemsIn(source),
                                    initialId = itemId,
                                    inTrash = source == MediaSource.Trash,
                                    repository = viewModel.repository,
                                    onShown = { viewModel.lastViewedId = it },
                                    onBack = navigator::back,
                                )
                            }
                            entry<Settings> { SettingsScreen(onBack = navigator::back) }
                        },
                    ),
                    sharedTransitionScope = this,
                    onBack = navigator::back,
                )
            }
        }
    }
}

private fun Library.itemsIn(source: MediaSource): List<MediaItem> = when (source) {
    MediaSource.All -> items
    MediaSource.Favorites -> favorites
    MediaSource.Trash -> trash
    is MediaSource.Album -> albums.find { it.id == source.id }?.items.orEmpty()
    is MediaSource.Group -> {
        val byId = items.associateBy(MediaItem::id)
        source.ids.mapNotNull(byId::get)
    }
}

@Composable
private fun titleOf(source: MediaSource, library: Library): String = when (source) {
    MediaSource.All -> stringResource(R.string.photos)
    MediaSource.Favorites -> stringResource(R.string.favorites)
    MediaSource.Trash -> stringResource(R.string.trash)
    is MediaSource.Group -> stringResource(R.string.similar_photos)
    is MediaSource.Album ->
        library.albums.find { it.id == source.id }?.name ?: stringResource(R.string.unnamed_album)
}

/** Asks for access. Once Android no longer shows its dialog, opens the app settings instead. */
@Composable
private fun rememberAccessRequest(viewModel: GalleryViewModel): () -> Unit {
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        viewModel.refresh()
        val refused = MediaAccess.permissions.none { permission ->
            activity == null || activity.shouldShowRequestPermissionRationale(permission)
        }
        if (activity != null && viewModel.access.value == MediaAccess.None && refused) {
            openAppSettings(activity)
        }
    }
    return { launcher.launch(MediaAccess.permissions) }
}

@Composable
private fun EmptyLibrary(access: MediaAccess, requestAccess: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    when (access) {
        MediaAccess.None -> FullScreenMessage(
            title = stringResource(R.string.no_access_title),
            modifier = modifier,
            message = stringResource(R.string.no_access_message),
            action = stringResource(R.string.allow_access),
            onAction = requestAccess,
        )
        MediaAccess.Partial -> FullScreenMessage(
            title = stringResource(R.string.empty_library_title),
            modifier = modifier,
            message = stringResource(R.string.partial_access_message),
            action = stringResource(R.string.change_access),
            onAction = requestAccess,
        )
        MediaAccess.Full -> FullScreenMessage(
            title = stringResource(R.string.empty_library_title),
            modifier = modifier,
            message = stringResource(R.string.empty_library_message),
            action = stringResource(R.string.open_app_settings),
            onAction = { openAppSettings(context) },
        )
    }
}

@Composable
private fun TrashHint() {
    Text(
        text = stringResource(R.string.trash_hint),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}
