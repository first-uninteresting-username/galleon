package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Color
import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import kotlin.math.ln
import kotlin.math.pow

internal enum class Tool(@param:StringRes val label: Int) {
    Select(R.string.editor_tool_select),
    Pen(R.string.editor_tool_pen),
    Highlighter(R.string.editor_tool_highlighter),
    Eraser(R.string.editor_tool_eraser),
    Blur(R.string.editor_hide_blur),
    Pixelate(R.string.editor_hide_pixelate),
    Cover(R.string.editor_tool_cover),
    Text(R.string.editor_tool_text),
    Arrow(R.string.editor_tool_arrow),
    Line(R.string.editor_tool_line),
    Rectangle(R.string.editor_tool_rectangle),
    Ellipse(R.string.editor_tool_ellipse);

    /** Null for tools that don't hide an area. */
    val hideStyle
        get() = when (this) {
            Blur -> HideStyle.Blur
            Pixelate -> HideStyle.Pixelate
            Cover -> HideStyle.Solid
            else -> null
        }
}

/** Text being typed: a new one at [position], or else the mark at [index]. */
internal class TextEntry(val text: String, val index: Int?, val position: Vector)

/**
 * The marks on the image, and the tool that a finger uses on them. Positions are in the coordinates
 * of marks.
 */
@Stable
internal class MarkupState(
    marks: List<Mark>,
    /** Called when a change is complete, so that it becomes a step in the history. */
    private val onFinish: () -> Unit,
) {
    var marks by mutableStateOf(marks)
        private set

    /** The index of the mark that can be changed. */
    var selected by mutableStateOf<Int?>(null)
        private set

    var tool by mutableStateOf(Tool.Pen)
        private set

    var textEntry by mutableStateOf<TextEntry?>(null)

    /** Read this while drawing [stroke], which changes without Compose noticing. */
    var strokeVersion by mutableIntStateOf(0)
        private set
    var stroke: InProgressStroke? = null
        private set

    private val colors = mutableStateMapOf(
        Kind.Drawing to 0xFFE53935.toInt(),
        Kind.Highlighter to 0xFFFDD835.toInt(),
        Kind.Hidden to Color.BLACK,
    )
    private val levels = mutableStateMapOf(Kind.Drawing to 0.4f, Kind.Text to 0.4f)

    private enum class Kind { Drawing, Highlighter, Text, Hidden }

    val selectedMark get() = selected?.let(marks::getOrNull)

    /** What the controls apply to: the selected mark, or else what the tool makes next. */
    private val kind: Kind?
        get() = when (val mark = selectedMark) {
            is StrokeMark -> if (mark.isHighlighter) Kind.Highlighter else Kind.Drawing
            is LineMark, is ShapeMark -> Kind.Drawing
            is TextMark -> Kind.Text
            is HiddenMark -> Kind.Hidden
            null -> when (tool) {
                Tool.Select, Tool.Eraser -> null
                Tool.Highlighter -> Kind.Highlighter
                Tool.Text -> Kind.Text
                Tool.Blur, Tool.Pixelate, Tool.Cover -> Kind.Hidden
                else -> Kind.Drawing
            }
        }

    /** Null if there is nothing to choose a style for. */
    val currentHideStyle: HideStyle?
        get() = when (val mark = selectedMark) {
            null -> tool.hideStyle
            else -> (mark as? HiddenMark)?.style
        }

    val currentColor: Int?
        get() {
            val kind = kind ?: return null
            if (currentHideStyle != null && currentHideStyle != HideStyle.Solid) return null
            // Text has the color of the pen.
            return selectedMark?.color ?: colors[if (kind == Kind.Text) Kind.Drawing else kind]
        }

    fun chooseTool(tool: Tool) {
        this.tool = tool
        selected = null
    }

    fun chooseColor(color: Int) {
        val kind = kind ?: return
        colors[if (kind == Kind.Text) Kind.Drawing else kind] = color
        changeSelected { it.withColor(color) }
        onFinish()
    }

    fun chooseHideStyle(style: HideStyle) {
        // The next area is hidden in the same way.
        if (tool.hideStyle != null) tool = Tool.entries.first { it.hideStyle == style }
        changeSelected { (it as? HiddenMark)?.copy(style = style) ?: it }
        onFinish()
    }

    /** The position of the size slider, or null without one. [view] is as in [start]. */
    fun level(view: MarkView): Float? {
        val kind = kind ?: return null
        val range = rangeOf(kind) ?: return null
        val size = selectedMark?.size ?: return levels[levelKey(kind)]
        return (ln(size / view.size / range.start) / ln(range.endInclusive / range.start))
            .coerceIn(0f, 1f)
    }

    /** Call [finish] when the gesture ends. */
    fun changeLevel(level: Float, view: MarkView) {
        val kind = kind ?: return
        levels[levelKey(kind)] = level
        changeSelected { it.withSize(sizeOf(kind, view)) }
    }

    fun finish() = onFinish()

    private fun levelKey(kind: Kind) = if (kind == Kind.Text) kind else Kind.Drawing

    /** Sizes as fractions of what is visible. Small ones are closer together. */
    private fun rangeOf(kind: Kind) = when (kind) {
        Kind.Drawing -> 0.002f..0.04f
        Kind.Highlighter -> 0.01f..0.08f
        Kind.Text -> 0.015f..0.25f
        Kind.Hidden -> null
    }

    private fun sizeOf(kind: Kind, view: MarkView): Float {
        val range = checkNotNull(rangeOf(kind))
        val level = levels.getValue(levelKey(kind))
        return range.start * (range.endInclusive / range.start).pow(level) * view.size
    }

    fun deleteSelected() {
        val index = selected ?: return
        selected = null
        marks = marks.filterIndexed { i, _ -> i != index }
        onFinish()
    }

    fun editSelectedText() {
        val index = selected ?: return
        val mark = marks[index] as? TextMark ?: return
        textEntry = TextEntry(mark.text, index, Vector(mark.x, mark.y))
    }

    fun finishText(text: String, view: MarkView) {
        val entry = textEntry ?: return
        textEntry = null
        val trimmed = text.trim()
        if (entry.index != null) {
            selected = entry.index
            if (trimmed.isEmpty()) {
                deleteSelected()
            } else {
                changeSelected { (it as TextMark).copy(text = trimmed) }
                onFinish()
            }
        } else if (trimmed.isNotEmpty()) {
            val mark = TextMark(
                text = trimmed,
                x = entry.position.x,
                y = entry.position.y,
                size = sizeOf(Kind.Text, view),
                color = colors.getValue(Kind.Drawing),
                angle = uprightAngle(view.geometry),
                isFlipped = view.geometry.flipped,
            )
            add(mark)
            onFinish()
        }
    }

    /** Replaces everything, such as after undoing. */
    fun load(marks: List<Mark>) {
        cancel()
        this.marks = marks
        selected = null
        textEntry = null
    }

    fun deselect() {
        cancel()
        selected = null
    }

    private fun add(mark: Mark) {
        marks = marks + mark
        selected = marks.lastIndex
    }

    private inline fun changeSelected(change: (Mark) -> Mark) {
        val index = selected ?: return
        marks = marks.mapIndexed { i, mark -> if (i == index) change(mark) else mark }
    }

    // Single steps, for those who can't use gestures.

    val canAddInMiddle
        get() = when (tool) {
            Tool.Select, Tool.Pen, Tool.Highlighter, Tool.Eraser -> false
            Tool.Blur, Tool.Pixelate, Tool.Cover -> true
            Tool.Text, Tool.Arrow, Tool.Line, Tool.Rectangle, Tool.Ellipse -> true
        }

    /** Uses the tool as if a finger went from one side of [middle] to the other. */
    fun addInMiddle(middle: Vector, distance: Vector, view: MarkView) {
        deselect()
        if (tool == Tool.Text) {
            textEntry = TextEntry("", null, middle)
            return
        }
        start(middle - distance, 0, view)
        move(middle + distance, 1, view)
        end(view)
    }

    fun selectNext() {
        if (marks.isNotEmpty()) selected = ((selected ?: -1) + 1) % marks.size
    }

    fun moveSelected(distance: Vector) {
        changeSelected { it.moved(distance) }
        onFinish()
    }

    fun enlargeSelected(factor: Float) {
        changeSelected { it.enlarged(factor) }
        onFinish()
    }

    // One finger on the image.

    private sealed interface Action {
        class Draw(val isHighlighter: Boolean, val startTime: Long) : Action
        class Create(val make: (Vector) -> Mark) : Action
        class Move(val from: Mark) : Action
        class Handle(val from: Mark, val index: Int, val offset: Vector) : Action
        data object Erase : Action
        data object None : Action
    }

    private var action: Action = Action.None
    private var before = marks
    private var beforeSelected: Int? = null
    private var startPoint = Vector(0f, 0f)
    private var isMoved = false

    /** The topmost mark at [point]. Hidden areas are below all others. */
    private fun markAt(point: Vector, reach: Float, isErasing: Boolean = false): Int? =
        marks.indices
            .filter { marks[it].isAt(point, reach) && !(isErasing && marks[it] is HiddenMark) }
            .maxWithOrNull(compareBy({ marks[it] !is HiddenMark }, { it }))

    fun start(point: Vector, time: Long, view: MarkView) {
        before = marks
        beforeSelected = selected
        startPoint = point
        isMoved = false
        action = selectedAction(point, view) ?: toolAction(point, time, view)
    }

    /** Changing the selected mark comes before using the tool. */
    private fun selectedAction(point: Vector, view: MarkView): Action? {
        val mark = selectedMark ?: return null
        val handles = mark.handles
        val nearest = handles.indices.minBy { (handles[it] - point).length }
        if ((handles[nearest] - point).length <= view.reach) {
            return Action.Handle(mark, nearest, handles[nearest] - point)
        }
        return if (mark.isInFrame(point, view.reach / 2)) Action.Move(mark) else null
    }

    private fun toolAction(point: Vector, time: Long, view: MarkView): Action {
        val angle = uprightAngle(view.geometry)
        val color = currentColorOfTool()
        selected = null
        return when (tool) {
            Tool.Select -> {
                val index = markAt(point, view.reach / 2) ?: return Action.None
                selected = index
                Action.Move(marks[index])
            }
            Tool.Pen, Tool.Highlighter -> {
                val isHighlighter = tool == Tool.Highlighter
                val size = sizeOf(if (isHighlighter) Kind.Highlighter else Kind.Drawing, view)
                stroke = InProgressStroke().apply { start(brushOf(color, size, isHighlighter)) }
                extendStroke(point, 0)
                Action.Draw(isHighlighter, time)
            }
            Tool.Eraser -> {
                erase(point, view)
                Action.Erase
            }
            // Text is placed by a tap, which [end] handles.
            Tool.Text -> Action.None
            Tool.Blur, Tool.Pixelate, Tool.Cover -> {
                val style = checkNotNull(tool.hideStyle)
                Action.Create { HiddenMark(Box.between(point, it, angle), style, color) }
            }
            Tool.Rectangle, Tool.Ellipse -> {
                val size = sizeOf(Kind.Drawing, view)
                val isEllipse = tool == Tool.Ellipse
                Action.Create { ShapeMark(Box.between(point, it, angle), color, size, isEllipse) }
            }
            Tool.Arrow, Tool.Line -> {
                val size = sizeOf(Kind.Drawing, view)
                val isArrow = tool == Tool.Arrow
                Action.Create { LineMark(point.x, point.y, it.x, it.y, color, size, isArrow) }
            }
        }
    }

    private fun currentColorOfTool() = when (tool) {
        Tool.Highlighter -> colors.getValue(Kind.Highlighter)
        Tool.Blur, Tool.Pixelate, Tool.Cover -> colors.getValue(Kind.Hidden)
        else -> colors.getValue(Kind.Drawing)
    }

    fun move(point: Vector, time: Long, view: MarkView) {
        if (!isMoved && (point - startPoint).length < view.slop) return
        val isFirst = !isMoved
        isMoved = true
        when (val action = action) {
            is Action.Draw -> extendStroke(point, time - action.startTime)
            is Action.Create ->
                if (isFirst) add(action.make(point)) else changeSelected { action.make(point) }
            is Action.Move -> changeSelected { action.from.moved(point - startPoint) }
            is Action.Handle ->
                changeSelected { action.from.withHandleAt(action.index, point + action.offset) }
            Action.Erase -> erase(point, view)
            Action.None -> Unit
        }
    }

    fun end(view: MarkView) {
        when (val action = action) {
            is Action.Draw -> finishStroke(action.isHighlighter)
            Action.Erase, is Action.Move, is Action.Handle, is Action.Create, Action.None -> Unit
        }
        if (!isMoved) tap(view)
        action = Action.None
        if (marks != before) onFinish()
    }

    private fun tap(view: MarkView) {
        if (action is Action.Move && selected == beforeSelected) {
            // A second tap on the same text.
            editSelectedText()
        } else if (action is Action.Create || action == Action.None) {
            val index = markAt(startPoint, view.reach / 2)
            selected = index
            // The first tap elsewhere only ends the selection.
            if (tool == Tool.Text && index == null && beforeSelected == null) {
                textEntry = TextEntry("", null, startPoint)
            }
        }
    }

    /** Undoes what the finger did, because it turned out to belong to another gesture. */
    fun cancel() {
        if (action != Action.None) {
            marks = before
            selected = beforeSelected
        }
        action = Action.None
        stroke = null
        strokeVersion++
    }

    private fun erase(point: Vector, view: MarkView) {
        val index = markAt(point, view.reach / 3, isErasing = true) ?: return
        marks = marks.filterIndexed { i, _ -> i != index }
    }

    private fun extendStroke(point: Vector, time: Long) {
        val stroke = stroke ?: return
        val inputs = MutableStrokeInputBatch()
        // Repeated points and times are not allowed.
        if (time > lastTime || time == 0L) {
            lastTime = time
            inputs.add(InputToolType.TOUCH, point.x, point.y, time)
            stroke.enqueueInputs(inputs, NO_INPUTS)
            stroke.updateShape(time)
            strokeVersion++
        }
    }

    private var lastTime = 0L

    private fun finishStroke(isHighlighter: Boolean) {
        val finished = stroke ?: return
        finished.finishInput()
        finished.updateShape(lastTime)
        val ink = Ink.of(finished.populateInputs(MutableStrokeInputBatch()))
        val brush = checkNotNull(finished.brush)
        stroke = null
        strokeVersion++
        marks = marks + StrokeMark(
            ink = ink,
            color = if (isHighlighter) colors.getValue(Kind.Highlighter) else brush.colorIntArgb,
            size = brush.size,
            isHighlighter = isHighlighter,
            x = ink.center.x,
            y = ink.center.y,
        )
    }

    private companion object {
        val NO_INPUTS = MutableStrokeInputBatch()
    }
}

/** How marks are seen at the moment. All lengths are in the coordinates of marks. */
internal class MarkView(
    val geometry: Geometry,
    /** The longer side of the crop. */
    val size: Float,
    /** How far a finger can miss something and still touch it. */
    val reach: Float,
    /** How far a finger can move and still count as resting. */
    val slop: Float,
)
