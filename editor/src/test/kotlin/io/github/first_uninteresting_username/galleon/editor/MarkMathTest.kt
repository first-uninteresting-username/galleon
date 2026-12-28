package io.github.first_uninteresting_username.galleon.editor

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkMathTest {
    @Test
    fun draggingACornerKeepsTheOppositeOne() {
        val mark = HiddenMark(Box(100f, 200f, 80f, 40f, angle = 30f), HideStyle.Solid, 0)
        for (index in 0..3) {
            val opposite = mark.handles[(index + 2) % 4]
            val target = mark.handles[index] + (mark.handles[index] - opposite) * 0.3f
            val changed = mark.withHandleAt(index, target)
            assertTrue(changed.handles.any { (it - opposite).length < 0.01f })
            assertTrue(changed.handles.any { (it - target).length < 0.01f })
        }
    }

    @Test
    fun enlargingKeepsTheMiddle() {
        val line = LineMark(0f, 0f, 100f, 40f, 0, 5f, isArrow = true)
        assertEquals(line.copy(startX = -50f, startY = -20f, endX = 150f, endY = 60f), line.enlarged(2f))
        val hidden = HiddenMark(Box(100f, 200f, 80f, 40f, angle = 30f), HideStyle.Solid, 0)
        assertEquals(hidden.copy(box = Box(100f, 200f, 160f, 80f, 30f)), hidden.enlarged(2f))
    }

    @Test
    fun outlinesAreTouchedAtTheirEdgeOnly() {
        for (isEllipse in listOf(false, true)) {
            val shape = ShapeMark(Box(500f, 500f, 400f, 200f), 0, 10f, isEllipse)
            assertTrue(shape.isAt(Vector(700f, 500f), 20f))
            assertTrue(shape.isAt(Vector(500f, 590f), 20f))
            assertTrue(!shape.isAt(Vector(500f, 500f), 20f))
        }
    }

    @Test
    fun historyStoresUnchangedMarksOnce() {
        val text = "a".repeat(1000)
        val marks = List(20) { LineMark(it.toFloat(), 0f, 1f, 1f, 0, 1f, false) } +
            TextMark(text, 0f, 0f, 1f, 0)
        var history = EditHistory(EditDocument())
        for (count in 1..marks.size) history = history.add(EditDocument(marks = marks.take(count)))
        for (turns in 1..3) {
            history = history.add(EditDocument(geometry = Geometry(quarterTurns = turns), marks = marks))
        }
        history = history.undo()
        val json = Json.encodeToString(history)
        assertEquals(1, json.windowed(text.length).count { it == text })
        assertEquals(history, Json.decodeFromString<EditHistory>(json))
    }
}
