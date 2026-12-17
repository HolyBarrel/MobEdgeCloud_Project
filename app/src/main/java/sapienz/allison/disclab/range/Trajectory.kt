package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import kotlin.math.hypot

/** A flight's [samples], in time order, as positions of the disc at any time. */
class Trajectory(val samples: List<FlightSample>) {
    init {
        require(samples.isNotEmpty()) { "a trajectory needs a sample" }
    }

    /** Time in s from the release to the landing. */
    val endS: Double get() = samples.last().timeS

    /** Distance in m along the ground from the release to the end. */
    val distanceM: Double get() = hypot(samples.last().xM - samples.first().xM, samples.last().yM - samples.first().yM)

    /**
     * Returns the disc's position at [timeS] s from the release: interpolated linearly between the
     * two samples around it, the first sample before it and the last one after the landing.
     */
    fun positionAt(timeS: Double): FlightSample {
        val first = samples.first()
        val last = samples.last()
        if (timeS <= first.timeS) return first
        if (timeS >= last.timeS) return last
        // The first sample later than timeS, which has one before it at or before timeS.
        val next = samples.indexOfFirst { it.timeS > timeS }
        val a = samples[next - 1]
        val b = samples[next]
        val f = (timeS - a.timeS) / (b.timeS - a.timeS)
        return FlightSample(timeS, a.xM + f * (b.xM - a.xM), a.yM + f * (b.yM - a.yM), a.zM + f * (b.zM - a.zM))
    }

    /** Returns the path flown by [timeS] s from the release: the samples before it and the position at it. */
    fun pathUntil(timeS: Double): List<FlightSample> = samples.takeWhile { it.timeS < timeS } + positionAt(timeS)

    /** Returns this flight stopped at [timeS] s from the release. */
    fun until(timeS: Double) = Trajectory(pathUntil(timeS))
}

/** Returns the way the disc flew in [flight], stopped where it hit the basket [hitTimeS] s after the release, or to the landing when that is null. */
fun flownTrajectory(flight: FlightResult, hitTimeS: Double?): Trajectory =
    Trajectory(flight.samples).let { if (hitTimeS != null) it.until(hitTimeS) else it }

/** Returns the distance in m of [flight] from the release to its landing, or to the basket that it hit [hitTimeS] s after the release. */
fun flownDistanceM(flight: FlightResult, hitTimeS: Double?): Double =
    if (hitTimeS != null) flownTrajectory(flight, hitTimeS).distanceM else flight.distanceM

/** Returns the path of [flight]'s throw without its wind as a trajectory along the ground, or null in calm air. */
fun calmTrajectory(flight: FlightResult): Trajectory? = flight.calm?.pathM?.takeIf { it.isNotEmpty() }?.let { path ->
    Trajectory(path.mapIndexed { index, point -> FlightSample(index * flight.sampleIntervalMs / 1000.0, point.xM, point.yM, zM = 0.0) })
}
