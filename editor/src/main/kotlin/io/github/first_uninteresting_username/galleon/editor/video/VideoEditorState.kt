package io.github.first_uninteresting_username.galleon.editor.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.view.SurfaceView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.EditHistory
import io.github.first_uninteresting_username.galleon.editor.EditorMode
import io.github.first_uninteresting_username.galleon.editor.EditorState
import io.github.first_uninteresting_username.galleon.editor.Preview
import io.github.first_uninteresting_username.galleon.editor.applyEdit
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** The groups of tools. */
internal enum class VideoMode { Cut, Picture, Speed, Sound, Fades, Markup }

/** The photo tools, open for one frame of the video. */
internal class FrameSession(val editor: EditorState, val modes: List<EditorMode>, val isMarkup: Boolean, val time: Long)

/**
 * One video being edited. Tools change the clip at the current [position], so nothing has to be
 * selected first. Reports every finished step to [onHistoryChange].
 */
@Stable
class VideoEditorState(
    private val context: Context,
    history: VideoHistory,
    private val scope: CoroutineScope,
    private val onHistoryChange: (VideoHistory) -> Unit,
) {
    private val files = VideoFiles(context)

    var history by mutableStateOf(history)
        private set

    /** What the timeline shows while a clip's end is dragged. */
    internal var draft by mutableStateOf<VideoDocument?>(null)
        private set
    val document get() = draft ?: history.current

    /** The time that is shown, in milliseconds. */
    internal var position by mutableLongStateOf(0)
        private set
    internal val currentClip get() = document.clipAt(position)

    internal var mode by mutableStateOf(VideoMode.Cut)
    internal var isPlaying by mutableStateOf(false)
        private set
    internal var hasPreviewFailed by mutableStateOf(false)
        private set
    internal var isFrameMissing by mutableStateOf(false)
        private set
    internal var session by mutableStateOf<FrameSession?>(null)
        private set
    internal var isLoadingFrame by mutableStateOf(false)
        private set
    internal var selectedMark by mutableStateOf<TimedMark?>(null)

    // Playing.

    private var preview: VideoPreview? = null
    private var view: SurfaceView? = null

    internal fun attach(view: SurfaceView) {
        this.view = view
        preview?.attach(view)
    }

    /** Phones can decode few videos at once, so the player only exists while it can be seen. */
    internal fun start() {
        if (preview != null) return
        preview = VideoPreview(
            context,
            onPlayingChange = { isPlaying = it },
            onError = { hasPreviewFailed = true },
        ).also { new ->
            view?.let(new::attach)
            new.show(history.current, position)
        }
    }

    internal fun stop() {
        preview?.release()
        preview = null
        isPlaying = false
    }

    /** Call for each frame while playing. */
    internal fun followPlayer() {
        val preview = preview ?: return
        position = preview.position.coerceIn(0, lastTime)
    }

    /** The last moment at which there is something to see. */
    private val lastTime get() = (document.length - 1).coerceAtLeast(0)

    internal fun togglePlaying() {
        val preview = preview ?: return
        if (isPlaying) {
            preview.pause()
            return
        }
        if (preview.hasEnded || position >= lastTime - FRAME) seek(0)
        preview.play()
    }

    internal fun pause() = preview?.pause()

    internal fun seek(time: Long) {
        isFrameMissing = false
        position = time.coerceIn(0, lastTime)
        preview?.seek(position)
    }

    internal fun step(frames: Int) {
        pause()
        val clip = document.clips[currentClip]
        seek(position + (frames * 1000 / clip.source.frameRate / clip.speed).toLong().let { if (it == 0L) frames.toLong() else it })
    }

    internal fun goToCut(direction: Int) {
        pause()
        val cuts = document.cuts
        seek(
            if (direction > 0) {
                cuts.firstOrNull { it > position } ?: lastTime
            } else {
                cuts.lastOrNull { it < position } ?: 0
            },
        )
    }

    // Changing.

    fun undo() = goTo(history.undo())

    fun redo() = goTo(history.redo())

    private fun goTo(history: VideoHistory) {
        this.history = history
        onHistoryChange(history)
        draft = null
        selectedMark = selectedMark?.takeIf { it in history.current.marks }
        hasPreviewFailed = false
        position = position.coerceIn(0, lastTime)
        preview?.show(history.current, position)
    }

    /** Makes [document] the next step and goes to [time], or stays where it is. */
    internal fun change(document: VideoDocument, time: Long = position) {
        draft = null
        position = time
        if (document != history.current) goTo(history.add(document)) else seek(time)
    }

    internal fun changeClip(change: (Clip) -> Clip) {
        val current = currentClip
        change(document.changeClips { i, clip -> if (i == current) change(clip) else clip })
    }

    internal val canSplit get() = document.split(position) != null

    internal fun split() = document.split(position)?.let { change(it) }

    internal fun delete() {
        val index = currentClip
        val start = document.cuts[index]
        document.delete(index)?.let { change(it, start) }
    }

    internal fun startHere() {
        val index = currentClip
        val start = document.sourceTime(index, position)
        change(document.trim(index, start, document.clips[index].end), document.cuts[index])
    }

    internal fun endHere() {
        val index = currentClip
        // The frame that is shown is the last one kept.
        val clip = document.clips[index]
        val end = document.sourceTime(index, position) + (1000 / clip.source.frameRate).toLong() + 1
        val trimmed = document.trim(index, clip.start, end)
        change(trimmed, trimmed.cuts[index + 1] - 1)
    }

    internal fun move(distance: Int) {
        val index = currentClip
        val offset = position - document.cuts[index]
        val moved = document.move(index, index + distance)
        change(moved, moved.cuts[index + distance] + offset)
    }

    fun add(sources: List<VideoSource>) {
        val index = currentClip
        val longer = document.add(sources, index)
        change(longer, longer.cuts[index + 1])
    }

    internal fun changeSpeed(speed: Float) {
        val index = currentClip
        val time = document.sourceTime(index, position) - document.clips[index].start
        val changed = document.withSpeed(index, speed)
        change(changed, changed.cuts[index] + (time / speed).toLong())
    }

    internal fun useColorsEverywhere() {
        val current = document.clips[currentClip]
        change(document.changeClips { _, clip -> clip.copy(adjustments = current.adjustments, filter = current.filter) })
    }

    fun setMusic(music: Music?) = change(document.copy(music = music))

    // Dragging an end of the current clip.

    private var dragStart: VideoDocument? = null
    private var dragPosition = 0L

    internal fun startTrimming() {
        pause()
        dragStart = document
        dragPosition = position
    }

    /** [distance] is in milliseconds of the finished video. */
    internal fun trimBy(index: Int, isStart: Boolean, distance: Long) {
        val before = dragStart ?: return
        val clip = before.clips[index]
        val change = (distance * clip.speed).toLong()
        val after = if (isStart) {
            before.trim(index, min(clip.start + change, clip.end - SHORTEST_CLIP), clip.end)
        } else {
            before.trim(index, clip.start, clip.end + change)
        }
        draft = after
        // Everything after the clip stays where it is, so that its start follows the finger.
        if (isStart) position = dragPosition + after.cuts[index + 1] - before.cuts[index + 1]
    }

    internal fun finishTrimming(index: Int, isStart: Boolean) {
        val after = draft
        dragStart = null
        if (after == null) return
        // Shows the frame that is now the first or last.
        change(after, if (isStart) after.cuts[index] else after.cuts[index + 1] - 1)
    }

    internal fun cancelTrimming() {
        if (dragStart != null) position = dragPosition
        dragStart = null
        draft = null
    }

    // The photo tools.

    private var loading: Job? = null

    internal fun openPicture(mode: EditorMode) {
        val clip = document.clips[currentClip]
        open(mode, listOf(EditorMode.Crop, EditorMode.Adjust, EditorMode.Filter), clip.picture) { frame ->
            Preview(frame, clip.source.size, "")
        }
    }

    internal fun openMarkup() {
        val shown = marksAt(position).map(TimedMark::mark)
        val document = document
        val clip = document.clips[currentClip]
        open(EditorMode.Markup, listOf(EditorMode.Markup), EditDocument(marks = shown)) { frame ->
            Preview(fittedFrame(document, applyEdit(frame, clip.picture)), document.frameSize(), "")
        }
    }

    private fun marksAt(time: Long) = document.marks.filter { time >= it.start && time < it.end }

    private fun open(
        mode: EditorMode,
        modes: List<EditorMode>,
        start: EditDocument,
        prepare: (Bitmap) -> Preview,
    ) {
        if (isLoadingFrame) return
        pause()
        isFrameMissing = false
        isLoadingFrame = true
        val time = position
        val index = currentClip
        val source = document.clips[index].source
        val sourceTime = document.sourceTime(index, time)
        loading = scope.launch {
            try {
                val ready = withContext(Dispatchers.Default) {
                    prepare(standard(files.frame(source, sourceTime, FRAME_SIDE)))
                }
                session = FrameSession(
                    EditorState(ready, EditHistory(start), mode) {},
                    modes,
                    isMarkup = EditorMode.Markup in modes,
                    time = time,
                )
            } catch (error: IOException) {
                Log.w("Galleon", "Can't read a frame", error)
                isFrameMissing = true
            } finally {
                isLoadingFrame = false
            }
        }
    }

    internal fun closeSession() {
        session = null
    }

    internal fun finishSession() {
        val session = session ?: return
        this.session = null
        val steps = session.editor.history
        if (!session.isMarkup) {
            changeClip { it.withPicture(steps.current) }
            return
        }
        val index = document.clipAt(session.time)
        val cuts = document.cuts
        val before = marksAt(session.time)
        val after = steps.steps.take(steps.position + 1).fold(before) { marks, step ->
            retimed(marks, step.marks, cuts[index], cuts[index + 1])
        }
        change(document.copy(marks = document.marks - before.toSet() + after))
    }

    internal fun changeMark(old: TimedMark, new: TimedMark?) {
        val marks = document.marks.mapNotNull { if (it == old) new else it }
        selectedMark = new
        change(document.copy(marks = marks))
    }

    // Pictures for the timeline, by file and time.

    internal val thumbnails = mutableStateMapOf<String, Map<Long, Bitmap>>()

    /** Loads the pictures of all clips until cancelled. */
    internal suspend fun loadThumbnails(sources: List<VideoSource>) {
        for (source in sources) {
            if (source.uri in thumbnails) continue
            val step = max(1000L, source.duration / MAX_THUMBNAILS)
            val times = (0 until source.duration step step).toList()
            val loaded = mutableMapOf<Long, Bitmap>()
            try {
                runInterruptible(Dispatchers.IO) {
                    files.thumbnails(source, times, THUMBNAIL_SIDE) { time, bitmap ->
                        loaded[time] = standard(bitmap)
                        thumbnails[source.uri] = loaded.toMap()
                    }
                }
            } catch (error: IOException) {
                Log.w("Galleon", "Can't read thumbnails", error)
            } finally {
                // An unfinished set is loaded again next time.
                if (loaded.size < times.size && !hasAll(loaded, times)) thumbnails.remove(source.uri)
            }
        }
    }

    private fun hasAll(loaded: Map<Long, Bitmap>, times: List<Long>) = times.lastOrNull() in loaded

    private companion object {
        const val FRAME = 40L
        const val FRAME_SIDE = 1920
        const val THUMBNAIL_SIDE = 160
        const val MAX_THUMBNAILS = 60
    }
}

/** HDR frames come in a format that the photo tools can't draw on. */
private fun standard(frame: Bitmap): Bitmap {
    if (frame.config == Bitmap.Config.ARGB_8888 && frame.colorSpace?.isSrgb == true) return frame
    return createBitmap(frame.width, frame.height).also { Canvas(it).drawBitmap(frame, 0f, 0f, null) }
}

/** Puts the picture of a clip into the frame of the video, with black bars where it doesn't fill it. */
private fun fittedFrame(document: VideoDocument, picture: Bitmap): Bitmap {
    val full = document.frameSize()
    val reduction = min(1f, 1920f / max(full.width, full.height))
    val frame = createBitmap(
        (full.width * reduction).toInt().coerceAtLeast(1),
        (full.height * reduction).toInt().coerceAtLeast(1),
    )
    val scale = min(frame.width / picture.width.toFloat(), frame.height / picture.height.toFloat())
    val width = picture.width * scale / 2
    val height = picture.height * scale / 2
    Canvas(frame).apply {
        drawColor(Color.BLACK)
        translate(frame.width / 2f, frame.height / 2f)
        drawBitmap(picture, null, RectF(-width, -height, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return frame
}
