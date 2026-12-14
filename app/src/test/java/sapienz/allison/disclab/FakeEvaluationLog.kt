package sapienz.allison.disclab

import sapienz.allison.disclab.evaluation.EvaluationLog
import java.io.IOException

/** Mock [EvaluationLog] that keeps each file's lines in [files], header first, or throws [failure] when it is set. */
class FakeEvaluationLog : EvaluationLog {
    /** The lines of each file by file name, the header first. */
    val files = mutableMapOf<String, MutableList<String>>()

    var failure: IOException? = null

    /** The lines of the only file, without its header; empty before the first write. */
    val rows: List<String> get() = files.values.singleOrNull()?.drop(1).orEmpty()

    override fun append(fileName: String, header: String, lines: List<String>): String {
        failure?.let { throw it }
        files.getOrPut(fileName) { mutableListOf(header) } += lines
        return "/mock/evaluation/$fileName"
    }
}
