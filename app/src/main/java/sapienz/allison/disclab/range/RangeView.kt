package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.GroundPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A point on a canvas in px: [x] to the right of and [y] down from its top-left corner. */
data class ScreenPoint(val x: Float, val y: Float)

/**
 * Maps the range's horizontal plane onto a canvas of [widthPx] by [heightPx] px, at [pxPerM] px per
 * m in both directions: x up the canvas and y to the left, with the forward line (y = 0) down the
 * middle. The scale fits the trajectory [trajectory] and the path [calmPath], at least [MIN_AHEAD_M]
 * ahead of the tee and [MIN_SIDE_M] to each side, with a margin of [MARGIN_M], below the canvas's
 * top [topInsetPx] px; the nearer end of that area lies on the canvas's bottom edge.
 */
class RangeView(
    val widthPx: Float,
    val heightPx: Float,
    trajectory: Trajectory,
    topInsetPx: Float = 0f,
    calmPath: List<GroundPoint> = emptyList(),
) {
    /** Scale in px per m. */
    val pxPerM: Float

    /** The x in m on the canvas's bottom edge. */
    val bottomM: Double

    init {
        require(widthPx > 0f && heightPx > 0f) { "the canvas is empty" }
        require(topInsetPx >= 0f && topInsetPx < heightPx) { "the inset leaves no canvas" }
        val points = trajectory.samples.map { GroundPoint(it.xM, it.yM) } + calmPath
        val near = min(points.minOf { it.xM }, 0.0) - MARGIN_M
        val far = max(points.maxOf { it.xM }, MIN_AHEAD_M) + MARGIN_M
        val side = max(points.maxOf { abs(it.yM) }, MIN_SIDE_M) + MARGIN_M
        pxPerM = min(widthPx / (2 * side), (heightPx - topInsetPx) / (far - near)).toFloat()
        bottomM = near
    }

    /** The x in m on the canvas's top edge. */
    val topM: Double get() = bottomM + heightPx / pxPerM

    /** The largest |y| in m on the canvas. */
    val sideM: Double get() = widthPx / 2.0 / pxPerM

    /** Returns the canvas point of the range's point [xM], [yM] in m. */
    fun toScreen(xM: Double, yM: Double) = ScreenPoint(
        (widthPx / 2 - yM * pxPerM).toFloat(),
        (heightPx - (xM - bottomM) * pxPerM).toFloat(),
    )

    /** Returns the distances x in m, multiples of [GRID_M] from the tee, of the grid lines across the canvas. */
    fun gridAcrossM(): List<Double> = multiples(bottomM, topM)

    /** Returns the sideways offsets y in m, multiples of [GRID_M] other than 0, of the grid lines along the canvas. */
    fun gridAlongM(): List<Double> = multiples(-sideM, sideM).filter { it != 0.0 }

    /** Returns the multiples of [GRID_M] from [fromM] through [toM]. */
    private fun multiples(fromM: Double, toM: Double): List<Double> =
        (ceil(fromM / GRID_M).toInt()..floor(toM / GRID_M).toInt()).map { it * GRID_M }

    companion object {
        /** Spacing of the grid lines in m. */
        const val GRID_M = 10.0

        /** Shortest distance in m ahead of the tee that the canvas shows. */
        const val MIN_AHEAD_M = 20.0

        /** Smallest distance in m to each side of the forward line that the canvas shows. */
        const val MIN_SIDE_M = 5.0

        /** Margin in m around the shown area. */
        const val MARGIN_M = 2.0
    }
}
