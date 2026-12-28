package io.github.first_uninteresting_username.galleon.media

import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only files that the test creates, which need no permission. */
@RunWith(AndroidJUnit4::class)
class MediaRepositoryTest {
    private val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val repository = MediaRepository(resolver)
    private val created = mutableListOf<Uri>()

    @After
    fun deleteCreatedFiles() {
        created.forEach { resolver.delete(it, null, null) }
    }

    @Test
    fun reportsChangesWhileCollected() = runBlocking {
        withTimeout(20_000) {
            val name = "galleon-test-${System.nanoTime()}.png"
            val appeared = async {
                repository.library().first { library -> library.items.any { it.name == name } }
            }
            repository.library().first()

            val uri = insertImage(name)
            val item = appeared.await().items.single { it.name == name }
            assertEquals(uri, item.uri)
            assertEquals("GalleonTest", item.albumName)
        }
    }

    @Test
    fun separatesTrashAndMarksFavorites() = runBlocking {
        withTimeout(20_000) {
            val trashed = insertImage("galleon-test-trashed-${System.nanoTime()}.png")
            val favorite = insertImage("galleon-test-favorite-${System.nanoTime()}.png")
            resolver.update(trashed, ContentValues().apply { put(Media.IS_TRASHED, 1) }, null, null)
            resolver.update(favorite, ContentValues().apply { put(Media.IS_FAVORITE, 1) }, null, null)

            val library = repository.library().first()
            assertTrue(library.trash.any { it.uri == trashed })
            assertTrue(library.items.none { it.uri == trashed })
            assertTrue(library.favorites.any { it.uri == favorite })
        }
    }

    private fun insertImage(name: String): Uri {
        val values = ContentValues().apply {
            put(Media.DISPLAY_NAME, name)
            put(Media.MIME_TYPE, "image/png")
            put(Media.RELATIVE_PATH, "Pictures/GalleonTest")
        }
        val collection = Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = checkNotNull(resolver.insert(collection, values)).also(created::add)
        checkNotNull(resolver.openOutputStream(uri)).use {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return Media.getContentUri(MediaStore.VOLUME_EXTERNAL).buildUpon()
            .appendPath(uri.lastPathSegment).build()
    }
}
