package io.github.first_uninteresting_username.galleon.edit

import io.github.first_uninteresting_username.galleon.editor.EditDocument
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** How a file saved by Galleon was made, so that the edit can be reopened. */
@Serializable
data class EditRecord(
    /** Identifies the edited file, together with how it was when saved. */
    val key: String,
    val name: String,
    val size: Long,
    val modifiedAt: Long,
    val document: EditDocument,
    /** The unedited image: a file kept by [EditStore], or else a URI and its expected size. */
    val original: String? = null,
    val sourceUri: String? = null,
    val sourceSize: Long = 0,
    /** Whether [original] is what the edited file used to contain. */
    val isOverwritten: Boolean = false,
    /** False while the file is written. If it stays false, the file may be damaged. */
    val isComplete: Boolean = true,
)

/** Keeps edit records and unedited originals in [directory]. Uninstalling the app deletes both. */
class EditStore(private val directory: File) {
    private val index = File(directory, "edits.json")
    private val originals = File(directory, "originals")
    private val json = Json {
        // Also writes the version of each document.
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private var records = read()

    /** Null if the file was not saved by Galleon, or has been changed by another app since. */
    @Synchronized
    fun find(key: String, name: String, size: Long, modifiedAt: Long): EditRecord? =
        records.find { it.key == key && (it.size == size || !it.isComplete) }
            // MediaStore can give a file a new ID, such as after its data is cleared.
            ?: records.find { it.name == name && it.size == size && it.modifiedAt == modifiedAt }
                ?.let { moved -> moved.copy(key = key).also { write(records - moved + it) } }

    /** Adds [record] in place of any other for the same file. */
    @Synchronized
    fun put(record: EditRecord) = write(records.filter { it.key != record.key } + record)

    @Synchronized
    fun remove(record: EditRecord) = remove(setOf(record))

    @Synchronized
    fun remove(unwanted: Set<EditRecord>) = write(records - unwanted)

    /** The records that need an original kept here, by its name. */
    @Synchronized
    fun recordsByOriginal(): Map<String, List<EditRecord>> =
        records.filter { it.original != null }.groupBy { checkNotNull(it.original) }

    /** Keeps the contents of [stream] until no record refers to them. */
    fun addOriginal(stream: InputStream): String {
        val name = UUID.randomUUID().toString()
        originals.mkdirs()
        val file = originalFile(name)
        try {
            file.outputStream().use {
                stream.copyTo(it)
                it.fd.sync()
            }
        } catch (error: IOException) {
            file.delete()
            throw error
        }
        return name
    }

    fun originalFile(name: String) = File(originals, name)

    private fun read(): List<EditRecord> {
        if (!index.exists()) return emptyList()
        return try {
            json.decodeFromString(index.readText())
        } catch (_: SerializationException) {
            // Set aside instead of overwritten, because the originals may still be needed.
            index.renameTo(File(directory, "edits-damaged-${System.currentTimeMillis()}.json"))
            emptyList()
        }
    }

    private fun write(new: List<EditRecord>) {
        directory.mkdirs()
        val temporary = File(directory, "edits.json.new")
        temporary.outputStream().use {
            it.write(json.encodeToString(new).encodeToByteArray())
            it.fd.sync()
        }
        if (!temporary.renameTo(index)) throw IOException("Can't update the edit history")
        val unused = records.mapNotNull(EditRecord::original) - new.mapNotNull(EditRecord::original).toSet()
        records = new
        unused.forEach { originalFile(it).delete() }
    }
}
