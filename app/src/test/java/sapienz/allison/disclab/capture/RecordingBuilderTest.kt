package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Test
import sapienz.allison.disclab.capture.MotionStream.ACCELEROMETER
import sapienz.allison.disclab.capture.MotionStream.GAME_ROTATION_VECTOR
import sapienz.allison.disclab.capture.MotionStream.GYROSCOPE

/** Tests [RecordingBuilder] on mock samples; see [mockRecording] for the throw's times. */
class RecordingBuilderTest {
    private val ms = 1_000_000L

    /** Mock accelerometer samples every 100 ms from 1 s before the press to 0.7 s after the release. */
    private val wideSamples =
        mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 1_000 * ms, MOCK_RELEASE_NS + 700 * ms, 100 * ms)

    @Test
    fun keyTimesAreConvertedToTheSampleClock() {
        val recording = mockRecording(mockSensors(ACCELEROMETER), listOf(wideSamples))

        assertEquals(2, recording.formatVersion)
        assertEquals(MOCK_PRESS_NS, recording.pressTimeNs)
        assertEquals(MOCK_RELEASE_NS, recording.releaseTimeNs)
        assertEquals(MOCK_OFFSET_NS, recording.timeBase.keyClockOffsetNs)
        assertEquals("ns", recording.timeBase.unit)
        assertEquals(500 * ms, recording.preRollNs)
        assertEquals(200 * ms, recording.tailNs)
        assertEquals(RecordingCalibration(aim = null, grip = null), recording.calibration)
    }

    @Test
    fun theCalibrationIsKept() {
        val recording = mockRecording(mockSensors(ACCELEROMETER), listOf(wideSamples), MOCK_CALIBRATION)

        assertEquals(MOCK_CALIBRATION, recording.calibration)
    }

    @Test
    fun theSamplesNeverMoveThePressOrTheRelease() {
        val sensors = mockSensors(ACCELEROMETER)
        val endingBeforeTheRelease =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 300 * ms, MOCK_RELEASE_NS - 250 * ms, 100 * ms)
        val startingAfterTheRelease =
            mockSamples(ACCELEROMETER, MOCK_RELEASE_NS + 30 * ms, MOCK_RELEASE_NS + 190 * ms, 40 * ms)

        val recordings = listOf(
            mockRecording(sensors, emptyList()),
            mockRecording(sensors, listOf(wideSamples)),
            mockRecording(sensors, listOf(endingBeforeTheRelease)),
            mockRecording(sensors, listOf(startingAfterTheRelease)),
        )

        for (recording in recordings) {
            assertEquals(MOCK_PRESS_NS, recording.pressTimeNs)
            assertEquals(MOCK_RELEASE_NS, recording.releaseTimeNs)
        }
    }

    @Test
    fun samplesOutsideThePreRollAndTheTailAreLeftOut() {
        val stream = mockRecording(mockSensors(ACCELEROMETER), listOf(wideSamples)).streams.single()

        // Kept from 500 ms before the press to 200 ms after the release, both ends included.
        assertEquals(MOCK_PRESS_NS - 500 * ms, stream.timestampsNs.first())
        assertEquals(MOCK_RELEASE_NS + 200 * ms, stream.timestampsNs.last())
        assertEquals(14, stream.timestampsNs.size)
        assertEquals(14, stream.values.size)
    }

    @Test
    fun keptSamplesKeepTheirValuesInComponentOrder() {
        val samples = mockSamples(GAME_ROTATION_VECTOR, MOCK_PRESS_NS - 700 * ms, MOCK_PRESS_NS, 100 * ms)

        val stream = mockRecording(mockSensors(GAME_ROTATION_VECTOR), listOf(samples)).streams.single()

        // The first two of the eight samples are older than the pre-roll.
        assertEquals("game_rotation_vector", stream.stream)
        assertEquals("unitless", stream.unit)
        assertEquals(listOf("x", "y", "z", "w"), stream.components)
        assertEquals(listOf(2.0f, 2.1f, 2.2f, 2.3f), stream.values.first())
        assertEquals(listOf(7.0f, 7.1f, 7.2f, 7.3f), stream.values.last())
    }

    @Test
    fun missingSensorsAreListedAndHaveNoStream() {
        val recording = mockRecording(mockSensors(ACCELEROMETER), listOf(wideSamples))

        assertEquals(listOf("accelerometer"), recording.streams.map { it.stream })
        assertEquals(listOf("gyroscope", "game_rotation_vector"), recording.missingStreams)
        assertEquals(mockDetails(ACCELEROMETER), recording.streams.single().sensor)
    }

    @Test
    fun aSensorWithoutSamplesHasAnEmptyStream() {
        val recording = mockRecording(mockSensors(ACCELEROMETER, GYROSCOPE), listOf(wideSamples))

        val gyroscope = recording.streams.single { it.stream == "gyroscope" }
        assertEquals("rad/s", gyroscope.unit)
        assertEquals(emptyList<Long>(), gyroscope.timestampsNs)
        assertEquals(emptyList<List<Float?>>(), gyroscope.values)
    }

    @Test
    fun aNonFiniteValueBecomesNull() {
        val samples = StreamSamples(
            stream = ACCELEROMETER,
            timestampsNs = longArrayOf(MOCK_PRESS_NS, MOCK_PRESS_NS + 10 * ms),
            values = floatArrayOf(1f, Float.NaN, 3f, Float.POSITIVE_INFINITY, 5f, 6f),
            dropped = 0,
            meanLagMs = null,
            maxLagMs = null,
        )

        val stream = mockRecording(mockSensors(ACCELEROMETER), listOf(samples)).streams.single()

        assertEquals(listOf(listOf(1f, null, 3f), listOf(null, 5f, 6f)), stream.values)
    }

    @Test
    fun theDropCountIsCopied() {
        val samples = mockSamples(ACCELEROMETER, listOf(MOCK_PRESS_NS), dropped = 3)

        val stream = mockRecording(mockSensors(ACCELEROMETER), listOf(samples)).streams.single()

        assertEquals(3, stream.droppedSamples)
    }
}
