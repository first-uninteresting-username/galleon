package io.github.first_uninteresting_username.galleon.edit

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.net.toUri
import io.github.first_uninteresting_username.galleon.editor.EditDocument
import io.github.first_uninteresting_username.galleon.editor.OutputFormat
import io.github.first_uninteresting_username.galleon.editor.PixelSize
import io.github.first_uninteresting_username.galleon.editor.Preview
import io.github.first_uninteresting_username.galleon.editor.loadPreview
import io.github.first_uninteresting_username.galleon.editor.render
import io.github.first_uninteresting_username.galleon.media.ImageFile
import io.github.first_uninteresting_username.galleon.media.ImageFiles
import io.github.first_uninteresting_username.galleon.media.OpenedImage
import io.github.first_uninteresting_username.galleon.media.copyMetadata
import java.io.File
import java.io.IOException

/** An image opened for editing. */
class EditSession(
    val file: ImageFile,
    /** How [file] was made, if its edit can be continued. */
    val record: EditRecord?,
    /** The unedited image. */
    val preview: Preview,
    /** The type that [file] itself has, or null if it can't be written. */
    val overwriteFormat: OutputFormat?,
) {
    val document get() = record?.document ?: EditDocument()
    val canRevert get() = record?.isOverwritten == true && overwriteFormat != null
}

class SavedEdit(val uri: Uri, val lostHdr: Boolean, val mayLackLocation: Boolean)

/** The unedited images that Galleon keeps for reverting and re-editing. */
data class KeptOriginals(
    val count: Int,
    val bytes: Long,
    /** Those whose edited photos all seem to be deleted. */
    val unusedCount: Int,
    val unusedBytes: Long,
)

/** Opens images with their earlier edits and saves new ones. All functions block. */
class EditRepository(
    private val context: Context,
    private val files: ImageFiles,
    private val store: EditStore,
) {
    fun open(uri: Uri): EditSession {
        val file = files.describe(uri)
        val record = store.find(file.key, file.name, file.size, file.modifiedAt)
            ?.takeIf(::isOriginalAvailable)
        val preview = loadPreview(record?.let(::sourceOf) ?: sourceOf(uri))
        val mimeType = if (record == null) preview.mimeType else mimeTypeOf(file, preview)
        return EditSession(
            file = file,
            record = record,
            preview = preview,
            overwriteFormat = OutputFormat.entries
                .find { it.mimeType == mimeType }
                ?.takeIf { files.canBecomeWritable(file) },
        )
    }

    fun saveCopy(session: EditSession, document: EditDocument): SavedEdit =
        withRendered(session, document, format = null) { rendered, format, lostHdr, lacksLocation ->
            val name = session.file.name.substringBeforeLast('.').removeSuffix(SUFFIX) + SUFFIX
            val copy = files.insert(
                rendered,
                "$name.${format.extension}",
                format.mimeType,
                session.file.folder,
            )
            val old = session.record
            val record = recordOf(copy, document)
            store.put(
                when {
                    old != null -> record.copy(
                        original = old.original,
                        sourceUri = old.sourceUri,
                        sourceSize = old.sourceSize,
                    )
                    files.isReadableLater(session.file) -> record.copy(
                        sourceUri = session.file.key,
                        sourceSize = session.file.size,
                    )
                    else -> record.copy(original = keepOriginal(session))
                },
            )
            SavedEdit(copy.uri, lostHdr, lacksLocation)
        }

    /** Needs write access to the file. */
    fun overwrite(session: EditSession, document: EditDocument): SavedEdit {
        if (document == EditDocument() && session.canRevert) return revert(session)
        val format = checkNotNull(session.overwriteFormat)
        return withRendered(session, document, format) { rendered, _, lostHdr, lacksLocation ->
            val old = session.record
            val record = recordOf(session.file, document).copy(
                // A copy made by Galleon already has its original elsewhere.
                original = if (old == null) keepOriginal(session) else old.original,
                sourceUri = old?.sourceUri,
                sourceSize = old?.sourceSize ?: 0,
                isOverwritten = old == null || old.isOverwritten,
                isComplete = false,
            )
            store.put(record)
            val written = files.overwrite(session.file, rendered)
            store.put(
                record.copy(size = written.size, modifiedAt = written.modifiedAt, isComplete = true),
            )
            SavedEdit(session.file.uri, lostHdr, lacksLocation)
        }
    }

    /** Puts back exactly what the file contained before it was first overwritten. */
    fun revert(session: EditSession): SavedEdit {
        val record = checkNotNull(session.record)
        val interrupted = record.copy(key = session.file.key, isComplete = false)
        store.put(interrupted)
        files.overwrite(session.file, store.originalFile(checkNotNull(record.original)))
        store.remove(interrupted)
        return SavedEdit(session.file.uri, lostHdr = false, mayLackLocation = false)
    }

    fun keptOriginals(): KeptOriginals {
        val all = removableOriginals()
        val unused = all.filterValues(::isUnused)
        fun sizeOf(originals: Map<String, List<EditRecord>>) =
            originals.keys.sumOf { store.originalFile(it).length() }
        return KeptOriginals(all.size, sizeOf(all), unused.size, sizeOf(unused))
    }

    /** The edited photos stay as they are, but can't be reverted or re-edited afterwards. */
    fun deleteOriginals(onlyUnused: Boolean) {
        val originals = removableOriginals()
        val unwanted = if (onlyUnused) originals.filterValues(::isUnused) else originals
        store.remove(unwanted.values.flatten().toSet())
    }

    /** Leaves out photos damaged by an interrupted save, whose original is the only good version. */
    private fun removableOriginals() = store.recordsByOriginal().filterValues { records ->
        records.all { it.isComplete || files.isDeleted(it.key.toUri(), it.name, it.size) }
    }

    private fun isUnused(records: List<EditRecord>) =
        records.all { files.isDeleted(it.key.toUri(), it.name, it.size) }

    private fun <T> withRendered(
        session: EditSession,
        document: EditDocument,
        format: OutputFormat?,
        save: (File, OutputFormat, lostHdr: Boolean, mayLackLocation: Boolean) -> T,
    ): T {
        val temporary = File.createTempFile("edit", null, context.cacheDir)
        try {
            val source = session.record?.let(::sourceOf) ?: sourceOf(session.file.uri)
            val result = render(context, source, document, temporary, format)
            val original = openOriginal(session)
            original.stream.use { copyMetadata(it, temporary) }
            checkReadable(temporary, result.size)
            // Screenshots and other PNG files don't record a location.
            val lacksLocation = original.mayLackLocation && result.format == OutputFormat.Jpeg
            return save(temporary, result.format, result.lostHdr, lacksLocation)
        } finally {
            temporary.delete()
        }
    }

    private fun checkReadable(file: File, expected: PixelSize) {
        if (loadPreview(ImageDecoder.createSource(file)).fullSize != expected) {
            throw IOException("The saved image is damaged")
        }
    }

    private fun recordOf(file: ImageFile, document: EditDocument) = EditRecord(
        key = file.key,
        name = file.name,
        size = file.size,
        modifiedAt = file.modifiedAt,
        document = document,
    )

    private fun openOriginal(session: EditSession): OpenedImage {
        val kept = session.record?.original
        return if (kept != null) {
            OpenedImage(store.originalFile(kept).inputStream(), mayLackLocation = false)
        } else {
            files.openOriginal(session.record?.sourceUri?.toUri() ?: session.file.uri)
        }
    }

    private fun keepOriginal(session: EditSession): String =
        files.openOriginal(session.file.uri).stream.use(store::addOriginal)

    private fun isOriginalAvailable(record: EditRecord): Boolean {
        record.original?.let { return store.originalFile(it).exists() }
        return try {
            files.describe(checkNotNull(record.sourceUri).toUri()).size == record.sourceSize
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun sourceOf(record: EditRecord): ImageDecoder.Source =
        record.original?.let { ImageDecoder.createSource(store.originalFile(it)) }
            ?: sourceOf(checkNotNull(record.sourceUri).toUri())

    private fun sourceOf(uri: Uri) = ImageDecoder.createSource(context.contentResolver, uri)

    /** A copy can have another type than its original. */
    private fun mimeTypeOf(file: ImageFile, original: Preview): String = try {
        loadPreview(sourceOf(file.uri)).mimeType
    } catch (_: IOException) {
        // Damaged by an interrupted save, which never changes the type.
        original.mimeType
    }

    private companion object {
        const val SUFFIX = "-edited"
    }
}
