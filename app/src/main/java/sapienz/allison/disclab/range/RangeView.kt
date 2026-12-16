package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.GroundPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A point on a canvas in px: [x] to the right of and [y] down from its top-left corner. */
data class ScreenPoint(val x: Float, val y: Float)

/** The ground that a [RangeView] shows at least: x from [nearM] to [farM] and y from [rightM] to [leftM], in m. */
data class ViewArea(val nearM: Double, val farM: Double, val rightM: Double, val leftM: Double) {
    companion object {
        /**
         * Returns the area of the flight [trajectory] and of [calm], the same one without the wind. On the
         * range it reaches from the tee to at least [RangeView.MIN_AHEAD_M] ahead and equally far to both
         * sides of the forward line; on a hole it holds its basket [basketM]. It is at least twice
         * [RangeView.MIN_SIDE_M] wide.
         */
        fun of(trajectory: Trajectory, calm: Trajectory? = null, basketM: GroundPoint? = null): ViewArea {
            val flown = (trajectory.samples + calm?.samples.orEmpty()).map { GroundPoint(it.xM, it.yM) }
            if (basketM != null) return holding(flown + basketM)
            val side = maxOf(flown.maxOf { abs(it.yM) }, RangeView.MIN_SIDE_M)
            return ViewArea(min(flown.minOf { it.xM }, 0.0), max(flown.maxOf { it.xM }, RangeView.MIN_AHEAD_M), -side, side)
        }

        /** Returns the area that holds [points], at least twice [RangeView.MIN_SIDE_M] wide. */
        fun holding(points: List<GroundPoint>): ViewArea {
            val right = points.minOf { it.yM }
            val left = points.maxOf { it.yM }
            val spare = max(0.0, RangeView.MIN_SIDE_M - (left - right) / 2)
            return ViewArea(points.minOf { it.xM }, points.maxOf { it.xM }, right - spare, left + spare)
        }
    }
}

/**
 * Maps the course's horizontal plane onto a canvas of [widthPx] by [heightPx] px, at [pxPerM] px per
 * m in both directions: x up the canvas and y to the left. The scale fits an area with a margin of
 * [MARGIN_M], below a top inset in px; the nearer end of that area lies on the canvas's bottom edge.
 * The line y = 0 runs down the middle, or as near to it as the area allows.
 */
class RangeView(
    val widthPx: Float,
    val heightPx: Float,
    area: ViewArea,
    topInsetPx: Float = 0f,
) {
    /** Fits the area of the flight [trajectory], with [calm] and [basketM], as [ViewArea.of] returns it. */
    constructor(
        widthPx: Float,
        heightPx: Float,
        trajectory: Trajectory,
        topInsetPx: Float = 0f,
        calm: Trajectory? = null,
        basketM: GroundPoint? = null,
    ) : this(widthPx, heightPx, ViewArea.of(trajectory, calm, basketM), topInsetPx)

    /** Scale in px per m. */
    val pxPerM: Float

    /** The x in m on the canvas's bottom edge. */
    val bottomM: Double

    /** The y in m down the canvas's middle. */
    val middleM: Double

    init {
        require(widthPx > 0f && heightPx > 0f) { "the canvas is empty" }
        require(topInsetPx >= 0f && topInsetPx < heightPx) { "the inset leaves no canvas" }
        bottomM = area.nearM - MARGIN_M
        val aheadM = area.farM + MARGIN_M - bottomM
        pxPerM = min(widthPx / (area.leftM - area.rightM + 2 * MARGIN_M), (heightPx - topInsetPx) / aheadM).toFloat()
        // Between these the middle keeps both sides of the area on the canvas.
        val lowest = area.leftM + MARGIN_M - sideM
        val highest = area.rightM - MARGIN_M + sideM
        middleM = max(lowest, min(0.0, highest))
    }

    /** The x in m on the canvas's top edge. */
    val topM: Double get() = bottomM + heightPx / pxPerM

    /** The distance in m from the canvas's middle to each side. */
    val sideM: Double get() = widthPx / 2.0 / pxPerM

    /** Returns the canvas point of the range's point [xM], [yM] in m. */
    fun toScreen(xM: Double, yM: Double) = ScreenPoint(
        (widthPx / 2 - (yM - middleM) * pxPerM).toFloat(),
        (heightPx - (xM - bottomM) * pxPerM).toFloat(),
    )

    /** Returns the distances x in m, multiples of [GRID_M] from the tee, of the grid lines across the canvas. */
    fun gridAcrossM(): List<Double> = multiples(bottomM, topM)

    /** Returns the sideways offsets y in m, multiples of [GRID_M] other than 0, of the grid lines along the canvas. */
    fun gridAlongM(): List<Double> = multiples(middleM - sideM, middleM + sideM).filter { it != 0.0 }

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
