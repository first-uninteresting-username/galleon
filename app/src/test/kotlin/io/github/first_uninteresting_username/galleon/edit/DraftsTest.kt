package io.github.first_uninteresting_username.galleon.edit

import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.EditHistory
import io.github.first_uninteresting_username.galleon.editor.Geometry
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsTheLatestVersionUntilItIsDeleted() {
        val drafts = Drafts(folder.root, EditHistory.serializer())
        val name = drafts.newName()
        val history = EditHistory(EditDocument())
        drafts.save(name, history)
        val longer = history.add(EditDocument(geometry = Geometry(quarterTurns = 1)))
        drafts.save(name, longer)
        assertEquals(longer, Drafts(folder.root, EditHistory.serializer()).load(name))
        drafts.delete(name)
        assertNull(drafts.load(name))
        assertEquals(0, folder.root.list()!!.size)
    }

    @Test
    fun ignoresDamagedAndRemovesOldDrafts() {
        val drafts = Drafts(folder.root, EditHistory.serializer())
        folder.newFile("damaged").writeText("{")
        assertNull(drafts.load("damaged"))
        drafts.save("new", EditHistory(EditDocument()))
        drafts.save("old", EditHistory(EditDocument()))
        folder.root.resolve("old")
            .setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8))
        drafts.deleteOld()
        assertNull(drafts.load("old"))
        assertNotNull(drafts.load("new"))
    }
}
