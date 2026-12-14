package sapienz.allison.disclab.evaluation

import java.io.File
import java.io.IOException

/** Storage of the evaluation files. */
interface EvaluationLog {
    /**
     * Appends [lines] to the file named [fileName], starting a new file with [header], and returns
     * the file's path; throws [IOException] on failure.
     */
    fun append(fileName: String, header: String, lines: List<String>): String
}

/**
 * Writes the evaluation files as UTF-8 text with a line feed after each line into the
 * [EvaluationCsv.FOLDER] folder of the directory that [baseDir] returns.
 */
class FileEvaluationLog(private val baseDir: () -> File?) : EvaluationLog {
    override fun append(fileName: String, header: String, lines: List<String>): String {
        val folder = File(baseDir() ?: throw IOException("storage is unavailable"), EvaluationCsv.FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
        val file = File(folder, fileName)
        val text = buildString {
            if (!file.exists()) append(header).append('\n')
            lines.forEach { append(it).append('\n') }
        }
        file.appendText(text)
        return file.path
    }
}
