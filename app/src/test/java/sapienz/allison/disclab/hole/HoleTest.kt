package sapienz.allison.disclab.hole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.range.Trajectory
import sapienz.allison.disclab.range.ViewArea

/** Tests [Hole] on the bundled flat hole: its bounds, the way to the basket, the basket hit, the suggested power and the map's area. */
class HoleTest {
    private val hole = Hole.FLAT_55

    private fun at(xM: Double, yM: Double) = GroundPoint(xM, yM)

    /** Returns the time of the basket hit of a flight through [points] (x, y, z in m), 20 ms apart. */
    private fun hitTimeS(vararg points: Triple<Double, Double, Double>): Double? =
        hole.hitTimeS(points.mapIndexed { index, (x, y, z) -> FlightSample(index * 0.02, x, y, z) })

    @Test
    fun theEdgesOfTheRectangleAreInBounds() {
        for (point in listOf(at(-10.0, -30.0), at(90.0, 30.0), at(90.0, -30.0), at(40.0, 30.0), at(0.0, 0.0))) {
            assertTrue("$point", point in hole)
        }
        for (point in listOf(at(-10.01, 0.0), at(90.01, 0.0), at(40.0, 30.01), at(40.0, -30.01))) {
            assertFalse("$point", point in hole)
        }
    }

    @Test
    fun theHeadingPointsFromEveryLieToTheBasketPositiveToTheLeft() {
        assertEquals(0.0, hole.headingDeg(hole.teeM), 1e-12)
        assertEquals(45.0, hole.headingDeg(at(45.0, -10.0)), 1e-12)
        assertEquals(-90.0, hole.headingDeg(at(55.0, 12.0)), 1e-12)
        assertEquals(180.0, hole.headingDeg(at(70.0, 0.0)), 1e-12)
        assertEquals(55.0, hole.remainingM(hole.teeM), 1e-12)
        assertEquals(5.0, hole.remainingM(at(52.0, 4.0)), 1e-12)
    }

    @Test
    fun aDiscThatCrossesTheBasketBetweenTwoSamplesHitsItWhereItEnters() {
        // The samples lie 1 m before and 1 m behind the basket's center, both outside its radius of 0.75 m.
        assertEquals(0.02 * 0.125, hitTimeS(Triple(54.0, 0.0, 1.0), Triple(56.0, 0.0, 1.0))!!, 1e-12)
        // A crossing in the second segment counts from the release.
        assertEquals(0.02 + 0.02 * 0.125, hitTimeS(Triple(52.0, 0.0, 1.0), Triple(54.0, 0.0, 1.0), Triple(56.0, 0.0, 1.0))!!, 1e-12)
    }

    @Test
    fun aDiscThatDropsIntoTheBasketHitsItAtItsTop() {
        assertEquals(0.01, hitTimeS(Triple(55.0, 0.2, 2.0), Triple(55.0, 0.2, 1.0))!!, 1e-12)
    }

    @Test
    fun aDiscThatPassesOverUnderOrBesideTheBasketMissesIt() {
        assertNull(hitTimeS(Triple(54.0, 0.0, 1.51), Triple(56.0, 0.0, 1.51)))
        assertNull(hitTimeS(Triple(54.0, 0.0, 0.49), Triple(56.0, 0.0, 0.49)))
        assertNull(hitTimeS(Triple(54.0, 0.76, 1.0), Triple(56.0, 0.76, 1.0)))
        // It is inside the radius only while it is still above the top.
        assertNull(hitTimeS(Triple(54.0, 0.0, 3.0), Triple(56.0, 0.0, 1.3)))
        // The line of the segment crosses the basket, but the disc lands before it.
        assertNull(hitTimeS(Triple(50.0, 0.0, 1.0), Triple(53.0, 0.0, 1.0)))
    }

    @Test
    fun theRimAndTheTopAreParts() {
        assertEquals(0.01, hitTimeS(Triple(54.0, 0.75, 1.0), Triple(56.0, 0.75, 1.0))!!, 1e-9)
        assertEquals(0.0025, hitTimeS(Triple(54.0, 0.0, 1.5), Triple(56.0, 0.0, 1.5))!!, 1e-12)
    }

    @Test
    fun theSuggestedPowerChangesBeyond6And25Meters() {
        assertEquals(PowerMode.ENHANCED, Hole.suggestedPower(55.0))
        assertEquals(PowerMode.ENHANCED, Hole.suggestedPower(25.01))
        assertEquals(PowerMode.APPROACH, Hole.suggestedPower(25.0))
        assertEquals(PowerMode.APPROACH, Hole.suggestedPower(6.01))
        assertEquals(PowerMode.REALISTIC, Hole.suggestedPower(6.0))
        assertEquals(PowerMode.REALISTIC, Hole.suggestedPower(2.1))
    }

    @Test
    fun theMapHoldsTheTeeTheBasketAndEveryFlightAlsoOneOutOfBounds() {
        val drive = Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(2.0, 63.0, 5.0, 0.0)))
        val out = Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(1.5, 45.0, -50.0, 8.0), FlightSample(3.0, 41.0, -44.0, 0.0)))

        // Without a flight the map ends at the circle of the tap-in, 2 m behind the basket.
        assertEquals(ViewArea(0.0, 57.0, -2.0, 2.0), mapArea(hole, emptyList()))
        assertEquals(ViewArea(0.0, 63.0, -50.0, 5.0), mapArea(hole, listOf(drive, out)))
    }

    @Test
    fun aBundledHoleIsFoundByItsIdAndVersion() {
        assertSame(hole, Hole.find("flat-55", 1))
        assertNull(Hole.find("flat-55", 2))
        assertNull(Hole.find("hilly-80", 1))
    }
}
