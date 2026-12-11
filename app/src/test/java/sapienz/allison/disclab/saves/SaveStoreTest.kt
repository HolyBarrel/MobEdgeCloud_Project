package sapienz.allison.disclab.saves

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Tests [FileSaveStore] in a temporary folder. */
class SaveStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val dir get() = File(temporaryFolder.root, "pending-saves")

    @Test
    fun keptSavesAreReadBackAfterARestartTheOldestFirst() {
        FileSaveStore(dir).apply {
            put(StoredSave("b", "{\"n\":2}", queuedAtMs = 20))
            put(StoredSave("a", "{\"n\":1}", queuedAtMs = 10))
        }

        assertEquals(
            listOf(StoredSave("a", "{\"n\":1}", 10), StoredSave("b", "{\"n\":2}", 20)),
            FileSaveStore(dir).all(),
        )
    }

    @Test
    fun aPutReplacesTheSaveOfItsThrowAndARemoveDeletesIt() {
        val store = FileSaveStore(dir)
        store.put(StoredSave("a", "{}", 10))
        store.put(StoredSave("a", "{}", 10, error = "HTTP 409 conflict"))
        store.put(StoredSave("b", "{}", 20))

        store.remove("b")
        store.remove("missing")

        assertEquals(listOf(StoredSave("a", "{}", 10, error = "HTTP 409 conflict")), FileSaveStore(dir).all())
    }

    @Test
    fun aMissingFolderHoldsNothingAndAnUnreadableFileIsLeftOut() {
        assertTrue(FileSaveStore(dir).all().isEmpty())

        val store = FileSaveStore(dir)
        store.put(StoredSave("a", "{}", 10))
        File(dir, "broken.json").writeText("{not json")

        assertEquals(listOf("a"), store.all().map { it.throwId })
    }

    @Test
    fun aThrowIdBecomesAFileNameOfItsLettersDigitsAndHyphens() {
        val store = FileSaveStore(dir)
        store.put(StoredSave("../x y-1", "{}", 10))

        assertEquals(listOf("xy-1.json"), dir.list()!!.toList())
        assertEquals("../x y-1", store.all().single().throwId)
    }
}
