package io.github.first_uninteresting_username.galleon.edit

import android.util.Log
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Keeps edits that aren't saved yet, in case Android closes the app in the background. With many
 * drawings they are too large for the state that Android itself keeps. All functions block.
 */
class Drafts<T : Any>(private val directory: File, private val serializer: KSerializer<T>) {
    fun newName() = UUID.randomUUID().toString()

    @Synchronized
    fun save(name: String, history: T) {
        try {
            directory.mkdirs()
            val temporary = File(directory, "$name.new")
            temporary.writeText(Json.encodeToString(serializer, history))
            temporary.renameTo(File(directory, name))
        } catch (error: IOException) {
            // Such as a full disk. Editing works without a draft.
            Log.w("Galleon", "Can't keep a draft", error)
        }
    }

    @Synchronized
    fun load(name: String): T? = try {
        Json.decodeFromString(serializer, File(directory, name).readText())
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    @Synchronized
    fun delete(name: String) {
        File(directory, name).delete()
    }

    /** Removes drafts of editors that were swiped away, which can't be reopened. */
    @Synchronized
    fun deleteOld() {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        directory.listFiles()?.filter { it.lastModified() < limit }?.forEach(File::delete)
    }
}
