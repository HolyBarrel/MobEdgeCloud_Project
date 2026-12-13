package sapienz.allison.disclab.saves

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * A save kept on the phone until the cloud has it: the throw [throwId], the save [body] sent
 * verbatim, the time [queuedAtMs] in ms since the Unix epoch when it was kept, and the [error] that
 * ended it for good, null while it waits to be sent.
 */
@Serializable
data class StoredSave(val throwId: String, val body: String, val queuedAtMs: Long, val error: String? = null)

/** Keeps the saves that the cloud doesn't have yet, across app restarts. */
interface SaveStore {
    /** Returns every kept save, the oldest first; a save that can't be read is left out. */
    fun all(): List<StoredSave>

    /** Keeps [save] in place of a kept save of its throw ID; throws [IOException] when it can't be written. */
    fun put(save: StoredSave)

    /** Removes the save of [throwId]; throws [IOException] when it can't be removed. */
    fun remove(throwId: String)
}

/**
 * [SaveStore] with one JSON file per save in [dir], which lies in the app's no-backup files. A put
 * writes a file beside the save's file, synced to the disk, and renames it over that file.
 */
class FileSaveStore(private val dir: File) : SaveStore {
    override fun all(): List<StoredSave> {
        val files = dir.listFiles { file -> file.name.endsWith(SUFFIX) } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                json.decodeFromString(StoredSave.serializer(), file.readText())
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }.sortedWith(compareBy({ it.queuedAtMs }, { it.throwId }))
    }

    override fun put(save: StoredSave) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("the folder ${dir.name} can't be made")
        val file = fileOf(save.throwId)
        val partial = File(dir, file.name + ".tmp")
        FileOutputStream(partial).use { out ->
            out.write(json.encodeToString(StoredSave.serializer(), save).encodeToByteArray())
            out.fd.sync()
        }
        if (!partial.renameTo(file)) {
            file.delete()
            if (!partial.renameTo(file)) throw IOException("the save file ${file.name} can't be replaced")
        }
    }

    override fun remove(throwId: String) {
        val file = fileOf(throwId)
        if (file.exists() && !file.delete()) throw IOException("the save file ${file.name} can't be removed")
    }

    /** Returns the file of the save of [throwId], named after its letters, digits and hyphens. */
    private fun fileOf(throwId: String) =
        File(dir, throwId.filter { it.isLetterOrDigit() || it == '-' }.take(MAX_NAME_CHARS).ifEmpty { "save" } + SUFFIX)

    private companion object {
        /** Ending of a save file's name. */
        const val SUFFIX = ".json"

        /** Longest part of a throw ID in characters that a file name keeps. */
        const val MAX_NAME_CHARS = 100

        val json = Json { ignoreUnknownKeys = true }
    }
}
