package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Tests that the mock fixture `tools/fixtures/mock_recording.json` decodes as a recording and uses
 * the app's units, components, clocks and limits.
 */
class MockFixtureTest {
    // The path is relative to the module directory.
    private val recording = RecordingJson.decode(File("../tools/fixtures/mock_recording.json").readText())

    @Test
    fun theMockFixtureDecodes() {
        assertEquals("MOCK", recording.device.manufacturer)
        assertEquals(listOf(131, 131, 66), recording.streams.map { it.timestampsNs.size })
        assertEquals(emptyList<String>(), recording.missingStreams)
    }

    @Test
    fun theMockFixtureHasTheAppsUnitsComponentsClocksAndLimits() {
        assertEquals(MotionStream.entries.map { it.id }, recording.streams.map { it.stream })
        for (stream in recording.streams) {
            val motionStream = MotionStream.entries.single { it.id == stream.stream }
            assertEquals(motionStream.unit, stream.unit)
            assertEquals(motionStream.components, stream.components)
        }
        assertEquals(TimeBase.of(recording.timeBase.keyClockOffsetNs), recording.timeBase)
        assertEquals(RecordingBuilder.PRE_ROLL_MS * 1_000_000, recording.preRollNs)
        assertEquals(RecordingBuilder.TAIL_MS * 1_000_000, recording.tailNs)
    }
}
