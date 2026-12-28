package io.github.first_uninteresting_username.galleon.editor

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {
    private val start = EditDocument()
    private val turned = EditDocument(geometry = Geometry(quarterTurns = 1))
    private val flipped = EditDocument(geometry = Geometry(flipped = true))

    @Test
    fun undoneStepsCanBeRedoneUntilSomethingElseChanges() {
        val undone = EditHistory(start).add(turned).undo()
        assertEquals(start, undone.current)
        assertEquals(turned, undone.redo().current)

        val changed = undone.add(flipped)
        assertFalse(changed.canRedo)
        assertEquals(start, changed.undo().current)
    }

    @Test
    fun unchangedDocumentsAddNoStep() {
        assertFalse(EditHistory(start).add(start).canUndo)
    }

    @Test
    fun survivesSerialization() {
        val history = EditHistory(start).add(turned).add(flipped).undo()
        val restored = Json.decodeFromString<EditHistory>(Json.encodeToString(history))
        assertEquals(history, restored)
        assertTrue(restored.canRedo)
    }

    @Test
    fun keepsColorsAndReadsEditsFromBeforeTheyExisted() {
        val document = EditDocument(
            adjustments = Adjustments(contrast = 0.5f),
            filter = AppliedFilter(Filter.Mono, 0.4f),
        )
        assertEquals(document, Json.decodeFromString<EditDocument>(Json.encodeToString(document)))
        val old = """{"version":1,"geometry":{"quarterTurns":1}}"""
        assertEquals(turned, Json.decodeFromString<EditDocument>(old))
    }

    @Test
    fun everyAdjustmentChangesItsOwnValue() {
        for (adjustment in Adjustment.entries) {
            val changed = adjustment.set(Adjustments(), 0.5f)
            assertEquals(listOf(adjustment), Adjustment.entries.filter { it.get(changed) != 0f })
        }
    }
}
