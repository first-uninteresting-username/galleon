package io.github.first_uninteresting_username.galleon.ui

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.request.ImageRequest
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.edit.EditImage
import io.github.first_uninteresting_username.galleon.edit.EditVideos
import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.MediaRepository
import java.time.Instant
import java.time.ZoneId
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

// Keeps video controls clear of the floating toolbar.
private val TOOLBAR_SPACE = 96.dp

/** Shows [items] one at a time, starting with [initialId]. Closes when none are left. */
@Composable
fun ViewerScreen(
    items: List<MediaItem>,
    initialId: Long,
    inTrash: Boolean,
    repository: MediaRepository,
    onShown: (Long) -> Unit,
    onBack: () -> Unit,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var showControls by rememberSaveable { mutableStateOf(true) }
    val pagerState = rememberPagerState(
        initialPage = remember { items.indexOfFirst { it.id == initialId }.coerceAtLeast(0) },
        pageCount = { items.size },
    )
    val current = items[pagerState.currentPage.coerceAtMost(items.lastIndex)]
    LaunchedEffect(current.id) { onShown(current.id) }
    // A saved copy, until the library has found it and the pager can move there.
    var savedId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(savedId, items) {
        val page = items.indexOfFirst { it.id == savedId }
        if (page >= 0) {
            pagerState.scrollToPage(page)
            savedId = null
        }
    }
    val edit = rememberLauncherForActivityResult(EditImage()) { savedId = it }
    val editVideo = rememberLauncherForActivityResult(EditVideos()) { savedId = it }
    SystemBars(visible = showControls)

    // Photos are judged best against black, whatever the system theme.
    GalleonTheme(dark = true) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                key = { items.getOrNull(it)?.id ?: it },
                pageSpacing = 16.dp,
            ) { page ->
                val item = items.getOrNull(page) ?: return@HorizontalPager
                val isSettled = pagerState.settledPage == page
                val pageModifier = Modifier
                    .then(if (item.id == current.id) Modifier.sharedMedia(item.id) else Modifier)
                    .fillMaxSize()
                if (item.isVideo) {
                    VideoPage(
                        item = item,
                        isActive = isSettled,
                        showControls = showControls,
                        onClick = { showControls = !showControls },
                        controlsPadding = TOOLBAR_SPACE,
                        modifier = pageModifier,
                    )
                } else {
                    PhotoPage(item, isSettled, { showControls = !showControls }, pageModifier)
                }
            }
            ViewerControls(
                visible = showControls,
                item = current,
                inTrash = inTrash,
                repository = repository,
                onEdit = {
                    if (current.isVideo) editVideo.launch(listOf(current.uri)) else edit.launch(current.uri)
                },
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun PhotoPage(
    item: MediaItem,
    isSettled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val request = remember(item.id, item.modifiedAt) {
        ImageRequest.Builder(context)
            .data(item.uri)
            .memoryCacheKey("photo-${item.id}-${item.modifiedAt}")
            .placeholderMemoryCacheKey(item.thumbnailKey)
            .build()
    }
    val zoomableState = rememberZoomableState()
    if (!isSettled) {
        LaunchedEffect(Unit) { zoomableState.resetZoom(SnapSpec()) }
    }
    ZoomableAsyncImage(
        model = request,
        contentDescription = stringResource(R.string.photo_description, dateTimeLabel(item.takenAt)),
        modifier = modifier,
        state = rememberZoomableImageState(zoomableState),
        onClick = { onClick() },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ViewerControls(
    visible: Boolean,
    item: MediaItem,
    inTrash: Boolean,
    repository: MediaRepository,
    onEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val change = rememberMediaChanger(repository)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = dayLabel(
                                Instant.ofEpochMilli(item.takenAt)
                                    .atZone(ZoneId.systemDefault())
                                    .toLocalDate(),
                            ),
                            style = MaterialTheme.typography.titleMediumEmphasized,
                        )
                        Text(timeLabel(item.takenAt), style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    ActionButton(R.drawable.ic_back, R.string.back, onClick = onBack)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.5f),
                ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            HorizontalFloatingToolbar(expanded = true) {
                if (!inTrash) {
                    ActionButton(R.drawable.ic_edit, R.string.edit, onClick = onEdit)
                }
                MediaActionButtons(listOf(item), inTrash, change)
            }
        }
    }
}

/** Hides the status and navigation bars with the controls, and brings them back on leaving. */
@Composable
private fun SystemBars(visible: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) {
        WindowCompat.getInsetsController(window, window.decorView)
    }
    DisposableEffect(controller) {
        val lightStatus = controller.isAppearanceLightStatusBars
        val lightNavigation = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = lightStatus
            controller.isAppearanceLightNavigationBars = lightNavigation
        }
    }
    LaunchedEffect(controller, visible) {
        val bars = WindowInsetsCompat.Type.systemBars()
        if (visible) controller.show(bars) else controller.hide(bars)
    }
}
