package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.ThrowResult
import sapienz.allison.disclab.wind.Wind
import kotlin.math.abs

/** Side of a direction against the aim. */
enum class Side { LEFT, RIGHT, STRAIGHT }

/** Tilt of a bank for a right-handed backhand: hyzer has the left edge down, anhyzer the right edge. */
enum class Tilt { HYZER, ANHYZER, FLAT }

/** A direction of [deg] degrees, without its sign, to its [side]. */
data class Direction(val deg: Double, val side: Side)

/** A bank of [deg] degrees, without its sign, with its [tilt]. */
data class Bank(val deg: Double, val tilt: Tilt)

/**
 * The figures of a computed throw's result sheet. The phone's measured figures are [peakSpeedMps],
 * [direction] against the aim, [phoneBank] against the grip and [phoneLaunchDeg]. The simulated
 * disc's are [discSpeedMps], [discBank], [discLaunchDeg], [maxHeightM], [distanceM] and
 * [flightTimeS]. [amplification] is the disc's speed over the phone's peak speed. The disc flew in
 * [wind] and would have flown [calmDistanceM] without it, both null in calm air.
 */
data class ResultFigures(
    val distanceM: Double,
    val flightTimeS: Double,
    val maxHeightM: Double,
    val peakSpeedMps: Double,
    val direction: Direction,
    val phoneBank: Bank,
    val phoneLaunchDeg: Double,
    val discSpeedMps: Double,
    val discBank: Bank,
    val discLaunchDeg: Double,
    val amplification: Double,
    val wind: Wind? = null,
    val calmDistanceM: Double? = null,
) {
    companion object {
        /** Largest angle in degrees that shows as zero with one decimal. */
        const val ZERO_DEG = 0.05

        /** Returns the figures of [result]. */
        fun of(result: ThrowResult): ResultFigures {
            val release = result.release
            val flight = result.flight
            return ResultFigures(
                distanceM = flight.distanceM,
                flightTimeS = flight.flightTimeS,
                maxHeightM = flight.maxHeightM,
                peakSpeedMps = release.peakSpeedMps,
                direction = directionOf(release.directionVsAimDeg),
                phoneBank = bankOf(release.bankVsGripDeg),
                phoneLaunchDeg = release.launchAngleDeg,
                discSpeedMps = release.virtualSpeedMps,
                discBank = bankOf(release.discBankDeg),
                discLaunchDeg = release.discLaunchAngleDeg,
                amplification = release.virtualSpeedMps / release.peakSpeedMps,
                wind = flight.wind,
                calmDistanceM = flight.calm?.distanceM,
            )
        }

        /** Returns the direction of [deg] degrees, positive to the left. */
        private fun directionOf(deg: Double) = Direction(
            abs(deg),
            when {
                deg >= ZERO_DEG -> Side.LEFT
                deg <= -ZERO_DEG -> Side.RIGHT
                else -> Side.STRAIGHT
            },
        )

        /** Returns the bank of [deg] degrees, positive with the right edge down. */
        private fun bankOf(deg: Double) = Bank(
            abs(deg),
            when {
                deg <= -ZERO_DEG -> Tilt.HYZER
                deg >= ZERO_DEG -> Tilt.ANHYZER
                else -> Tilt.FLAT
            },
        )
    }
}
