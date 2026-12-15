package sapienz.allison.disclab.wind

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** A steady wind of [speedMps] m/s from [fromDeg], the direction it comes from in degrees clockwise from north, in [0, 360). */
@Serializable
data class Wind(val speedMps: Double, val fromDeg: Double) {
    /** The direction that the wind blows toward, in degrees clockwise from north. */
    val towardDeg: Double get() = (fromDeg + 180.0) % 360.0

    /** The index of the direction that the wind comes from among [COMPASS_POINTS] points, clockwise from north. */
    val compassPoint: Int get() = (fromDeg / (360.0 / COMPASS_POINTS)).roundToInt() % COMPASS_POINTS

    companion object {
        /** Number of points of the compass: north, north-northeast, northeast and so on. */
        const val COMPASS_POINTS = 16
    }
}
