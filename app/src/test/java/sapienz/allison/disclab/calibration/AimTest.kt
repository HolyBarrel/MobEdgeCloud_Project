package sapienz.allison.disclab.calibration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sapienz.allison.disclab.capture.RotationSample

/** Tests [CameraAxis], [AimTracker] and [AimReadout] on synthetic poses; the samples are mocks, 10 ms apart. */
class AimTest {
    private val tolerance = 1e-4

    /** Returns the aim a confirm takes, and fails when a confirm takes none. */
    private fun AimTracker.confirmed(): AimReference = confirm() ?: throw AssertionError("a confirm takes no aim")

    /** Returns a tracker fed with the samples [poseAt] gives every 10 ms from [fromMs] through [toMs]. */
    private fun AimTracker.feed(fromMs: Long, toMs: Long, poseAt: (Long) -> RotationSample): AimTracker {
        for (t in fromMs..toMs step 10) add(poseAt(t))
        return this
    }

    @Test
    fun anUprightPhoneFacingTheFramesYAxisHasHeading90AndElevation0() {
        val axis = CameraAxis.of(mockPose(90.0))

        assertEquals(90.0, axis.headingDeg, tolerance)
        assertEquals(0.0, axis.elevationDeg, tolerance)
    }

    @Test
    fun theHeadingTurnsCounterClockwiseSeenFromAbove() {
        assertEquals(135.0, CameraAxis.of(mockPose(135.0)).headingDeg, tolerance)
        assertEquals(-60.0, CameraAxis.of(mockPose(-60.0)).headingDeg, tolerance)
        assertEquals(0.0, CameraAxis.of(mockPose(0.0)).headingDeg, tolerance)
    }

    @Test
    fun aTiltedCameraHasItsElevation() {
        val axis = CameraAxis.of(mockPose(45.0, elevationDeg = 20.0))

        assertEquals(45.0, axis.headingDeg, tolerance)
        assertEquals(20.0, axis.elevationDeg, tolerance)
    }

    @Test
    fun aPhoneLyingFlatPointsTheCameraStraightDown() {
        assertEquals(-90.0, CameraAxis.of(RotationSample(0, 0f, 0f, 0f, 1f)).elevationDeg, tolerance)
    }

    @Test
    fun turningThePhoneSidewaysKeepsTheCameraAxis() {
        val axis = CameraAxis.of(mockPose(30.0, elevationDeg = 5.0, rollDeg = 90.0))

        assertEquals(30.0, axis.headingDeg, tolerance)
        assertEquals(5.0, axis.elevationDeg, tolerance)
    }

    @Test
    fun aQuaternionOfAnotherLengthGivesTheSameAxis() {
        val unit = mockPose(70.0, elevationDeg = 10.0)
        val scaled = RotationSample(0, unit.x * 2, unit.y * 2, unit.z * 2, unit.w * 2)

        assertEquals(CameraAxis.of(unit).headingDeg, CameraAxis.of(scaled).headingDeg, tolerance)
        assertEquals(CameraAxis.of(unit).elevationDeg, CameraAxis.of(scaled).elevationDeg, tolerance)
    }

    @Test
    fun aSteadyUprightPhoneIsReadyAndConfirmsTheMeanHeading() {
        // Alternates the heading 0.5 degrees either side of 90.
        val tracker = AimTracker().feed(0, 500) { mockPose(if (it % 20 == 0L) 90.5 else 89.5, elevationDeg = 4.0, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        val aim = tracker.confirmed()
        assertEquals(90.0, aim.headingDeg, 0.05)
        assertEquals(4.0, aim.elevationDeg, tolerance)
        assertEquals(500_000_000L, aim.takenAtNs)
    }

    @Test
    fun aPhoneLyingFlatIsNotUprightAndCannotConfirm() {
        val tracker = AimTracker().feed(0, 1000) { RotationSample(it * 1_000_000, 0f, 0f, 0f, 1f) }

        assertEquals(StepStatus.NOT_UPRIGHT, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aCameraTiltedPastTheLimitIsNotUpright() {
        val beyond = AimTracker().feed(0, 500) { mockPose(90.0, elevationDeg = 31.0, timeMs = it) }
        val within = AimTracker().feed(0, 500) { mockPose(90.0, elevationDeg = -29.0, timeMs = it) }

        assertEquals(StepStatus.NOT_UPRIGHT, beyond.status)
        assertNull(beyond.confirm())
        assertEquals(StepStatus.READY, within.status)
    }

    @Test
    fun aPhoneThatJustBecameUprightIsStillSettling() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, elevationDeg = 60.0, timeMs = it) }
            .feed(510, 700) { mockPose(90.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aHeadingThatWandersPastTheLimitIsUnsteady() {
        // Turns the phone 2 degrees per 100 ms.
        val tracker = AimTracker().feed(0, 1000) { mockPose(90.0 + it / 50.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aSteadyPhoneIsNotReadyBeforeTheWindowIsCovered() {
        val tracker = AimTracker().feed(0, 390) { mockPose(90.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        tracker.add(mockPose(90.0, timeMs = 400))
        assertEquals(StepStatus.READY, tracker.status)
    }

    @Test
    fun aConfirmShortlyAfterAJoltTakesTheLastSteadyAim() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, timeMs = it) }
            .feed(510, 900) { mockPose(95.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        val aim = tracker.confirmed()
        assertEquals(90.0, aim.headingDeg, tolerance)
        assertEquals(500_000_000L, aim.takenAtNs)
    }

    @Test
    fun aConfirmLongAfterTheLastSteadyAimIsRejected() {
        // Alternates the heading between 95 and 100 degrees, so the phone is never steady again.
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, timeMs = it) }
            .feed(510, 1010) { mockPose(if (it % 20 == 0L) 95.0 else 100.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aShortPauseInTheSamplesKeepsASteadyPhoneReady() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, timeMs = it) }
            .feed(800, 800) { mockPose(90.0, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(800_000_000L, tracker.confirmed().takenAtNs)
    }

    @Test
    fun aGapInTheSamplesRestartsTheWindow() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, timeMs = it) }
            .feed(2_000, 2_200) { mockPose(90.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
        assertNull(tracker.confirm())
    }

    @Test
    fun aSampleThatIsNotNewerIsIgnored() {
        val tracker = AimTracker().feed(0, 500) { mockPose(90.0, timeMs = it) }

        tracker.add(mockPose(-90.0, timeMs = 500))
        tracker.add(mockPose(-90.0, timeMs = 300))

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(90.0, tracker.confirmed().headingDeg, tolerance)
    }

    @Test
    fun headingsAcrossTheHalfTurnAverageToTheHalfTurn() {
        val tracker = AimTracker().feed(0, 500) { mockPose(if (it % 20 == 0L) 179.5 else -179.5, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(0.0, wrapDegrees(tracker.confirmed().headingDeg - 180.0), 0.05)
    }

    @Test
    fun theReadoutIsTheHeadingDifferenceWithLeftPositive() {
        val aim = AimReference(headingDeg = 120.0, elevationDeg = 0.0, takenAtNs = 0)

        assertEquals(20.0, assertHeading(AimReadout.of(aim, mockPose(140.0, timeMs = 1_000))), tolerance)
        assertEquals(-35.0, assertHeading(AimReadout.of(aim, mockPose(85.0, timeMs = 1_000))), tolerance)
    }

    @Test
    fun theReadoutWrapsAcrossTheHalfTurn() {
        val aim = AimReference(headingDeg = 170.0, elevationDeg = 0.0, takenAtNs = 0)

        assertEquals(20.0, assertHeading(AimReadout.of(aim, mockPose(-170.0, timeMs = 1_000))), tolerance)
    }

    @Test
    fun theReadoutHasNoHeadingWhileThePhoneIsNotUpright() {
        val aim = AimReference(headingDeg = 120.0, elevationDeg = 0.0, takenAtNs = 0)

        assertNull(AimReadout.of(aim, mockPose(120.0, elevationDeg = 45.0, timeMs = 1_000)).headingDeg)
        assertNull(AimReadout.of(aim, RotationSample(1_000_000_000, 0f, 0f, 0f, 1f)).headingDeg)
    }

    @Test
    fun theReadoutAsksForANewAimAtTheRefreshAge() {
        val aim = AimReference(headingDeg = 120.0, elevationDeg = 0.0, takenAtNs = 2_000_000_000)
        val refreshMs = AimReadout.REFRESH_NS / 1_000_000
        val justBefore = AimReadout.of(aim, mockPose(120.0, timeMs = 2_000 + refreshMs - 1))
        val atRefresh = AimReadout.of(aim, mockPose(120.0, timeMs = 2_000 + refreshMs))

        assertEquals(refreshMs / 1_000 - 1, justBefore.ageS)
        assertEquals(false, justBefore.refreshDue)
        assertEquals(refreshMs / 1_000, atRefresh.ageS)
        assertEquals(true, atRefresh.refreshDue)
    }

    /** Returns the readout's heading, and fails when it has none. */
    private fun assertHeading(readout: AimReadout): Double = readout.headingDeg ?: throw AssertionError("the readout has no heading")

    @Test
    fun aSharedQuaternionGivesTheBackendsCameraAxis() {
        // The same quaternion and angles are checked in backend/tests/test_release.py.
        val axis = CameraAxis.of(RotationSample(0, 0.586824f, -0.492404f, -0.219846f, 0.604023f))

        assertEquals(30.0, axis.headingDeg, 1e-3)
        assertEquals(10.0, axis.elevationDeg, 1e-3)
    }

    @Test
    fun aPhoneThatSettlesAfterMovingBecomesReady() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, elevationDeg = 60.0, timeMs = it) }
            .feed(510, 910) { mockPose(120.0, timeMs = it) }

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(120.0, tracker.confirmed().headingDeg, tolerance)
    }

    @Test
    fun aHeadingJustPastTheSteadyLimitIsUnsteady() {
        // Alternates the heading 1 degree either side of 90, 2 degrees apart.
        val tracker = AimTracker().feed(0, 500) { mockPose(if (it % 20 == 0L) 91.0 else 89.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
    }

    @Test
    fun aGapJustOverOneSecondRestartsTheWindow() {
        val tracker = AimTracker()
            .feed(0, 500) { mockPose(90.0, timeMs = it) }
            .feed(1_510, 1_600) { mockPose(90.0, timeMs = it) }

        assertEquals(StepStatus.UNSTEADY, tracker.status)
    }

    @Test
    fun aZeroOrNonFiniteSampleIsIgnored() {
        val tracker = AimTracker().feed(0, 500) { mockPose(90.0, timeMs = it) }

        tracker.add(RotationSample(510_000_000, 0f, 0f, 0f, 0f))
        tracker.add(RotationSample(520_000_000, Float.NaN, 0f, 0f, 1f))

        assertEquals(StepStatus.READY, tracker.status)
        assertEquals(90.0, tracker.confirmed().headingDeg, tolerance)
    }

    @Test
    fun theReadoutStillHasAHeadingAt25DegreesElevation() {
        val aim = AimReference(headingDeg = 120.0, elevationDeg = 0.0, takenAtNs = 0)

        assertEquals(10.0, assertHeading(AimReadout.of(aim, mockPose(130.0, elevationDeg = 25.0, timeMs = 1_000))), tolerance)
    }

    @Test
    fun theReadoutAsksForANewAimAfterTwoAndAHalfMinutes() {
        val aim = AimReference(headingDeg = 120.0, elevationDeg = 0.0, takenAtNs = 0)

        assertEquals(false, AimReadout.of(aim, mockPose(120.0, timeMs = 149_999)).refreshDue)
        assertEquals(true, AimReadout.of(aim, mockPose(120.0, timeMs = 150_000)).refreshDue)
    }

    @Test
    fun wrappingKeepsAnglesInTheHalfOpenRange() {
        assertEquals(-180.0, wrapDegrees(180.0), tolerance)
        assertEquals(-180.0, wrapDegrees(-180.0), tolerance)
        assertEquals(170.0, wrapDegrees(-190.0), tolerance)
        assertEquals(10.0, wrapDegrees(370.0), tolerance)
    }
}
