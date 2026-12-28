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
}
