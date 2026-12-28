package io.github.first_uninteresting_username.galleon.editor

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.CustomAccessibilityAction

private const val ZOOM_STEP = 1.25f

/** What screen readers and switches can do with the image, in place of gestures. */
internal fun canvasActions(state: EditorState, resources: Resources): List<CustomAccessibilityAction> {
    fun action(@StringRes label: Int, run: () -> Unit) =
        CustomAccessibilityAction(resources.getString(label)) {
            run()
            true
        }

    fun moves(move: (x: Int, y: Int) -> Unit) = listOf(
        action(R.string.editor_move_left) { move(-1, 0) },
        action(R.string.editor_move_right) { move(1, 0) },
        action(R.string.editor_move_up) { move(0, -1) },
        action(R.string.editor_move_down) { move(0, 1) },
    )

    val markup = state.markup
    return when (state.mode) {
        EditorMode.Adjust, EditorMode.Filter -> emptyList()
        EditorMode.Crop -> listOf(
            action(R.string.editor_crop_closer) { state.zoomCrop(ZOOM_STEP) },
            action(R.string.editor_crop_wider) { state.zoomCrop(1 / ZOOM_STEP) },
        ) + moves(state::moveCrop)
        EditorMode.Markup -> buildList {
            if (markup.canAddInMiddle) {
                add(action(R.string.editor_add_in_middle, state::addMarkInMiddle))
            }
            if (markup.marks.isNotEmpty()) {
                add(action(R.string.editor_select_next, markup::selectNext))
            }
            if (markup.selected != null) {
                addAll(moves(state::moveSelectedMark))
                add(action(R.string.editor_larger) { markup.enlargeSelected(ZOOM_STEP) })
                add(action(R.string.editor_smaller) { markup.enlargeSelected(1 / ZOOM_STEP) })
            }
        }
    }
}

/** Names the selected mark for screen readers. */
internal fun selectionLabel(markup: MarkupState, resources: Resources): String? {
    val mark = markup.selectedMark ?: return null
    val kind = resources.getString(
        when (mark) {
            is StrokeMark ->
                if (mark.isHighlighter) R.string.editor_tool_highlighter else R.string.editor_tool_pen
            is LineMark -> if (mark.isArrow) R.string.editor_tool_arrow else R.string.editor_tool_line
            is ShapeMark ->
                if (mark.isEllipse) R.string.editor_tool_ellipse else R.string.editor_tool_rectangle
            is TextMark -> R.string.editor_tool_text
            is HiddenMark -> R.string.editor_hidden_area
        },
    )
    val name = if (mark is TextMark) "$kind, ${mark.text}" else kind
    val position = checkNotNull(markup.selected) + 1
    return resources.getString(R.string.editor_selected, name, position, markup.marks.size)
}
