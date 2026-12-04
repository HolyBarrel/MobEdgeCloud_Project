package sapienz.allison.disclab.calibration

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sapienz.allison.disclab.capture.RotationSample
import kotlin.math.cos
import kotlin.math.sin

/** Tests [GripTracker] and [GripReference] on synthetic orientations; the samples are mocks, 10 ms apart. */
class GripTest {
    private val tolerance = 1e-4

    /** Returns a tracker fed with the samples [poseAt] gives every 10 ms from [fromMs] through [toMs]. */
    private fun GripTracker.feed(fromMs: Long, toMs: Long, poseAt: (Long) -> RotationSample): GripTracker {
        for (t in fromMs..toMs step 10) add(poseAt(t))
        return this
    }

    /** Returns the grip a confirm takes, and fails when a confirm takes none. */
    private fun GripTracker.confirmed(): GripReference = confirm() ?: throw AssertionError("a confirm takes no grip")

    @Test
    fun aSteadyGripIsReadyAndConfirmsItsDiscUpAxis() {
        val tracker = GripTracker().feed(0, 500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        val grip = tracker.confirmed()
        val tilt = Math.toRadians(35.0)
        assertArrayEquals(doubleArrayOf(0.0, sin(tilt), cos(tilt)), grip.discUp, tolerance)
        assertEquals(35.0, grip.screenTiltDeg, tolerance)
        assertEquals(500_000_000L, grip.takenAtNs)
    }

    @Test
    fun aPhoneLyingFlatHasTheScreenInTheDiscsPlane() {
        val grip = GripTracker().feed(0, 500) { RotationSample(it * 1_000_000, 0f, 0f, 0f, 1f) }.confirmed()

        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0), grip.discUp, tolerance)
        assertEquals(0.0, grip.screenTiltDeg, tolerance)
    }

    @Test
    fun anUprightPhoneHasTheScreenAcrossTheDiscsPlane() {
        val grip = GripTracker().feed(0, 500) { mockOrientation(tiltDeg = 90.0, timeMs = it) }.confirmed()

        assertArrayEquals(doubleArrayOf(0.0, 1.0, 0.0), grip.discUp, tolerance)
        assertEquals(90.0, grip.screenTiltDeg, tolerance)
    }

    @Test
    fun turningAboutTheVerticalKeepsTheGripSteady() {
        // Turns the phone 10 degrees about the vertical across the window.
        val tracker = GripTracker().feed(0, 500) { mockOrientation(tiltDeg = 35.0, yawDeg = it / 50.0, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(35.0, tracker.confirmed().screenTiltDeg, tolerance)
    }

    @Test
    fun aTiltThatWandersPastTheLimitIsUnsteady() {
        // Tilts the phone 1 degree per 50 ms.
        val tracker = GripTracker().feed(0, 1000) { mockOrientation(tiltDeg = it / 50.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aSteadyGripIsNotReadyBeforeTheWindowIsCovered() {
        val tracker = GripTracker()

        assertEquals(StepStatus.WAITING, tracker.status)
        tracker.feed(0, 390) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aConfirmShortlyAfterAJoltTakesTheLastSteadyGrip() {
        val tracker = GripTracker()
            .feed(0, 500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
            .feed(510, 900) { mockOrientation(tiltDeg = 50.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertEquals(35.0, tracker.confirmed().screenTiltDeg, tolerance)
    }

    @Test
    fun aConfirmLongAfterTheLastSteadyGripIsRejected() {
        val tracker = GripTracker()
            .feed(0, 500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
            .feed(510, 1010) { mockOrientation(tiltDeg = if (it % 20 == 0L) 45.0 else 55.0, timeMs = it) }

        assertNull(tracker.confirm())
    }

    @Test
    fun aQuaternionWithTheOppositeSignIsTheSameOrientation() {
        val tracker = GripTracker().feed(0, 500) {
            val q = mockOrientation(tiltDeg = 35.0, timeMs = it)
            if (it % 20 == 0L) q else RotationSample(q.timeNs, -q.x, -q.y, -q.z, -q.w)
        }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(35.0, tracker.confirmed().screenTiltDeg, tolerance)
    }

    @Test
    fun aSharedQuaternionGivesTheBackendsDiscUpAxis() {
        // The same quaternion and axis are checked in backend/tests/test_release.py.
        val grip = GripTracker().feed(0, 500) { RotationSample(it * 1_000_000, 0.586824f, -0.492404f, -0.219846f, 0.604023f) }
            .confirmed()

        assertArrayEquals(doubleArrayOf(0.336825, 0.925416, -0.173648), grip.discUp, 1e-5)
    }

    @Test
    fun aSteadyGripAveragesItsSamplesWhateverTheirSign() {
        // Alternates the tilt 0.5 degrees either side of 35 and negates the quaternions at 35.5 degrees.
        val tracker = GripTracker().feed(0, 500) {
            if (it % 20 == 0L) {
                mockOrientation(tiltDeg = 34.5, timeMs = it)
            } else {
                val q = mockOrientation(tiltDeg = 35.5, timeMs = it)
                RotationSample(q.timeNs, -q.x, -q.y, -q.z, -q.w)
            }
        }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(35.0, tracker.confirmed().screenTiltDeg, 0.05)
    }

    @Test
    fun aZeroOrNonFiniteSampleIsIgnored() {
        val tracker = GripTracker().feed(0, 500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }

        tracker.add(RotationSample(510_000_000, 0f, 0f, 0f, 0f))
        tracker.add(RotationSample(520_000_000, Float.NaN, 0f, 0f, 1f))

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(35.0, tracker.confirmed().screenTiltDeg, tolerance)
    }
}
