package sapienz.allison.disclab.evaluation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.ReleaseResult
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.network.ServerTimings
import sapienz.allison.disclab.network.ThrowResult

/** Tests [Comparison]'s order of a run and its flight check on mock results. */
class ComparisonTest {
    /** Returns a mock result computed on [tier] in [totalMs], with the landing [landingYM] to the left and the disc's spin [spinRadS]. */
    private fun result(tier: String = "edge", totalMs: Double = 5.72, landingYM: Double = 2.492, spinRadS: Double = -62.0) = ThrowResult(
        apiVersion = 1,
        throwId = "t1",
        tier = tier,
        release = ReleaseResult(
            alpha = 0.0,
            peakSpeedMps = 4.37,
            virtualSpeedMps = 21.247,
            directionVsAimDeg = 8.0,
            launchAngleDeg = 14.0,
            bankVsGripDeg = -21.5,
            discLaunchAngleDeg = 5.6,
            discBankDeg = -10.75,
            spinRadS = spinRadS,
        ),
        flight = FlightResult(
            distanceM = 17.906,
            flightTimeS = 1.0557,
            maxHeightM = 1.912,
            samples = listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(1.0557, 17.732, landingYM, 0.0)),
        ),
        timings = ServerTimings(motionMs = 3.73, flightMs = 0.8, totalMs = totalMs),
    )

    @Test
    fun aRunWarmsEachTierOutsideTheSampleThenSendsTenPairsAlternatingWhichGoesFirst() {
        val plan = Comparison.schedule(afterIdle = false)

        assertEquals(22, plan.size)
        assertEquals(
            listOf(
                PlannedRequest(Route.EDGE, null, null, RunState.WARMUP),
                PlannedRequest(Route.CLOUD, null, null, RunState.WARMUP),
            ),
            plan.take(2),
        )
        val pairs = plan.drop(2)
        assertTrue(pairs.all { it.state == RunState.WARM })
        assertEquals((1..10).flatMap { listOf(it, it) }, pairs.map { it.pair })
        assertEquals(List(10) { listOf(1, 2) }.flatten(), pairs.map { it.order })
        val firsts = pairs.filter { it.order == 1 }.map { it.route }
        assertEquals((1..10).map { if (it % 2 == 1) Route.EDGE else Route.CLOUD }, firsts)
        for (pair in 1..10) {
            assertEquals("pair $pair", setOf(Route.EDGE, Route.CLOUD), pairs.filter { it.pair == pair }.map { it.route }.toSet())
        }
        assertEquals(10, pairs.count { it.route == Route.EDGE })
    }

    @Test
    fun afterAnIdlePeriodTheRunStartsWithOneCloudRequestOutsideTheSample() {
        val plan = Comparison.schedule(afterIdle = true)

        assertEquals(PlannedRequest(Route.CLOUD, null, null, RunState.AFTER_IDLE), plan.first())
        assertEquals(Comparison.schedule(afterIdle = false), plan.drop(1))
        assertEquals(listOf(Route.EDGE, Route.CLOUD), Comparison.pairRoutes(3))
        assertEquals(listOf(Route.CLOUD, Route.EDGE), Comparison.pairRoutes(4))
        assertEquals(6, Comparison.schedule(afterIdle = false, pairs = 2).size)
    }

    @Test
    fun theSameFlightLeavesOutTheTierAndTheTimingsButNoPositionOrReleaseFigure() {
        val edge = result()

        assertTrue(Comparison.sameFlight(edge, result(tier = "cloud", totalMs = 11.0)))
        assertFalse(Comparison.sameFlight(edge, result(landingYM = 2.493)))
        assertFalse(Comparison.sameFlight(edge, result(spinRadS = -61.9)))
        assertFalse(Comparison.sameFlight(edge, result().copy(throwId = "t2")))
    }

    @Test
    fun aDifferenceInTheLastDigitsIsTheSameFlightButOneOfAMicrometerIsNot() {
        val edge = result()

        assertTrue(Comparison.sameFlight(edge, result(tier = "cloud", landingYM = 2.492 + 2.1e-14, spinRadS = -62.0 - 1.4e-14)))
        assertFalse(Comparison.sameFlight(edge, result(landingYM = 2.492 + 1e-6)))
        assertFalse(Comparison.sameFlight(edge, result(spinRadS = -62.0 + 1e-6)))
        val shorter = result().let { it.copy(flight = it.flight.copy(samples = it.flight.samples.drop(1))) }
        assertFalse(Comparison.sameFlight(edge, shorter))
    }

    @Test
    fun theLandingGapIsTheHorizontalDistanceBetweenTheLastSamples() {
        assertEquals(0.0, Comparison.landingGapM(result(), result(tier = "cloud")), 0.0)
        assertEquals(0.5, Comparison.landingGapM(result(landingYM = 2.0), result(landingYM = 2.5)), 1e-12)
    }
}
