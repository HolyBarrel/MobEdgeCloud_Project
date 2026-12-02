package sapienz.allison.disclab.capture

import java.io.File
import java.io.IOException

/** Storage for exported recordings. */
fun interface RecordingStore {
    /** Writes [json] to a file named [fileName] and returns the file's path; throws [IOException] on failure. */
    fun save(fileName: String, json: String): String
}

/** Writes recordings as UTF-8 files into the [FOLDER] folder of the directory that [baseDir] returns. */
class FileRecordingStore(private val baseDir: () -> File?) : RecordingStore {
    override fun save(fileName: String, json: String): String {
        val base = baseDir() ?: throw IOException("storage is unavailable")
        val folder = File(base, FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
        val file = File(folder, fileName)
        file.writeText(json)
        return file.path
    }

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
