package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sapienz.allison.disclab.capture.MotionStream.ACCELEROMETER

/** Tests [SampleRouter] on mock accelerometer samples taken every 10 ms; test times are in ms. */
class SampleRouterTest {
    private val ms = 1_000_000L

    private val router = SampleRouter(listOf(ACCELEROMETER)).apply { start() }

    /**
     * Adds a sample every 10 ms from [fromMs] to [toMs], both included, with value x equal to its
     * time in ms, each delivered [lagMs] after it was taken.
     */
    private fun addSamples(fromMs: Long, toMs: Long, lagMs: Long = 0) {
        for (timeMs in fromMs..toMs step 10) {
            router.add(ACCELEROMETER, timeMs * ms, floatArrayOf(timeMs.toFloat(), 0f, 9.81f), (timeMs + lagMs) * ms)
        }
    }

    /** Begins a gesture pressed at [pressMs]. */
    private fun begin(pressMs: Long) = router.beginGesture(pressMs * ms)

    /** Finishes the gesture and returns its samples. */
    private fun finish(): StreamSamples = router.finishGesture().single()

    /** Returns the sample times in ms. */
    private fun StreamSamples.timesMs() = timestampsNs.map { it / ms }

    /** Returns the times in ms every 10 ms from [fromMs] to [toMs], both included. */
    private fun every10Ms(fromMs: Long, toMs: Long) = (fromMs..toMs step 10).toList()

    @Test
    fun theLogStartsHalfASecondBeforeThePress() {
        addSamples(10_000, 12_000)

        begin(11_900)
        val samples = finish()

        assertEquals(every10Ms(11_400, 12_000), samples.timesMs())
        assertEquals(11_400f, samples.values[0])
        assertNull(samples.meanLagMs)
    }

    @Test
    fun aPressHandledLateKeepsItsPreRoll() {
        // The press at 12 000 ms is handled after the samples up to 13 000 ms have arrived.
        addSamples(10_000, 13_000)

        begin(12_000)

        assertEquals(every10Ms(11_500, 13_000), finish().timesMs())
    }

    @Test
    fun aSecondGestureHoldsNoneOfTheFirstOnesSamples() {
        addSamples(10_000, 10_500)
        begin(10_500)
        addSamples(10_510, 11_000)
        finish()
        addSamples(11_010, 13_000)

        begin(13_000)

        assertEquals(every10Ms(12_500, 13_000), finish().timesMs())
    }

    @Test
    fun aPressRightAfterAFinishKeepsItsPreRoll() {
        addSamples(10_000, 11_000)
        begin(11_000)
        addSamples(11_010, 12_000)
        finish()
        addSamples(12_010, 12_100)

        begin(12_100)

        // The pre-roll joins the end of the first gesture to the samples after its finish.
        assertEquals(every10Ms(11_600, 12_100), finish().timesMs())
    }

    @Test
    fun aDiscardClearsTheLogAndKeepsItsSamplesAsPreRoll() {
        addSamples(10_000, 11_000)
        begin(11_000)
        addSamples(11_010, 12_000)

        router.discardGesture()

        assertEquals(emptyList<Long>(), finish().timesMs())
        begin(12_000)
        assertEquals(every10Ms(11_500, 12_000), finish().timesMs())
    }

    @Test
    fun samplesTakenAfterTheStopAreCountedAndNotStored() {
        addSamples(9_000, 9_980)
        router.stop(10_000 * ms)

        // Samples at 9 990 and 10 000 ms were taken before the stop returned.
        addSamples(9_990, 10_020)
        assertEquals(2, router.eventsWhileStopped)

        router.start()
        addSamples(10_030, 10_050)
        begin(10_050)
        assertEquals(listOf(10_030L, 10_040L, 10_050L), finish().timesMs())
        assertEquals(2, router.eventsWhileStopped)
    }

    @Test
    fun theDeliveryLagsCountOnlySamplesDeliveredDuringTheGesture() {
        addSamples(10_000, 10_500, lagMs = 50)
        begin(10_500)
        addSamples(10_510, 10_600, lagMs = 8)
        finish()
        addSamples(10_610, 10_700, lagMs = 50)

        begin(10_700)
        addSamples(10_710, 10_710, lagMs = 2)
        addSamples(10_720, 10_720, lagMs = 4)
        val samples = finish()

        assertEquals(3.0, samples.meanLagMs!!, 1e-9)
        assertEquals(4.0, samples.maxLagMs!!, 1e-9)
    }
}
