package sapienz.allison.disclab.hole

import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A hole on flat ground, in m in the course's frame (x forward from the tee, y to the left): its
 * [id] and [version], its [par], the tee [teeM], the basket's center [basketM], and the rectangle in
 * bounds from the corner [minM] to the corner [maxM], whose edges are in bounds.
 */
data class Hole(
    val id: String,
    val version: Int,
    val par: Int,
    val teeM: GroundPoint,
    val basketM: GroundPoint,
    val minM: GroundPoint,
    val maxM: GroundPoint,
) {
    /** Returns true when [point] is in bounds. */
    operator fun contains(point: GroundPoint): Boolean =
        point.xM in minM.xM..maxM.xM && point.yM in minM.yM..maxM.yM

    /** Returns the distance in m along the ground from [from] to the basket's center. */
    fun remainingM(from: GroundPoint): Double = hypot(basketM.xM - from.xM, basketM.yM - from.yM)

    /** Returns the heading in degrees from [from] to the basket, counterclockwise seen from above from the x axis. */
    fun headingDeg(from: GroundPoint): Double =
        Math.toDegrees(atan2(basketM.yM - from.yM, basketM.xM - from.xM))

    /**
     * Returns the time in s at which a disc flying straight from each of [samples] to the next first
     * touches the basket, or null when it misses it. The basket is the closed cylinder of
     * [BASKET_RADIUS_M] around its center from [BASKET_BOTTOM_M] to [BASKET_TOP_M] above the ground.
     */
    fun hitTimeS(samples: List<FlightSample>): Double? = samples.zipWithNext().firstNotNullOfOrNull { (a, b) ->
        entry(a, b)?.let { a.timeS + it * (b.timeS - a.timeS) }
    }

    /** Returns the first fraction of the way from [a] to [b] that lies in the basket, or null when none does. */
    private fun entry(a: FlightSample, b: FlightSample): Double? {
        val heights = fractionsBetween(a.zM, b.zM - a.zM) ?: return null
        val x = a.xM - basketM.xM
        val y = a.yM - basketM.yM
        val dx = b.xM - a.xM
        val dy = b.yM - a.yM
        val radii = fractionsWithin(dx * dx + dy * dy, x * dx + y * dy, x * x + y * y - BASKET_RADIUS_M * BASKET_RADIUS_M) ?: return null
        val from = maxOf(0.0, heights.first, radii.first)
        val to = minOf(1.0, heights.second, radii.second)
        return from.takeIf { it <= to }
    }

    /** Returns the first and the last fraction at which the height [z] + fraction × [dz] lies in the basket's heights, or null. */
    private fun fractionsBetween(z: Double, dz: Double): Pair<Double, Double>? {
        if (dz == 0.0) return if (z in BASKET_BOTTOM_M..BASKET_TOP_M) 0.0 to 1.0 else null
        val bottom = (BASKET_BOTTOM_M - z) / dz
        val top = (BASKET_TOP_M - z) / dz
        return min(bottom, top) to max(bottom, top)
    }

    /** Returns the first and the last fraction f at which [a] f² + 2 [b] f + [c] is at most 0, or null. */
    private fun fractionsWithin(a: Double, b: Double, c: Double): Pair<Double, Double>? {
        if (a == 0.0) return if (c <= 0.0) 0.0 to 1.0 else null
        val root = b * b - a * c
        if (root < 0.0) return null
        return (-b - sqrt(root)) / a to (-b + sqrt(root)) / a
    }

    companion object {
        /** Radius of the basket in m. */
        const val BASKET_RADIUS_M = 0.75

        /** Height of the basket's bottom above the ground in m. */
        const val BASKET_BOTTOM_M = 0.5

        /** Height of the basket's top above the ground in m. */
        const val BASKET_TOP_M = 1.5

        /** Largest distance in m from the basket's center at which a landing is tapped in. */
        const val TAP_IN_M = 2.0

        /** Largest distance in m from the basket at which Approach is the suggested power. */
        const val APPROACH_UP_TO_M = 25.0

        /** Largest distance in m from the basket at which Putt is the suggested power. */
        const val PUTT_UP_TO_M = 6.0

        /** The bundled flat hole: 55 m, par 3. */
        val FLAT_55 = Hole(
            id = "flat-55",
            version = 1,
            par = 3,
            teeM = GroundPoint(0.0, 0.0),
            basketM = GroundPoint(55.0, 0.0),
            minM = GroundPoint(-10.0, -30.0),
            maxM = GroundPoint(90.0, 30.0),
        )

        /** Returns the bundled hole with the ID [id] and the version [version], or null without one. */
        fun find(id: String, version: Int): Hole? = FLAT_55.takeIf { it.id == id && it.version == version }

        /** Returns the power mode suggested for a throw [remainingM] m from the basket: Drive, Approach or Putt. */
        fun suggestedPower(remainingM: Double): PowerMode = when {
            remainingM > APPROACH_UP_TO_M -> PowerMode.ENHANCED
            remainingM > PUTT_UP_TO_M -> PowerMode.APPROACH
            else -> PowerMode.REALISTIC
        }
    }
}
