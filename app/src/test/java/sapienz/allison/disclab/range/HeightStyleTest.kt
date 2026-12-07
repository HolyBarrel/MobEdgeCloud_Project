package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.network.FlightSample
import kotlin.math.abs
import kotlin.math.pow

/** Tests [HeightStyle] and [trailOf] on mock flights. */
class HeightStyleTest {
    private val stops = HeightStyle.LIGHT_STOPS

    /** Returns the channels of the ARGB color [color], alpha first. */
    private fun channels(color: Int) = listOf(24, 16, 8, 0).map { (color ushr it) and 0xFF }

    /** Returns the relative luminance of the ARGB color [color] by WCAG 2. */
    private fun luminance(color: Int): Double {
        val (_, r, g, b) = channels(color).map { it / 255.0 }.map { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    @Test
    fun theGroundTakesTheFirstStopAndTenMetersAndAboveTheLast() {
        assertEquals(stops.first(), HeightStyle.colorAt(0.0, stops))
        assertEquals(stops.first(), HeightStyle.colorAt(-0.3, stops))
        assertEquals(stops.last(), HeightStyle.colorAt(HeightStyle.TOP_M, stops))
        assertEquals(stops.last(), HeightStyle.colorAt(23.0, stops))
    }

    @Test
    fun eachStopLiesAtItsHeightAndTheColorsBetweenAreMixedChannelByChannel() {
        stops.forEachIndexed { index, stop -> assertEquals(stop, HeightStyle.colorAt(index * 2.5, stops)) }

        val between = channels(HeightStyle.colorAt(1.25, stops))
        val expected = channels(stops[0]).zip(channels(stops[1])) { a, b -> (a + b) / 2.0 }
        between.zip(expected).forEach { (actual, mean) -> assertEquals(mean, actual.toDouble(), 0.5) }
        assertEquals(0xFF, between.first())
    }

    @Test
    fun theColorsChangeContinuouslyAndStayDistinctAlongTheScale() {
        val heights = (0..100).map { it / 10.0 }
        heights.zipWithNext().forEach { (a, b) ->
            val step = channels(HeightStyle.colorAt(a, stops)).zip(channels(HeightStyle.colorAt(b, stops))) { x, y -> abs(x - y) }
            assertTrue("$a m to $b m", step.max() <= 12)
        }
        assertEquals(heights.size, heights.map { HeightStyle.colorAt(it, stops) }.distinct().size)
    }

    @Test
    fun theLightScaleDarkensAndTheDarkScaleLightensWithHeight() {
        val light = HeightStyle.LIGHT_STOPS.map(::luminance)
        val dark = HeightStyle.DARK_STOPS.map(::luminance)

        assertTrue(light.zipWithNext().all { (a, b) -> b < a })
        assertTrue(dark.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun theWidthIsLeastFromTheReleaseHeightDownAndMostAtTheHighestPoint() {
        assertEquals(0.0, HeightStyle.widthFraction(1.0, releaseM = 1.0, highestM = 9.0), 0.0)
        assertEquals(0.0, HeightStyle.widthFraction(0.0, releaseM = 1.0, highestM = 9.0), 0.0)
        assertEquals(0.5, HeightStyle.widthFraction(5.0, releaseM = 1.0, highestM = 9.0), 1e-12)
        assertEquals(1.0, HeightStyle.widthFraction(9.0, releaseM = 1.0, highestM = 9.0), 0.0)
        assertEquals(0.0, HeightStyle.widthFraction(0.5, releaseM = 1.0, highestM = 1.0), 0.0)
    }

    @Test
    fun theTrailHasOneSegmentPerNeighboringSamplesUpToThePlaybackTime() {
        val flight = Trajectory(
            listOf(
                FlightSample(0.0, 0.0, 0.0, 1.0),
                FlightSample(1.0, 10.0, 0.0, 6.0),
                FlightSample(2.0, 20.0, 1.0, 9.0),
                FlightSample(3.0, 30.0, 2.0, 5.0),
                FlightSample(4.0, 38.0, 3.0, 0.0),
            ),
        )

        val trail = trailOf(flight.pathUntil(2.5), releaseM = 1.0, highestM = 9.0)

        assertEquals(3, trail.size)
        assertEquals(listOf(3.5, 7.5, 8.0), trail.map { it.heightM })
        assertEquals(flight.positionAt(2.5), trail.last().to)
        assertEquals(listOf(2.5 / 8, 6.5 / 8, 7.0 / 8), trail.map { it.widthFraction })

        val whole = trailOf(flight.samples, releaseM = 1.0, highestM = 9.0)
        assertEquals(9.0, whole.maxBy { it.widthFraction }.to.zM, 0.0)
    }
}
