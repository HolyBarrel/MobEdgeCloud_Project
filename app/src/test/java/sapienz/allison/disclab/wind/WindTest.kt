package sapienz.allison.disclab.wind

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests [Wind]'s compass point and the direction it blows toward. */
class WindTest {
    @Test
    fun theArrowPointsWhereTheWindBlowsToward() {
        assertEquals(180.0, Wind(4.0, 0.0).towardDeg, 0.0)
        assertEquals(270.0, Wind(4.0, 90.0).towardDeg, 0.0)
        assertEquals(0.0, Wind(4.0, 180.0).towardDeg, 0.0)
        assertEquals(90.0, Wind(4.0, 270.0).towardDeg, 0.0)
    }

    @Test
    fun theCompassPointIsTheNearestOfSixteenClockwiseFromNorth() {
        val expected = mapOf(0.0 to 0, 11.2 to 0, 11.3 to 1, 45.0 to 2, 90.0 to 4, 180.0 to 8, 270.0 to 12, 315.0 to 14, 348.7 to 15, 348.8 to 0, 359.9 to 0)

        for ((fromDeg, point) in expected) assertEquals("$fromDeg", point, Wind(4.0, fromDeg).compassPoint)
    }

    @Test
    fun onlyAStrongerSpeedRaisesTheWindAndTheDirectionStays() {
        val breeze = Wind(4.2, 315.0)

        assertEquals(Wind(5.0, 315.0, measuredMps = 4.2), breeze.raisedTo(5.0))
        assertEquals(breeze, breeze.raisedTo(4.2))
        assertEquals(listOf(10.0), WindState(on = true, wind = Wind(5.0, 90.0)).raises)
        assertEquals(emptyList<Double>(), WindState(on = true, wind = Wind(12.0, 90.0)).raises)
        // A choice below the wind found leaves it as it was measured.
        assertEquals(Wind(12.0, 90.0), WindState(on = true, wind = Wind(12.0, 90.0), raisedMps = 10.0).inForce)
    }
}
