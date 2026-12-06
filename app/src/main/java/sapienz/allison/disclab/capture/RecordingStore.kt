package sapienz.allison.disclab.capture

import java.io.File
import java.io.IOException

/** Storage for exported recordings. */
interface RecordingStore {
    /** Writes [json] to a file named [fileName] and returns the file's path; throws [IOException] on failure. */
    fun save(fileName: String, json: String): String

    /** Returns the text of the newest recording file; throws [IOException] when there is none or on failure. */
    fun newest(): String
}

/**
 * Writes recordings as UTF-8 files into the [FOLDER] folder of the directory that [baseDir] returns,
 * and reads the newest `.json` file there by modification time, then by name.
 */
class FileRecordingStore(private val baseDir: () -> File?) : RecordingStore {
    override fun save(fileName: String, json: String): String {
        val folder = folder()
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
        val file = File(folder, fileName)
        file.writeText(json)
        return file.path
    }

    override fun newest(): String {
        val folder = folder()
        val files = folder.listFiles { file -> file.isFile && file.name.endsWith(".json") }.orEmpty()
        val newest = files.maxWithOrNull(compareBy({ it.lastModified() }, { it.name }))
            ?: throw IOException("no recording in $folder")
        return newest.readText()
    }

    /** Returns the recordings folder; throws [IOException] when the storage is unavailable. */
    private fun folder(): File = File(baseDir() ?: throw IOException("storage is unavailable"), FOLDER)

    companion object {
        /** Name of the folder that holds the recordings. */
        const val FOLDER = "recordings"
    }
}

/**
 * Returns the file name of [recording]: "throw-", the letters and digits of its creation time, the
 * first 8 characters of its ID and ".json".
 */
fun recordingFileName(recording: ThrowRecording): String {
    val time = recording.createdAtUtc.filter { it.isLetterOrDigit() }
    val id = recording.recordingId.take(8).filter { it.isLetterOrDigit() }
    return "throw-$time-$id.json"
}
