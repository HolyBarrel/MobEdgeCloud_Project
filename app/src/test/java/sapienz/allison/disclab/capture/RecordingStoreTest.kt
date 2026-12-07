package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Tests [FileRecordingStore] in a temporary folder, and [recordingFileName] on a mock recording. */
class RecordingStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun aRecordingIsWrittenIntoTheRecordingsFolder() {
        val store = FileRecordingStore { temporaryFolder.root }

        val path = store.save("throw.json", "{\"mock\":1}")

        val file = File(temporaryFolder.root, "recordings/throw.json")
        assertEquals(file.path, path)
        assertEquals("{\"mock\":1}", file.readText())
    }

    @Test
    fun aSecondSaveWithTheSameNameReplacesTheFile() {
        val store = FileRecordingStore { temporaryFolder.root }

        store.save("throw.json", "first")
        store.save("throw.json", "second")

        assertEquals("second", File(temporaryFolder.root, "recordings/throw.json").readText())
    }

    @Test
    fun nothingTouchesTheStorageBeforeTheFirstSave() {
        var lookups = 0
        FileRecordingStore {
            lookups++
            temporaryFolder.root
        }

        assertEquals(0, lookups)
        assertFalse(File(temporaryFolder.root, "recordings").exists())
    }

    @Test
    fun savingFailsWithoutAStorageDirectory() {
        val store = FileRecordingStore { null }

        assertThrows(IOException::class.java) { store.save("throw.json", "{}") }
    }

    @Test
    fun theNewestRecordingIsTheLastModifiedJsonFile() {
        val folder = File(temporaryFolder.root, "recordings").apply { mkdirs() }
        File(folder, "b.json").apply { writeText("older") }.setLastModified(1_000_000)
        File(folder, "a.json").apply { writeText("newer") }.setLastModified(2_000_000)
        File(folder, "c.png").apply { writeText("newest, but no recording") }.setLastModified(3_000_000)

        assertEquals("newer", FileRecordingStore { temporaryFolder.root }.newest())
    }

    @Test
    fun readingTheNewestFailsWithoutARecordingOrAStorageDirectory() {
        assertThrows(IOException::class.java) { FileRecordingStore { temporaryFolder.root }.newest() }
        assertThrows(IOException::class.java) { FileRecordingStore { null }.newest() }
    }

    @Test
    fun theFileNameHasTheCreationTimeAndTheStartOfTheId() {
        val recording = mockRecording(mockSensors(MotionStream.ACCELEROMETER), emptyList()).copy(
            recordingId = "e6ce3437-0000-4000-8000-000000000001",
            createdAtUtc = "2026-11-30T18:06:25.123Z",
        )

        assertEquals("throw-20261130T180625123Z-e6ce3437.json", recordingFileName(recording))
    }
}
