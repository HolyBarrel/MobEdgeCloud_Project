package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sapienz.allison.disclab.network.CalmFlight
import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.ReleaseResult
import sapienz.allison.disclab.network.ServerTimings
import sapienz.allison.disclab.network.ThrowResult
import sapienz.allison.disclab.wind.Wind

/** Tests [ResultFigures] on mock computed throws. */
class ResultFiguresTest {
    /** Returns the figures of a mock computed throw with the given direction against the aim and banks in degrees. */
    private fun figures(
        directionDeg: Double = 8.0,
        phoneBankDeg: Double = -21.5,
        discBankDeg: Double = -10.75,
        wind: Wind? = null,
        calm: CalmFlight? = null,
    ) =
        ResultFigures.of(
            ThrowResult(
                apiVersion = 1,
                throwId = "mock-id",
                tier = "edge",
                release = ReleaseResult(
                    alpha = 0.0,
                    peakSpeedMps = 4.0,
                    virtualSpeedMps = 21.0,
                    directionVsAimDeg = directionDeg,
                    launchAngleDeg = 14.0,
                    bankVsGripDeg = phoneBankDeg,
                    discLaunchAngleDeg = 5.6,
                    discBankDeg = discBankDeg,
                    spinRadS = -62.0,
                ),
                flight = FlightResult(
                    distanceM = 48.2,
                    flightTimeS = 3.1,
                    maxHeightM = 4.2,
                    samples = listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(3.1, 48.1, 2.5, 0.0)),
                    wind = wind,
                    calm = calm,
                ),
                timings = ServerTimings(motionMs = 3.7, flightMs = 0.8, totalMs = 5.7),
            ),
        )

    @Test
    fun theFiguresAreTheResultsWithTheAmplificationAsTheSpeedsRatio() {
        val figures = figures()

        assertEquals(48.2, figures.distanceM, 0.0)
        assertEquals(3.1, figures.flightTimeS, 0.0)
        assertEquals(4.2, figures.maxHeightM, 0.0)
        assertEquals(4.0, figures.peakSpeedMps, 0.0)
        assertEquals(14.0, figures.phoneLaunchDeg, 0.0)
        assertEquals(21.0, figures.discSpeedMps, 0.0)
        assertEquals(5.6, figures.discLaunchDeg, 0.0)
        assertEquals(5.25, figures.amplification, 1e-12)
    }

    @Test
    fun aPositiveDirectionIsToTheLeftAndANegativeOneToTheRight() {
        assertEquals(Direction(8.0, Side.LEFT), figures(directionDeg = 8.0).direction)
        assertEquals(Direction(12.2, Side.RIGHT), figures(directionDeg = -12.2).direction)
    }

    @Test
    fun aDirectionThatShowsAsZeroIsStraight() {
        assertEquals(Side.STRAIGHT, figures(directionDeg = 0.04).direction.side)
        assertEquals(Side.STRAIGHT, figures(directionDeg = -0.04).direction.side)
        assertEquals(Side.LEFT, figures(directionDeg = 0.05).direction.side)
        assertEquals(Side.RIGHT, figures(directionDeg = -0.05).direction.side)
    }

    @Test
    fun aNegativeBankIsHyzerAPositiveOneAnhyzerAndOneThatShowsAsZeroFlat() {
        val hyzer = figures(phoneBankDeg = -21.5, discBankDeg = -10.75)
        assertEquals(Bank(21.5, Tilt.HYZER), hyzer.phoneBank)
        assertEquals(Bank(10.75, Tilt.HYZER), hyzer.discBank)

        val anhyzer = figures(phoneBankDeg = 31.8, discBankDeg = 15.9)
        assertEquals(Bank(31.8, Tilt.ANHYZER), anhyzer.phoneBank)
        assertEquals(Bank(15.9, Tilt.ANHYZER), anhyzer.discBank)

        assertEquals(Tilt.FLAT, figures(discBankDeg = 0.04).discBank.tilt)
        assertEquals(Tilt.FLAT, figures(discBankDeg = -0.04).discBank.tilt)
    }

    @Test
    fun aWindyThrowHasItsWindAndItsDistanceWithoutIt() {
        val windy = figures(wind = Wind(4.2, 315.0), calm = CalmFlight(45.1, emptyList()))

        assertEquals(Wind(4.2, 315.0), windy.wind)
        assertEquals(45.1, windy.calmDistanceM!!, 0.0)
        assertNull(figures().wind)
        assertNull(figures().calmDistanceM)
    }
}
