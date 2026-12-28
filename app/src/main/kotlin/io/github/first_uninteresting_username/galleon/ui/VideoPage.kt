package io.github.first_uninteresting_username.galleon.ui

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.media3.ui.compose.material3.indicator.DurationText
import androidx.media3.ui.compose.material3.indicator.PositionText
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickCount
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.media.MediaItem

/** Holds a player only while [isActive], because phones can decode few videos at once. */
@OptIn(UnstableApi::class)
@Composable
fun VideoPage(
    item: MediaItem,
    isActive: Boolean,
    showControls: Boolean,
    onClick: () -> Unit,
    controlsPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.video_description, dateTimeLabel(item.takenAt))
    val toggleLabel = stringResource(R.string.toggle_controls)
    val player = if (isActive) rememberPlayer(item) else null
    Box(
        modifier = modifier
            .clickable(interactionSource = null, indication = null, onClickLabel = toggleLabel, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (player == null) {
            ThumbnailImage(item, Modifier.fillMaxSize(), ContentScale.Fit)
        } else {
            ContentFrame(
                player = player,
                // Unlike a SurfaceView, this moves together with the pager.
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                shutter = { ThumbnailImage(item, Modifier.fillMaxSize(), ContentScale.Fit) },
            )
            AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut()) {
                VideoControls(player, controlsPadding)
            }
        }
    }
}

@OptIn(UnstableApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoControls(player: Player, bottomPadding: Dp) {
    val playButton = rememberPlayPauseButtonState(player)
    Box(Modifier.fillMaxSize()) {
        // Round while paused, and square while playing.
        val corner by animateIntAsState(
            if (playButton.showPlay) 50 else 30,
            MaterialTheme.motionScheme.fastSpatialSpec(),
        )
        FilledIconButton(
            onClick = playButton::onClick,
            shapes = IconButtonDefaults.shapes(
                shape = RoundedCornerShape(corner.coerceIn(0, 50)),
                pressedShape = MaterialTheme.shapes.large,
            ),
            modifier = Modifier
                .align(Alignment.Center)
                .size(IconButtonDefaults.largeContainerSize()),
            enabled = playButton.isEnabled,
        ) {
            Icon(
                painterResource(if (playButton.showPlay) R.drawable.ic_play else R.drawable.ic_pause),
                stringResource(if (playButton.showPlay) R.string.play else R.string.pause),
                Modifier.size(IconButtonDefaults.largeIconSize),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                )
                .padding(start = 24.dp, end = 24.dp, bottom = bottomPadding),
        ) {
            SeekBar(player, isPlaying = !playButton.showPlay)
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelLargeEmphasized) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    PositionText(player, color = Color.White)
                    DurationText(player, color = Color.White)
                }
            }
        }
    }
}

/** A slider whose played part is a wave that moves during playback and lies flat otherwise. */
@OptIn(UnstableApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeekBar(player: Player, isPlaying: Boolean) {
    var widthPx by remember { mutableIntStateOf(0) }
    val progress = rememberProgressStateWithTickCount(player, widthPx)
    // Where the finger is while seeking.
    var target by remember { mutableStateOf<Float?>(null) }
    val label = stringResource(R.string.seek)
    val stroke = with(LocalDensity.current) { Stroke(6.dp.toPx(), cap = StrokeCap.Round) }
    val isWaving = isPlaying && target == null

    val slider = remember { SliderState() }
    slider.value = target ?: progress.currentPositionProgress

    Slider(
        state = slider,
        onValueChange = { target = it },
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width }
            .semantics { contentDescription = label },
        enabled = progress.changingProgressEnabled,
        onValueChangeFinished = {
            target?.let(progress::updateCurrentPositionProgress)
            target = null
        },
        track = { state ->
            LinearWavyProgressIndicator(
                progress = { state.value },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    // The slider already reports its value.
                    .clearAndSetSemantics {},
                stroke = stroke,
                trackStroke = stroke,
                // Leaves room for the thumb.
                gapSize = 8.dp,
                amplitude = { if (isWaving) 1f else 0f },
            )
        },
    )
}

/** A player that pauses when the app leaves the screen and keeps its position on rotation. */
@OptIn(UnstableApi::class)
@Composable
private fun rememberPlayer(item: MediaItem): Player {
    val context = LocalContext.current
    var position by rememberSaveable(item.id) { mutableStateOf(0L) }
    val player = remember(item.id, item.modifiedAt) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri), position)
                prepare()
            }
    }
    LifecycleStartEffect(player) {
        onStopOrDispose {
            position = player.currentPosition
            player.pause()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}
