package io.github.first_uninteresting_username.galleon.edit

import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.Geometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val record = EditRecord(
        key = "content://media/1",
        name = "a.jpg",
        size = 100,
        modifiedAt = 5,
        document = EditDocument(geometry = Geometry(quarterTurns = 1)),
    )

    @Test
    fun findsRecordsAfterARestart() {
        EditStore(folder.root).put(record)
        val store = EditStore(folder.root)
        assertEquals(record, store.find(record.key, "renamed.jpg", 100, 9))
        val moved = record.copy(key = "content://media/2")
        assertEquals(moved, store.find(moved.key, "a.jpg", 100, 5))
        assertNull(store.find(record.key, "a.jpg", 100, 9))
    }

    @Test
    fun ignoresFilesThatAnotherAppChanged() {
        val store = EditStore(folder.root)
        store.put(record)
        assertNull(store.find(record.key, "a.jpg", 101, 6))
        store.put(record.copy(isComplete = false))
        assertEquals(record.document, store.find(record.key, "a.jpg", 101, 6)?.document)
    }

    @Test
    fun keepsOriginalsWhileAnyRecordNeedsThem() {
        val store = EditStore(folder.root)
        val original = store.addOriginal("pixels".byteInputStream())
        val copy = record.copy(key = "content://media/2", original = original)
        store.put(record.copy(original = original))
        store.put(copy)

        store.put(record)
        assertTrue(store.originalFile(original).exists())
        store.remove(copy)
        assertFalse(store.originalFile(original).exists())
    }

    @Test
    fun removingSeveralRecordsDeletesOnlyTheirOriginals() {
        val store = EditStore(folder.root)
        val (first, second) = List(2) { store.addOriginal("pixels".byteInputStream()) }
        val copies = List(2) { record.copy(key = "content://media/copy$it", original = first) }
        val other = record.copy(key = "content://media/other", original = second)
        (copies + other + record).forEach(store::put)
        assertEquals(mapOf(first to copies, second to listOf(other)), store.recordsByOriginal())

        store.remove(copies.toSet())
        assertFalse(store.originalFile(first).exists())
        assertTrue(store.originalFile(second).exists())
        // An edit whose original is stored elsewhere stays known.
        assertEquals(record, store.find(record.key, "a.jpg", 100, 5))
    }

    @Test
    fun setsDamagedHistoryAside() {
        folder.newFile("edits.json").writeText("not json")
        assertNull(EditStore(folder.root).find(record.key, "a.jpg", 100, 5))
        assertTrue(folder.root.list()!!.any { it.startsWith("edits-damaged") })
    }
}
