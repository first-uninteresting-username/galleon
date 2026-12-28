@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer

/** Plays an edited video. Media3's player for this is still experimental, so nothing else uses it. */
internal class VideoPreview(
    context: Context,
    private val onPlayingChange: (Boolean) -> Unit,
    private val onError: () -> Unit,
) {
    private val player = CompositionPlayer.Builder(context)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build()

    /** A position to go to once the last one is shown. Seeking takes longer than a finger moves. */
    private var nextSeek: Long? = null
    private var isSeeking = false

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        isSeeking = false
                        nextSeek?.let(::seek)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) = onPlayingChange(isPlaying)

                override fun onPlayerError(error: PlaybackException) {
                    Log.w("Galleon", "Preview failed", error)
                    isSeeking = false
                    onError()
                }
            },
        )
    }

    val position get() = nextSeek ?: player.currentPosition
    val hasEnded get() = player.playbackState == Player.STATE_ENDED

    fun attach(view: SurfaceView) = player.setVideoSurfaceView(view)

    fun show(document: VideoDocument, position: Long) {
        nextSeek = null
        isSeeking = false
        player.setComposition(
            document.toComposition(document.frameSize(PREVIEW_SIDE), keepsHdr = document.isHdr),
            position,
        )
        player.prepare()
    }

    fun seek(position: Long) {
        if (isSeeking) {
            nextSeek = position
            return
        }
        nextSeek = null
        isSeeking = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED
        player.seekTo(position)
    }

    fun play() = player.play()

    fun pause() = player.pause()

    fun release() = player.release()

    private companion object {
        const val PREVIEW_SIDE = 720
    }
}
