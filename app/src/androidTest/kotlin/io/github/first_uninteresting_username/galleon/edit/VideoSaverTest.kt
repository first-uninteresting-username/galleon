package io.github.first_uninteresting_username.galleon.edit

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.first_uninteresting_username.galleon.editor.video.Clip
import io.github.first_uninteresting_username.galleon.editor.video.VideoDocument
import io.github.first_uninteresting_username.galleon.editor.video.VideoExporter
import io.github.first_uninteresting_username.galleon.editor.video.VideoFiles
import io.github.first_uninteresting_username.galleon.editor.video.VideoKind
import io.github.first_uninteresting_username.galleon.editor.video.VideoOutput
import io.github.first_uninteresting_username.galleon.editor.video.trim
import io.github.first_uninteresting_username.galleon.editor.video.withSpeed
import io.github.first_uninteresting_username.galleon.media.VideoLibrary
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only files that the test creates. */
@RunWith(AndroidJUnit4::class)
class VideoSaverTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val library = VideoLibrary(context)
    private val files = VideoFiles(context)
    private val directory = File(context.cacheDir, "test-video")
    private val saver = VideoSaver(context, VideoExporter(context), files, library, directory)
    private val created = mutableListOf<Uri>()
    private lateinit var original: Uri
    private lateinit var before: Set<Uri>

    @Before
    fun setUp() {
        val clip = File(context.cacheDir, "test-clip.mp4")
        instrumentation.context.assets.open("video/counter.mp4").use { from ->
            clip.outputStream().use(from::copyTo)
        }
        original = library.insert(clip, "galleon-test.mp4", "video/mp4", "DCIM/Galleon test/").also(created::add)
        clip.delete()
        before = ownFiles()
    }

    @After
    fun deleteCreatedFiles() {
        created.forEach { context.contentResolver.delete(it, null, null) }
        directory.deleteRecursively()
    }

    /** Everything in MediaStore that this app has made, including what isn't finished. */
    private fun ownFiles(): Set<Uri> = listOf(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
    ).flatMap { collection ->
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.OWNER_PACKAGE_NAME} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(context.packageName))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        context.contentResolver.query(collection, arrayOf(MediaColumns._ID), query, null)!!.use { cursor ->
            buildList { while (cursor.moveToNext()) add(Uri.withAppendedPath(collection, cursor.getString(0))) }
        }
    }.toSet()

    private fun document() = VideoDocument(clips = listOf(Clip(files.describe(original), 0)))

    private fun save(
        document: VideoDocument,
        output: VideoOutput = VideoOutput(VideoKind.H264),
        whileSaving: suspend () -> Unit = {},
    ): VideoSave.Status = runBlocking {
        withContext(Dispatchers.Main) { assertTrue(saver.start("test", document, output)) }
        whileSaving()
        withTimeout(60_000) { saver.state.first { it != null && it.status !is VideoSave.Running } }!!.status
            .also { if (it is VideoSave.Done) created += it.uri }
    }

    @Test
    fun savesNextToTheOriginal() {
        val done = save(document().trim(0, 1000, 2000)) as VideoSave.Done
        val details = library.details(done.uri)
        assertEquals("galleon-test-edited.mp4", details.name)
        assertEquals("DCIM/Galleon test/", details.folder)
        assertTrue(files.describe(done.uri).duration in 950..1060)
        assertEquals(4000L, files.describe(original).duration)
        assertEquals(1, (ownFiles() - before).size)
        assertEquals(emptyList<File>(), directory.listFiles()!!.toList())
    }

    @Test
    fun soundAndGifsGoWhereTheyBelong() {
        val short = document().trim(0, 0, 500)
        val sound = save(short, VideoOutput(VideoKind.Sound)) as VideoSave.Done
        assertEquals("Music/Galleon/", library.details(sound.uri).folder)
        val gif = save(short, VideoOutput(VideoKind.Gif)) as VideoSave.Done
        assertEquals("galleon-test-edited.gif", library.details(gif.uri).name)
    }

    @Test
    fun cancellingLeavesNothingBehind() {
        val status = save(document().withSpeed(0, 0.25f)) {
            withTimeout(30_000) { saver.state.first { (it?.status as? VideoSave.Running)?.progress ?: 0f > 0.1f } }
            withContext(Dispatchers.Main) {
                assertEquals(false, saver.start("other", document(), VideoOutput(VideoKind.H264)))
                saver.cancel()
            }
        }
        assertEquals(VideoSave.Cancelled, status)
        assertEquals(before, ownFiles())
        assertEquals(emptyList<File>(), directory.listFiles()!!.toList())
    }

    @Test
    fun failingLeavesNothingBehind() {
        val document = document()
        context.contentResolver.delete(original, null, null)
        created.remove(original)
        val remaining = ownFiles()
        assertEquals(before.size - 1, remaining.size)
        assertEquals(VideoSave.Failed(needsSpace = false), save(document))
        assertEquals(remaining, ownFiles())
        assertEquals(emptyList<File>(), directory.listFiles()!!.toList())
    }
}
