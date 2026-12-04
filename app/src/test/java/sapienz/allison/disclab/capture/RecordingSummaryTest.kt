package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.capture.MotionStream.ACCELEROMETER
import sapienz.allison.disclab.capture.MotionStream.GYROSCOPE

/** Tests [RecordingSummary] on mock samples; see [mockRecording] for the throw's times. */
class RecordingSummaryTest {
    private val ms = 1_000_000L

    private fun summaryOf(sensors: List<SensorInfo>, samples: List<StreamSamples>) =
        RecordingSummary.of(mockRecording(sensors, samples), samples, jsonBytes = 1_234)

    private fun accelerometerSummary(vararg timesNs: Long): StreamSummary {
        val samples = listOf(mockSamples(ACCELEROMETER, timesNs.toList()))
        return summaryOf(mockSensors(ACCELEROMETER), samples).streams.single()
    }

    @Test
    fun samplesAfterTheReleaseAreCountedAsTailAndNotAsHold() {
        // Every 100 ms: 5 before the press, 7 from the press to the release, 2 after it.
        val samples =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)

        val stream = summaryOf(mockSensors(ACCELEROMETER), listOf(samples)).streams.single()

        assertEquals(ACCELEROMETER, stream.stream)
        assertEquals(14, stream.samples)
        assertEquals(5, stream.beforePress)
        assertEquals(2, stream.afterRelease)
        assertEquals(10.0, stream.rateHz!!, 1e-9)
        assertTrue(stream.increasing)
    }

    @Test
    fun theRateNeedsTwoSamplesAndANonZeroSpan() {
        assertNull(accelerometerSummary().rateHz)
        assertNull(accelerometerSummary(MOCK_PRESS_NS).rateHz)
        assertNull(accelerometerSummary(MOCK_PRESS_NS, MOCK_PRESS_NS).rateHz)
        // Five samples 5 ms apart give 200 Hz.
        val fiveMsApart = LongArray(5) { MOCK_PRESS_NS + it * 5 * ms }
        assertEquals(200.0, accelerometerSummary(*fiveMsApart).rateHz!!, 1e-9)
    }

    @Test
    fun theHoldIsTheTimeFromThePressToTheRelease() {
        val summary = summaryOf(mockSensors(ACCELEROMETER), emptyList())

        assertEquals(600L, summary.heldMs)
        assertEquals(500L, summary.preRollLimitMs)
        assertEquals(200L, summary.tailLimitMs)
    }

    @Test
    fun thePreRollAndTheTailAreTheSpansOutsideTheHold() {
        // Every 100 ms from 500 ms before the press to 200 ms after the release.
        val samples =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)
        val whole = summaryOf(mockSensors(ACCELEROMETER), listOf(samples)).streams.single()
        val holdOnly = accelerometerSummary(MOCK_PRESS_NS + 10 * ms, MOCK_RELEASE_NS - 10 * ms)
        val empty = accelerometerSummary()

        assertEquals(500.0, whole.preRollMs, 1e-9)
        assertEquals(200.0, whole.tailMs, 1e-9)
        assertEquals(0.0, holdOnly.preRollMs, 0.0)
        assertEquals(0.0, holdOnly.tailMs, 0.0)
        assertEquals(0.0, empty.preRollMs, 0.0)
        assertEquals(0.0, empty.tailMs, 0.0)
    }

    @Test
    fun theLargestGapIsTheLongestTimeBetweenTwoSamples() {
        // Gaps of 5, 5, 20 and 5 ms.
        val stream = accelerometerSummary(
            MOCK_PRESS_NS,
            MOCK_PRESS_NS + 5 * ms,
            MOCK_PRESS_NS + 10 * ms,
            MOCK_PRESS_NS + 30 * ms,
            MOCK_PRESS_NS + 35 * ms,
        )

        assertEquals(20.0, stream.maxGapMs!!, 1e-9)
        assertEquals(8.75, stream.meanGapMs!!, 1e-9)
    }

    @Test
    fun theGapsNeedTwoSamples() {
        assertNull(accelerometerSummary().maxGapMs)
        assertNull(accelerometerSummary().meanGapMs)
        assertNull(accelerometerSummary(MOCK_PRESS_NS).maxGapMs)
        assertNull(accelerometerSummary(MOCK_PRESS_NS).meanGapMs)
    }

    @Test
    fun theRequestedRateComesFromTheRequestedPeriod() {
        // The mock sensor's requested period is 5000 µs.
        assertEquals(200.0, accelerometerSummary(MOCK_PRESS_NS).requestedRateHz!!, 1e-9)
    }

    @Test
    fun repeatedOrEarlierTimestampsAreNotIncreasing() {
        assertTrue(accelerometerSummary(MOCK_PRESS_NS, MOCK_PRESS_NS + 1).increasing)
        assertFalse(accelerometerSummary(MOCK_PRESS_NS, MOCK_PRESS_NS).increasing)
        assertFalse(accelerometerSummary(MOCK_PRESS_NS + 2, MOCK_PRESS_NS + 1, MOCK_PRESS_NS + 3).increasing)
    }

    @Test
    fun thePressAndTheReleaseAreInsideWhenEveryStreamSpansThem() {
        val sensors = mockSensors(ACCELEROMETER, GYROSCOPE)
        val accelerometer =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)
        val gyroscope = mockSamples(GYROSCOPE, MOCK_PRESS_NS, MOCK_RELEASE_NS, 100 * ms)

        assertTrue(summaryOf(sensors, listOf(accelerometer, gyroscope)).pressAndReleaseInsideEveryStream)
    }

    @Test
    fun thePressIsNotInsideAStreamThatStartsAfterIt() {
        val sensors = mockSensors(ACCELEROMETER, GYROSCOPE)
        val accelerometer =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)
        val startingLate = mockSamples(GYROSCOPE, MOCK_PRESS_NS + 100 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)

        assertFalse(summaryOf(sensors, listOf(accelerometer, startingLate)).pressAndReleaseInsideEveryStream)
    }

    @Test
    fun theReleaseIsNotInsideAStreamThatEndsBeforeItOrIsEmpty() {
        val sensors = mockSensors(ACCELEROMETER, GYROSCOPE)
        val accelerometer =
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 100 * ms)
        val endingEarly = mockSamples(GYROSCOPE, MOCK_PRESS_NS, MOCK_RELEASE_NS - 1, 100 * ms)

        assertFalse(summaryOf(sensors, listOf(accelerometer, endingEarly)).pressAndReleaseInsideEveryStream)
        assertFalse(summaryOf(sensors, listOf(accelerometer)).pressAndReleaseInsideEveryStream)
        assertFalse(summaryOf(mockSensors(), emptyList()).pressAndReleaseInsideEveryStream)
    }

    @Test
    fun theRecordingsFiguresAndTheDeliveryLagsAreCopied() {
        val samples = listOf(mockSamples(ACCELEROMETER, listOf(MOCK_PRESS_NS, MOCK_RELEASE_NS), dropped = 2))

        val summary = summaryOf(mockSensors(ACCELEROMETER), samples)

        assertEquals("00000000-0000-4000-8000-000000000001", summary.recordingId)
        assertEquals(2, summary.formatVersion)
        assertEquals(1_234, summary.jsonBytes)
        assertEquals(7_000L, summary.keyClockOffsetMs)
        assertEquals(2.0, summary.streams.single().meanLagMs!!, 0.0)
        assertEquals(4.0, summary.streams.single().maxLagMs!!, 0.0)
        assertEquals(2, summary.streams.single().dropped)
    }

    @Test
    fun theSummarySaysWhichCalibrationStepsTheRecordingHolds() {
        val samples = listOf(mockSamples(ACCELEROMETER, listOf(MOCK_PRESS_NS, MOCK_RELEASE_NS)))
        val none = RecordingSummary.of(mockRecording(mockSensors(ACCELEROMETER), samples), samples, 0)
        val aimOnly = RecordingSummary.of(
            mockRecording(mockSensors(ACCELEROMETER), samples, MOCK_CALIBRATION.copy(grip = null)),
            samples,
            0,
        )
        val both = RecordingSummary.of(mockRecording(mockSensors(ACCELEROMETER), samples, MOCK_CALIBRATION), samples, 0)

        assertEquals(false to false, none.hasAim to none.hasGrip)
        assertEquals(true to false, aimOnly.hasAim to aimOnly.hasGrip)
        assertEquals(true to true, both.hasAim to both.hasGrip)
    }
}
