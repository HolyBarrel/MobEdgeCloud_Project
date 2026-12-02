package sapienz.allison.disclab

import sapienz.allison.disclab.capture.RecordingStore
import java.io.IOException

/**
 * Mock [RecordingStore] that keeps the saved files in [files], or throws [failure] when it is set;
 * runs [onSave] at the start of each save.
 */
class FakeStore : RecordingStore {
    /** JSON text of each saved file, by file name. */
    val files = mutableMapOf<String, String>()

    /** Number of calls to [save]. */
    var saves = 0
        private set

    var failure: IOException? = null

    var onSave: () -> Unit = {}

    override fun save(fileName: String, json: String): String {
        saves++
        onSave()
        failure?.let { throw it }
        files[fileName] = json
        return "/mock/$fileName"
    }
}
