package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sapienz.allison.disclab.network.CalmFlight
import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.GroundPoint

/** Tests [Trajectory] on a mock flight of three samples 20 ms apart and a landing. */
class TrajectoryTest {
    private val trajectory = Trajectory(
        listOf(
            FlightSample(0.0, 0.0, 0.0, 1.0),
            FlightSample(0.02, 0.4, 0.1, 1.05),
            FlightSample(0.04, 0.8, 0.2, 1.08),
            FlightSample(0.05, 1.0, 0.25, 0.0),
        ),
    )

    private fun assertSample(expected: FlightSample, actual: FlightSample) {
        assertEquals(expected.timeS, actual.timeS, 1e-12)
        assertEquals(expected.xM, actual.xM, 1e-12)
        assertEquals(expected.yM, actual.yM, 1e-12)
        assertEquals(expected.zM, actual.zM, 1e-12)
    }

    @Test
    fun betweenTwoSamplesThePositionIsInterpolatedByTime() {
        assertSample(FlightSample(0.025, 0.5, 0.125, 1.0575), trajectory.positionAt(0.025))
        assertSample(FlightSample(0.045, 0.9, 0.225, 0.54), trajectory.positionAt(0.045))
    }

    @Test
    fun aFlightStoppedAtATimeEndsThereWithItsDistance() {
        val stopped = trajectory.until(0.025)

        assertEquals(0.025, stopped.endS, 0.0)
        assertSample(trajectory.positionAt(0.025), stopped.samples.last())
        assertEquals(listOf(0.0, 0.02, 0.025), stopped.samples.map { it.timeS })
        assertEquals(kotlin.math.hypot(0.5, 0.125), stopped.distanceM, 1e-12)
        assertEquals(kotlin.math.hypot(1.0, 0.25), trajectory.distanceM, 1e-12)
    }

    @Test
    fun aFlownFlightEndsAtTheBasketItHitOrAtItsLanding() {
        val flight = FlightResult(distanceM = 1.0, flightTimeS = 0.05, maxHeightM = 1.1, samples = trajectory.samples)

        assertEquals(trajectory.until(0.03).samples, flownTrajectory(flight, hitTimeS = 0.03).samples)
        assertEquals(trajectory.samples, flownTrajectory(flight, hitTimeS = null).samples)
        assertEquals(trajectory.until(0.03).distanceM, flownDistanceM(flight, hitTimeS = 0.03), 1e-12)
        assertEquals(1.0, flownDistanceM(flight, hitTimeS = null), 0.0)
    }

    @Test
    fun atASampleThePositionIsThatSample() {
        assertSample(FlightSample(0.02, 0.4, 0.1, 1.05), trajectory.positionAt(0.02))
    }

    @Test
    fun beforeTheReleaseTheDiscIsAtTheReleasePoint() {
        assertSample(FlightSample(0.0, 0.0, 0.0, 1.0), trajectory.positionAt(-1.0))
    }

    @Test
    fun afterTheLandingTheDiscStaysWhereItLanded() {
        assertEquals(0.05, trajectory.endS, 0.0)
        assertSample(FlightSample(0.05, 1.0, 0.25, 0.0), trajectory.positionAt(3.0))
    }

    @Test
    fun thePathEndsAtTheDisc() {
        val path = trajectory.pathUntil(0.025)

        assertEquals(listOf(0.0, 0.02, 0.025), path.map { it.timeS })
        assertSample(trajectory.positionAt(0.025), path.last())
        assertEquals(listOf(0.0), trajectory.pathUntil(-1.0).map { it.timeS })
    }

    @Test
    fun theFlightWithoutTheWindMovesAlongTheGroundPointByPoint() {
        val path = listOf(GroundPoint(0.0, 0.0), GroundPoint(0.5, -0.1), GroundPoint(1.0, -0.3))
        val calm = calmTrajectory(FlightResult(1.0, 0.05, 1.1, trajectory.samples, calm = CalmFlight(1.04, path)))!!

        assertEquals(0.04, calm.endS, 1e-12)
        assertSample(FlightSample(0.03, 0.75, -0.2, 0.0), calm.positionAt(0.03))
        assertEquals(3, calm.pathUntil(0.03).size)
        assertNull(calmTrajectory(FlightResult(1.0, 0.05, 1.1, trajectory.samples)))
        assertNull(calmTrajectory(FlightResult(1.0, 0.05, 1.1, trajectory.samples, calm = CalmFlight(0.0, emptyList()))))
    }
}
