package sapienz.allison.disclab

import sapienz.allison.disclab.capture.RecordingStore
import java.io.IOException

/** Mock [RecordingStore] that keeps the saved files in [files], or throws [failure] when it is set. */
class FakeStore : RecordingStore {
    /** JSON text of each saved file, by file name. */
    val files = mutableMapOf<String, String>()

    var failure: IOException? = null

    override fun save(fileName: String, json: String): String {
        failure?.let { throw it }
        files[fileName] = json
        return "/mock/$fileName"
    }
}
