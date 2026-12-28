package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Matrix
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Which proportions the crop box keeps. */
internal enum class CropShape(val width: Int, val height: Int) {
    Free(0, 0),
    Original(0, 0),
    Square(1, 1),
    FourThree(4, 3),
    ThreeFour(3, 4),
    ThreeTwo(3, 2),
    TwoThree(2, 3),
    SixteenNine(16, 9),
    NineSixteen(9, 16),
    ;

    /** The same shape after a quarter turn. */
    fun turned() =
        if (width == height) this else entries.first { it.width == height && it.height == width }
}

/** The groups of tools. */
enum class EditorMode { Crop, Adjust, Filter, Markup }

/** How the original is placed on screen. */
internal data class ViewPose(
    /** The point of the original that is in the middle of the screen, in pixels. */
    val centerX: Float,
    val centerY: Float,
    /** Screen pixels per pixel of the original. */
    val scale: Float,
    /** Clockwise turn left over from an animation, in degrees. */
    val rotation: Float = 0f,
)

/** One image being edited. Reports every finished step to [onHistoryChange]. */
@Stable
class EditorState(
    val preview: Preview,
    history: EditHistory,
    startMode: EditorMode,
    private val onHistoryChange: (EditHistory) -> Unit,
) {
    internal val math = CropMath(preview.fullSize)

    var history by mutableStateOf(history)
        private set

    /** Also changes during a gesture, before that becomes a step in [history]. */
    internal var geometry by mutableStateOf(history.current.geometry)
        private set

    internal var adjustments by mutableStateOf(history.current.adjustments)
        private set

    internal var filter by mutableStateOf(history.current.filter)
        private set

    internal var mode by mutableStateOf(startMode)
        private set

    internal val markup: MarkupState = MarkupState(history.current.marks) { commit() }

    /** How much the image is enlarged for drawing, and the point in the middle then. */
    internal var zoom by mutableFloatStateOf(1f)
        private set
    private var zoomCenter by mutableStateOf(Vector(0f, 0f))

    internal var selectedAdjustment by mutableStateOf(Adjustment.Exposure)

    /** True while a finger rests on the image to see it without color changes. */
    internal var isPressed by mutableStateOf(false)

    /** The same, but switched on with a button. */
    internal var isComparing by mutableStateOf(false)

    /** What to show: the edit so far, unless it is being compared. */
    internal val shown: EditDocument
        get() {
            val document = document
            return if (isPressed || isComparing) document.withoutColors() else document
        }

    /** Includes changes that are not yet a step in [history]. */
    internal val document: EditDocument
        get() = history.current.copy(
            geometry = geometry,
            adjustments = adjustments,
            filter = filter,
            marks = markup.marks,
        )

    internal var shape by mutableStateOf(CropShape.Free)
        private set

    /** The crop before straightening shrank it, so that it can grow back. */
    private var untilted = geometry

    /** The space that the crop box is fitted into, in screen pixels. */
    internal var viewport by mutableStateOf(Size.Zero)

    /** True while a finger changes the crop. */
    internal var isCropping by mutableStateOf(false)
        private set

    /** Set while a handle is dragged, so that the image stays still beneath the finger. */
    private var heldPose by mutableStateOf<ViewPose?>(null)
    private var startPose by mutableStateOf<ViewPose?>(null)

    /** Goes from 0 to 1 while the view moves from where it was to where it belongs. */
    internal var transitionProgress by mutableFloatStateOf(1f)
    internal var transitionCount by mutableIntStateOf(0)
        private set

    private val aspect: Float?
        get() = when (shape) {
            CropShape.Free -> null
            CropShape.Original -> {
                val aspect = preview.fullSize.width / preview.fullSize.height.toFloat()
                if (geometry.isSideways) 1 / aspect else aspect
            }
            else -> shape.width / shape.height.toFloat()
        }

    internal val pose: ViewPose
        get() {
            heldPose?.let { return it }
            val end = fittedPose()
            val start = startPose ?: return end
            fun between(from: Float, to: Float) = from + (to - from) * transitionProgress
            return ViewPose(
                centerX = between(start.centerX, end.centerX),
                centerY = between(start.centerY, end.centerY),
                scale = between(start.scale, end.scale),
                rotation = between(start.rotation, 0f),
            )
        }

    private fun fittedPose(): ViewPose {
        val (width, height) = math.outputSize(geometry)
        val offset = math.toImage(geometry, zoomCenter)
        return ViewPose(
            centerX = geometry.centerX * preview.fullSize.width + offset.x,
            centerY = geometry.centerY * preview.fullSize.height + offset.y,
            scale = min(viewport.width / width, viewport.height / height) * zoom,
        )
    }

    /** Enlarges around [focus], a distance on screen from the middle, and then moves by [pan]. */
    internal fun zoomBy(focus: Offset, pan: Offset, factor: Float) {
        stopTransition()
        val (width, height) = math.outputSize(geometry)
        val fitted = min(viewport.width / width, viewport.height / height)
        val oldScale = fitted * zoom
        zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val scale = fitted * zoom
        // Stay within the crop.
        val limitX = width / 2 * (1 - 1 / zoom)
        val limitY = height / 2 * (1 - 1 / zoom)
        zoomCenter = Vector(
            (zoomCenter.x + focus.x / oldScale - (focus.x + pan.x) / scale).coerceIn(-limitX, limitX),
            (zoomCenter.y + focus.y / oldScale - (focus.y + pan.y) / scale).coerceIn(-limitY, limitY),
        )
    }

    private fun resetZoom() {
        if (zoom == 1f) return
        val current = pose
        zoom = 1f
        zoomCenter = Vector(0f, 0f)
        startTransition(current)
    }

    /** From pixels of the original to a canvas of [size]. */
    internal fun imageToScreen(size: Size): Matrix {
        val pose = pose
        return outputMatrix(geometry, pose.centerX, pose.centerY).apply {
            postScale(pose.scale, pose.scale)
            postRotate(pose.rotation)
            postTranslate(size.width / 2, size.height / 2)
        }
    }

    internal fun marksToScreen(size: Size) = Matrix().apply {
        val scale = 1 / unitsPerPixel(preview.fullSize)
        setScale(scale, scale)
        postConcat(imageToScreen(size))
    }

    /** [reach] and [slop] are in screen pixels. */
    internal fun markView(reach: Float = 0f, slop: Float = 0f): MarkView {
        val units = unitsPerPixel(preview.fullSize)
        val (width, height) = math.outputSize(geometry)
        val scale = units / pose.scale
        return MarkView(geometry, max(width, height) * units, reach * scale, slop * scale)
    }

    /** The distance on screen, from the middle, to a point of the original. Ignores rotation. */
    internal fun onScreen(x: Float, y: Float, pose: ViewPose): Offset {
        val (outputX, outputY) =
            math.toOutput(geometry, Vector(x - pose.centerX, y - pose.centerY))
        return Offset(outputX, outputY) * pose.scale
    }

    fun undo() = goTo(history.undo())

    fun redo() = goTo(history.redo())

    private fun goTo(history: EditHistory) {
        shape = CropShape.Free
        isComparing = false
        adjustments = history.current.adjustments
        filter = history.current.filter
        markup.load(history.current.marks)
        if (geometry != history.current.geometry) animateTo(history.current.geometry)
        updateHistory(history)
    }

    internal fun switchTo(mode: EditorMode) {
        this.mode = mode
        markup.deselect()
        resetZoom()
        isPressed = false
        isComparing = false
    }

    /** Call [commit] when the gesture ends. */
    internal fun adjust(adjustment: Adjustment, value: Float) {
        isComparing = false
        // Not -0, which would count as a change.
        adjustments = adjustment.set(adjustments, value.coerceIn(-1f, 1f) + 0f)
    }

    internal fun resetAdjustments() {
        isComparing = false
        adjustments = Adjustments()
        commit()
    }

    internal fun chooseFilter(filter: Filter?) {
        isComparing = false
        // Choosing the same one again keeps its strength.
        if (filter != this.filter?.filter) this.filter = filter?.let { AppliedFilter(it) }
        commit()
    }

    /** Call [commit] when the gesture ends. */
    internal fun setFilterStrength(strength: Float) {
        isComparing = false
        filter = filter?.copy(strength = strength.coerceIn(0f, 1f))
    }

    internal fun rotateLeft() {
        shape = shape.turned()
        animateTo(geometry.rotatedLeft())
        commit()
    }

    internal fun flip() {
        animateTo(geometry.mirrored())
        commit()
    }

    internal fun reset() {
        shape = CropShape.Free
        animateTo(Geometry())
        commit()
    }

    internal fun chooseShape(shape: CropShape) {
        this.shape = shape
        aspect?.let { animateTo(math.withAspect(geometry, it)) }
        commit()
    }

    /** The tilt as seen on screen, which flipping reverses. */
    internal val tilt get() = if (geometry.flipped) -geometry.angle else geometry.angle

    internal fun straighten(tilt: Float) {
        val limited = tilt.coerceIn(-MAX_TILT, MAX_TILT)
        val angle = if (geometry.flipped) -limited else limited
        stopTransition()
        // Not -0, which would count as a change.
        geometry = math.fitted(untilted.copy(angle = angle + 0f))
    }

    internal fun startCropping(holdView: Boolean) {
        val current = pose
        stopTransition()
        if (holdView) heldPose = current
        isCropping = true
    }

    /** Drags [handle] by [distance] on screen since the gesture started at [start]. */
    internal fun dragHandle(start: Geometry, handle: Handle, distance: Offset) {
        val scale = pose.scale
        setCrop(
            math.resized(start, handle, Vector(distance.x / scale, distance.y / scale), aspect),
        )
    }

    internal fun panAndZoom(pan: Offset, zoom: Float) {
        val scale = pose.scale
        setCrop(math.panned(math.zoomed(geometry, zoom), Vector(pan.x / scale, pan.y / scale)))
    }

    // Single steps, for those who can't use gestures.

    internal fun zoomCrop(factor: Float) {
        animateTo(math.zoomed(geometry, factor))
        commit()
    }

    /** Moves the crop by a tenth of its size. [x] and [y] are -1, 0 or 1. */
    internal fun moveCrop(x: Int, y: Int) {
        val (width, height) = math.outputSize(geometry)
        // The image goes the other way.
        animateTo(math.panned(geometry, Vector(-x * width * MOVE_STEP, -y * height * MOVE_STEP)))
        commit()
    }

    /** From a distance on the output, as a fraction of its size, to the coordinates of marks. */
    private fun onMarks(x: Float, y: Float): Vector {
        val (width, height) = math.outputSize(geometry)
        return math.toImage(geometry, Vector(x * width, y * height)) * unitsPerPixel(preview.fullSize)
    }

    internal fun addMarkInMiddle() {
        val units = unitsPerPixel(preview.fullSize)
        val middle = Vector(
            geometry.centerX * preview.fullSize.width * units,
            geometry.centerY * preview.fullSize.height * units,
        )
        markup.addInMiddle(middle, onMarks(0.125f, 0.125f), markView())
    }

    internal fun moveSelectedMark(x: Int, y: Int) =
        markup.moveSelected(onMarks(x * MOVE_STEP, y * MOVE_STEP))

    /** Records the finished gesture and brings the new crop back to the middle. */
    internal fun finishGesture() {
        isCropping = false
        heldPose?.let {
            startTransition(it)
            heldPose = null
        }
        commit()
    }

    private fun setCrop(geometry: Geometry) {
        this.geometry = geometry
        untilted = geometry
    }

    private fun animateTo(geometry: Geometry) {
        val old = this.geometry
        val current = pose
        setCrop(geometry)
        // Start with the image as it was. A mirrored one can't be turned into place.
        var rotation = current.rotation
        if (old.flipped == geometry.flipped) {
            rotation += (old.quarterTurns - geometry.quarterTurns) * 90f
            if (abs(rotation) > 180) rotation -= if (rotation > 0) 360 else -360
        }
        startTransition(current.copy(rotation = rotation))
    }

    private fun startTransition(from: ViewPose) {
        startPose = from
        transitionProgress = 0f
        transitionCount++
    }

    private fun stopTransition() {
        startPose = null
        heldPose = null
    }

    internal fun commit(): Unit = updateHistory(history.add(document))

    private fun updateHistory(history: EditHistory) {
        this.history = history
        onHistoryChange(history)
    }

    internal companion object {
        const val MAX_TILT = 45f
        const val MAX_ZOOM = 8f
        private const val MOVE_STEP = 0.1f
    }
}
