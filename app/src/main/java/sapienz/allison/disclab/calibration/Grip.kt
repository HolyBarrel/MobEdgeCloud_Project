package sapienz.allison.disclab.calibration

import sapienz.allison.disclab.capture.RotationSample
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The session's neutral grip: the phone's mean orientation [x], [y], [z], [w] in the game rotation
 * vector's frame while it was held in the throwing grip with the disc flat, taken at [takenAtNs]
 * in ns (elapsedRealtimeNanos base).
 */
data class GripReference(val x: Double, val y: Double, val z: Double, val w: Double, val takenAtNs: Long) {
    /** The disc's up axis in device axes: the frame's z axis turned back by the grip orientation. */
    val discUp: DoubleArray get() = discUp(x, y, z, w)

    /** Angle in degrees between the screen's plane and the disc's plane. */
    val screenTiltDeg: Double get() = Math.toDegrees(acos(discUp[2].coerceIn(-1.0, 1.0)))
}

/**
 * Follows the disc's up axis in device axes over the newest orientation samples and keeps the
 * newest grip taken while it was steady. Times are in ns (elapsedRealtimeNanos base).
 */
class GripTracker {
    /** Unit quaternions x, y, z, w of the samples. */
    private val window = SampleWindow<DoubleArray>()

    /** Newest grip taken while the disc's up axis was steady; null before the first. */
    private var lastSteady: GripReference? = null

    /** Status after the newest sample. */
    var status = StepStatus.WAITING
        private set

    /**
     * Adds [sample] and updates [status]; ignores a sample that is not newer than the newest one or
     * whose quaternion is zero or not finite.
     */
    fun add(sample: RotationSample) {
        if (!sample.isUsable() || !window.add(sample.timeNs, unit(sample))) return
        status = evaluate(sample.timeNs)
    }

    /**
     * Returns the newest steady grip when it was taken at most [Steadiness.CONFIRM_GRACE_NS] before
     * the newest sample; null otherwise.
     */
    fun confirm(): GripReference? {
        val steady = lastSteady ?: return null
        val newest = window.newestTimeNs ?: return null
        return steady.takeIf { newest - it.takenAtNs <= Steadiness.CONFIRM_GRACE_NS }
    }

    /**
     * Returns the status of the window that ends at [timeNs], and stores its mean orientation in
     * [lastSteady] when it is [StepStatus.READY].
     */
    private fun evaluate(timeNs: Long): StepStatus {
        val quaternions = window.values
        val ups = quaternions.map { discUp(it[0], it[1], it[2], it[3]) }
        val newest = ups.last()
        if (!window.covered || !ups.all { angleDeg(it, newest) <= STEADY_LIMIT_DEG }) return StepStatus.UNSTEADY
        val first = quaternions.first()
        // Sums the quaternions with the sign of the first, which stands for the same rotation.
        val sum = DoubleArray(4)
        for (q in quaternions) {
            val sign = if (q[0] * first[0] + q[1] * first[1] + q[2] * first[2] + q[3] * first[3] < 0) -1.0 else 1.0
            for (i in 0..3) sum[i] += sign * q[i]
        }
        val norm = sqrt(sum.sumOf { it * it })
        lastSteady = GripReference(sum[0] / norm, sum[1] / norm, sum[2] / norm, sum[3] / norm, timeNs)
        return StepStatus.READY
    }

    companion object {
        /** Largest angle in degrees between the disc's up axis and the newest one within the steady window. */
        const val STEADY_LIMIT_DEG = 2.0
    }
}

/** Returns the quaternion of [sample] scaled to unit length. */
private fun unit(sample: RotationSample): DoubleArray {
    val q = doubleArrayOf(sample.x.toDouble(), sample.y.toDouble(), sample.z.toDouble(), sample.w.toDouble())
    val norm = sqrt(q.sumOf { it * it })
    return DoubleArray(4) { q[it] / norm }
}

/** Returns the frame's z axis in device axes for the unit quaternion ([x], [y], [z], [w]). */
private fun discUp(x: Double, y: Double, z: Double, w: Double) = doubleArrayOf(
    2.0 * (x * z - w * y),
    2.0 * (y * z + w * x),
    1.0 - 2.0 * (x * x + y * y),
)

/** Returns the angle in degrees between the vectors [a] and [b]. */
private fun angleDeg(a: DoubleArray, b: DoubleArray): Double {
    val cross = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )
    val dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    return Math.toDegrees(atan2(sqrt(cross.sumOf { it * it }), dot))
}
