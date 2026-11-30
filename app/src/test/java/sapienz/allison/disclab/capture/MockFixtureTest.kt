package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Tests that the mock fixture `tools/fixtures/mock_recording.json` decodes as a recording. */
class MockFixtureTest {
    @Test
    fun theMockFixtureDecodes() {
        // The path is relative to the module directory.
        val text = File("../tools/fixtures/mock_recording.json").readText()

        val recording = RecordingJson.decode(text)

        assertEquals("MOCK", recording.device.manufacturer)
        assertEquals(listOf(131, 131, 66), recording.streams.map { it.timestampsNs.size })
        assertEquals(emptyList<String>(), recording.missingStreams)
    }
}
