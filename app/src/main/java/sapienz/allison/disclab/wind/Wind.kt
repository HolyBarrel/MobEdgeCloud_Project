package sapienz.allison.disclab.wind

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * A steady wind of [speedMps] m/s from [fromDeg], the direction it comes from in degrees clockwise
 * from north, in [0, 360). [measuredMps] is the measured speed in m/s of a wind that the player
 * raised, and null for a wind as it was measured.
 */
@Serializable
data class Wind(val speedMps: Double, val fromDeg: Double, val measuredMps: Double? = null) {
    /** The direction that the wind blows toward, in degrees clockwise from north. */
    val towardDeg: Double get() = (fromDeg + 180.0) % 360.0

    /** The index of the direction that the wind comes from among [COMPASS_POINTS] points, clockwise from north. */
    val compassPoint: Int get() = (fromDeg / (360.0 / COMPASS_POINTS)).roundToInt() % COMPASS_POINTS

    /** Returns this measured wind raised to [toMps] m/s from the same direction, or unchanged when it is at least as strong. */
    fun raisedTo(toMps: Double): Wind = if (toMps > speedMps) Wind(toMps, fromDeg, measuredMps = speedMps) else this

    companion object {
        /** The speeds in m/s that the player can raise the wind to. */
        val RAISED_MPS = listOf(5.0, 10.0)

        /** Number of points of the compass: north, north-northeast, northeast and so on. */
        const val COMPASS_POINTS = 16
    }
}
