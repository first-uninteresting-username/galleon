package io.github.first_uninteresting_username.galleon.edit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.first_uninteresting_username.galleon.editor.Box
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.Geometry
import io.github.first_uninteresting_username.galleon.editor.HiddenMark
import io.github.first_uninteresting_username.galleon.editor.HideStyle
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import io.github.first_uninteresting_username.galleon.editor.TextMark
import io.github.first_uninteresting_username.galleon.media.ImageFiles
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only images that the test creates, and an edit history of its own. */
@RunWith(AndroidJUnit4::class)
class EditRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = ImageFiles(context)
    private val history = File(context.cacheDir, "test-edits")
    private val repository = EditRepository(context, files, EditStore(history))
    private val created = mutableListOf<Uri>()
    private val leftHalf = EditDocument(geometry = Geometry(centerX = 0.25f, width = 0.5f))
    private val turned = EditDocument(geometry = Geometry(quarterTurns = 1))

    @After
    fun deleteCreatedFiles() {
        created.forEach { context.contentResolver.delete(it, null, null) }
        history.deleteRecursively()
    }

    @Test
    fun copiesCanBeReopened() {
        val original = insertImage()
        val copy = repository.saveCopy(repository.open(original), leftHalf).uri.also(created::add)
        assertEquals(PixelSize(100, 100), sizeOf(copy))
        assertEquals(PixelSize(200, 100), sizeOf(original))

        val reopened = repository.open(copy)
        assertEquals(leftHalf, reopened.document)
        assertEquals(PixelSize(200, 100), reopened.preview.fullSize)
        assertFalse(reopened.canRevert)
        assertTrue(reopened.file.name.endsWith("-edited.png"))

        // Changing the copy starts from the whole original again.
        repository.overwrite(reopened, turned)
        assertEquals(PixelSize(100, 200), sizeOf(copy))
        assertEquals(turned, repository.open(copy).document)
    }

    @Test
    fun marksAreInTheFileAndCanBeRemovedAgain() {
        val hidden = HiddenMark(Box(2048f, 1024f, 1000f, 1000f), HideStyle.Solid, Color.BLACK)
        val text = TextMark("Hi", 500f, 500f, 400f, Color.WHITE)
        val marked = EditDocument(marks = listOf(hidden, text))
        val copy = repository.saveCopy(repository.open(insertImage()), marked).uri.also(created::add)
        assertEquals(Color.BLACK, middleOf(copy))

        // A new store reads the edit from its file.
        val restarted = EditRepository(context, files, EditStore(history))
        val reopened = restarted.open(copy)
        assertEquals(marked, reopened.document)
        restarted.overwrite(reopened, marked.copy(marks = listOf(text)))
        assertEquals(Color.RED, middleOf(copy))
    }

    private fun middleOf(uri: Uri) = context.contentResolver.openInputStream(uri)!!
        .use(BitmapFactory::decodeStream).getPixel(100, 50)

    @Test
    fun overwrittenImagesCanBeRestoredExactly() {
        val image = insertImage()
        val before = bytesOf(image)
        repository.overwrite(repository.open(image), leftHalf)
        assertEquals(PixelSize(100, 100), sizeOf(image))

        repository.overwrite(repository.open(image), turned)
        assertEquals(PixelSize(100, 200), sizeOf(image))

        val edited = repository.open(image)
        assertTrue(edited.canRevert)
        repository.revert(edited)
        assertArrayEquals(before, bytesOf(image))
        assertNull(repository.open(image).record)
        assertEquals(0, File(history, "originals").list()!!.size)
    }

    @Test
    fun originalsOfDeletedPhotosCanBeCleared() {
        val (kept, deleted) = List(2) { insertImage() }
        for (image in listOf(kept, deleted)) repository.overwrite(repository.open(image), leftHalf)
        assertEquals(0, repository.keptOriginals().unusedCount)

        context.contentResolver.delete(deleted, null, null)
        created.remove(deleted)
        val originals = repository.keptOriginals()
        assertEquals(2, originals.count)
        assertEquals(1, originals.unusedCount)
        assertEquals(originals.bytes, originals.unusedBytes * 2)

        repository.deleteOriginals(onlyUnused = true)
        assertEquals(1, repository.keptOriginals().count)
        assertTrue(repository.open(kept).canRevert)

        repository.deleteOriginals(onlyUnused = false)
        assertEquals(0, repository.keptOriginals().count)
        // The edited photo is still there, as a flat image.
        assertEquals(PixelSize(100, 100), repository.open(kept).preview.fullSize)
        assertNull(repository.open(kept).record)
    }

    private fun sizeOf(uri: Uri): PixelSize {
        // A new history doesn't know the edit, so this sees the file as it is.
        val plain = EditRepository(context, files, EditStore(File(history, "none")))
        return plain.open(uri).preview.fullSize
    }

    private fun bytesOf(uri: Uri) = files.openOriginal(uri).stream.use { it.readBytes() }

    private fun insertImage(): Uri {
        val file = File.createTempFile("test", null, context.cacheDir)
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val name = "galleon-test-${System.nanoTime()}.png"
        return files.insert(file, name, "image/png", "Pictures/GalleonTest/").uri
            .also(created::add)
            .also { file.delete() }
    }
}
