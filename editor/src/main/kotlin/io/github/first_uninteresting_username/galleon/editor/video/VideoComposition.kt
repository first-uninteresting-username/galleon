@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package io.github.first_uninteresting_username.galleon.editor.video

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import kotlin.math.min

/**
 * What Media3 needs to play or save a video. Both use the same description, so that the preview
 * shows what will be saved.
 */
internal fun VideoDocument.toComposition(
    /** Null to use the picture of a single clip unchanged. */
    frame: PixelSize?,
    keepsHdr: Boolean,
    hasPicture: Boolean = true,
): Composition {
    val hasSound = clips.any { !it.isSilent }
    val main = when {
        !hasPicture -> if (hasSound) soundSequence() else null
        hasSound -> EditedMediaItemSequence.withAudioAndVideoFrom(clips.indices.map { editedClip(it, frame) })
        else -> EditedMediaItemSequence.withVideoFrom(clips.indices.map { editedClip(it, frame) })
    }
    val sequences = listOfNotNull(main, music?.let { musicSequence(it) })
    return Composition.Builder(sequences)
        .setEffects(
            Effects(emptyList(), if (marks.isEmpty() || !hasPicture) emptyList() else listOf(MarksEffect(marks))),
        )
        .setHdrMode(
            // Converting would encode standard videos again for nothing.
            if (keepsHdr || clips.none { it.source.isHdr }) {
                Composition.HDR_MODE_KEEP_HDR
            } else {
                Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
            },
        )
        .build()
}

private fun VideoDocument.soundSequence(): EditedMediaItemSequence {
    val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
    clips.forEachIndexed { index, clip ->
        if (clip.isSilent) {
            sequence.addGap(clip.length * 1000)
        } else {
            sequence.addItem(editedClip(index, frame = null, hasPicture = false))
        }
    }
    return sequence.build()
}

private val Clip.isSilent get() = !source.hasSound || volume == 0f

private fun VideoDocument.editedClip(index: Int, frame: PixelSize?, hasPicture: Boolean = true): EditedMediaItem {
    val clip = clips[index]
    val item = MediaItem.Builder().setUri(clip.source.uri)
    if (clip.start > 0 || clip.end < clip.source.duration) {
        item.setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.start)
                // An end at the end of the file could cut off its last frame.
                .setEndPositionMs(if (clip.end < clip.source.duration) clip.end else C.TIME_END_OF_SOURCE)
                .build(),
        )
    }
    val video = if (frame == null || !hasPicture) {
        emptyList<Effect>()
    } else {
        listOf(ClipEffect(clip.picture, frame, fadesOf(index)))
    }
    val volume = volumeOf(index)
    val sound = if (volume.isAlwaysFull) emptyList<AudioProcessor>() else listOf(GainProcessor(volume))
    return EditedMediaItem.Builder(item.build())
        .setDurationUs(clip.source.duration * 1000)
        .setRemoveAudio(clip.isSilent)
        .setRemoveVideo(!hasPicture)
        .setEffects(Effects(sound, video))
        .apply { if (clip.speed != 1f) setSpeed(SpeedParameters(ConstantSpeed(clip.speed), true)) }
        .build()
}

private class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long) = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
}

/** The fades at both ends of a clip, in microseconds of the finished video. */
internal fun VideoDocument.fadesOf(index: Int): List<ColorFade> {
    val start = cuts[index] * 1000
    val end = cuts[index + 1] * 1000
    // Fades never meet, however short the clip is.
    val longest = (end - start) / 2
    val before = clips[index].fade
    val after = if (index == clips.lastIndex) ending else clips[index + 1].fade
    return listOfNotNull(
        before?.let { ColorFade(it.color, start, start + min(it.length * 500, longest), isIn = true) },
        after?.let { ColorFade(it.color, end - min(it.length * 500, longest), end, isIn = false) },
    )
}

/** How loud something is at each moment. [offset] is when it starts in the finished video. */
internal class Volume(
    private val level: Float,
    private val fades: List<ColorFade>,
    private val offset: Long,
) : GainProcessor.GainProvider {
    val isAlwaysFull get() = level == 1f && fades.isEmpty()

    override fun getGainFactorAtSamplePosition(samplePosition: Long, sampleRate: Int): Float {
        val time = offset + samplePosition * 1_000_000 / sampleRate
        return fades.fold(level) { gain, fade -> gain * (1 - fade.amountAt(time)) }
    }

    override fun isUnityUntil(samplePosition: Long, sampleRate: Int) = when {
        isAlwaysFull -> C.TIME_END_OF_SOURCE
        getGainFactorAtSamplePosition(samplePosition, sampleRate) == 1f -> samplePosition + 1
        else -> C.TIME_UNSET
    }
}

private fun VideoDocument.volumeOf(index: Int) =
    Volume(clips[index].volume, fadesOf(index), cuts[index] * 1000)

private const val MUSIC_FADE = 2000L

/** Repeats the music by listing it as often as needed, because the last time it is cut short. */
private fun VideoDocument.musicSequence(music: Music): EditedMediaItemSequence {
    val total = length
    val fade = min(MUSIC_FADE, total / 2) * 1000
    val fades = listOfNotNull(
        if (music.fadesIn) ColorFade(FadeColor.Black, 0, fade, isIn = true) else null,
        if (music.fadesOut) ColorFade(FadeColor.Black, total * 1000 - fade, total * 1000, isIn = false) else null,
    )
    val items = mutableListOf<EditedMediaItem>()
    var time = 0L
    while (time < total) {
        val start = if (time == 0L) music.start else 0
        val part = min(music.duration - start, total - time)
        val volume = Volume(music.volume, fades, time * 1000)
        items += EditedMediaItem.Builder(
            MediaItem.Builder()
                .setUri(music.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(start + part)
                        .build(),
                )
                .build(),
        )
            .setDurationUs(music.duration * 1000)
            .setRemoveVideo(true)
            .setEffects(Effects(if (volume.isAlwaysFull) emptyList() else listOf(GainProcessor(volume)), emptyList()))
            .build()
        time += part
    }
    return EditedMediaItemSequence.withAudioFrom(items)
}
