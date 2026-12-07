package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.FlightSample
import kotlin.math.roundToInt

/**
 * The trail's look by the disc's height above the ground: a color on one absolute scale from the
 * ground to [TOP_M], the same for every throw, and an extra width relative to the flight, the
 * most at its highest point.
 */
object HeightStyle {
    /** Height in m from which the trail takes the top color. */
    const val TOP_M = 10.0

    /** Colors from the ground to [TOP_M] at even steps, cool to warm and light to dark, as ARGB for a light surface. */
    val LIGHT_STOPS: List<Int> = listOf(0xFF46A6EF, 0xFF837BE1, 0xFFA74DAD, 0xFFAF294E, 0xFF962200).map { it.toInt() }

    /** Colors from the ground to [TOP_M] at even steps, cool to warm and dark to light, as ARGB for a dark surface. */
    val DARK_STOPS: List<Int> = listOf(0xFF1174B4, 0xFF7D74DA, 0xFFCC75D1, 0xFFFD8A9E, 0xFFFFB57C).map { it.toInt() }

    /**
     * Returns the ARGB color of [heightM] m on [stops]: the first stop at and below the ground, the
     * last one at and above [TOP_M], and linear between the two neighboring stops otherwise.
     */
    fun colorAt(heightM: Double, stops: List<Int>): Int {
        val position = (heightM / TOP_M).coerceIn(0.0, 1.0) * (stops.size - 1)
        val index = position.toInt().coerceAtMost(stops.size - 2)
        return mix(stops[index], stops[index + 1], position - index)
    }

    /**
     * Returns the fraction from 0 to 1 of the trail's extra width at [heightM] m in a flight
     * released at [releaseM] m whose highest point is [highestM] m: 0 at and below the release
     * height, 1 at the highest point and linear between; 0 for a flight that never rises.
     */
    fun widthFraction(heightM: Double, releaseM: Double, highestM: Double): Double =
        if (highestM <= releaseM) 0.0 else ((heightM - releaseM) / (highestM - releaseM)).coerceIn(0.0, 1.0)

    /** Returns the color [fraction] of the way from [from] to [to], channel by channel. */
    private fun mix(from: Int, to: Int, fraction: Double): Int = listOf(24, 16, 8, 0).fold(0) { color, shift ->
        val start = (from ushr shift) and 0xFF
        val end = (to ushr shift) and 0xFF
        color or ((start + (end - start) * fraction).roundToInt() shl shift)
    }
}

/**
 * One straight piece of the trail from [from] to [to], drawn in the color of their mean height
 * [heightM] in m, with the extra-width fraction [widthFraction].
 */
data class TrailSegment(val from: FlightSample, val to: FlightSample, val heightM: Double, val widthFraction: Double)

/**
 * Returns the trail along [path], the samples flown in time order, of a flight released at
 * [releaseM] m whose highest point is [highestM] m: one segment per pair of neighboring samples.
 */
fun trailOf(path: List<FlightSample>, releaseM: Double, highestM: Double): List<TrailSegment> =
    path.zipWithNext { from, to ->
        val heightM = (from.zM + to.zM) / 2
        TrailSegment(from, to, heightM, HeightStyle.widthFraction(heightM, releaseM, highestM))
    }
