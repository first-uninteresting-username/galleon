package io.github.first_uninteresting_username.galleon.media

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only files that the test creates, which need no permission. */
@RunWith(AndroidJUnit4::class)
class ImageFilesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = ImageFiles(context)
    private val temporary = File(context.cacheDir, "image")
    private val source = File(context.cacheDir, "source")
    private val created = mutableListOf<Uri>()

    @After
    fun deleteCreatedFiles() {
        created.forEach { context.contentResolver.delete(it, null, null) }
        temporary.delete()
        source.delete()
    }

    @Test
    fun overwrittenFilesContainNoOldData() {
        writeNoise(400)
        val before = insert("DCIM/GalleonTest/")
        assertEquals("DCIM/GalleonTest/", before.folder)

        writeNoise(20)
        val contents = temporary.readBytes()
        assertTrue(contents.size < before.size)
        assertNull(files.writeRequest(before))
        val after = files.overwrite(before, temporary)

        assertArrayEquals(contents, files.openOriginal(before.uri).stream.use { it.readBytes() })
        assertEquals(contents.size.toLong(), after.size)
        assertEquals(after, files.describe(before.uri))
    }

    @Test
    fun copiesFromOtherFoldersGoToPictures() {
        writeNoise(20)
        assertEquals("Pictures/Galleon/", insert("Download/").folder)
    }

    @Test
    fun metadataSurvivesWithoutTheOldOrientation() {
        writeNoise(20, source)
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2020:02:03 04:05:06")
            setAttribute(ExifInterface.TAG_MAKE, "Galleon")
            setAttribute(ExifInterface.TAG_F_NUMBER, "1.8")
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setLatLong(48.5, -11.25)
            saveAttributes()
        }
        for (format in listOf(Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.PNG)) {
            writeNoise(20, format = format)
            source.inputStream().use { copyMetadata(it, temporary) }
            val result = ExifInterface(temporary)
            assertEquals("2020:02:03 04:05:06", result.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            assertEquals("Galleon", result.getAttribute(ExifInterface.TAG_MAKE))
            assertEquals(1.8, result.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0), 0.001)
            assertEquals(48.5, result.latLong!![0], 0.0001)
            assertEquals(-11.25, result.latLong!![1], 0.0001)
            assertEquals(0, result.rotationDegrees)
        }
    }

    @Test
    fun addingMetadataKeepsTheHdrGainMap() {
        if (Build.VERSION.SDK_INT < 34) return
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val contents = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        contents.eraseColor(Color.WHITE)
        bitmap.gainmap = Gainmap(contents).apply { setRatioMax(4f, 4f, 4f) }
        temporary.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        writeNoise(20, source)
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_MAKE, "Galleon")
            saveAttributes()
        }
        source.inputStream().use { copyMetadata(it, temporary) }

        assertEquals("Galleon", ExifInterface(temporary).getAttribute(ExifInterface.TAG_MAKE))
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(temporary))
        assertTrue(decoded.hasGainmap())
    }

    private fun insert(folder: String) =
        files.insert(temporary, "galleon-test-${System.nanoTime()}.jpg", "image/jpeg", folder)
            .also { created += it.uri }

    private fun writeNoise(
        size: Int,
        file: File = temporary,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
    ) {
        val pixels = IntArray(size * size) { Random.nextInt() or Color.BLACK }
        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(format, 95, it) }
    }
}
