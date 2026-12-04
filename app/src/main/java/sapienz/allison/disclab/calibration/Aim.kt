package sapienz.allison.disclab.calibration

import sapienz.allison.disclab.capture.RotationSample
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Direction of the back camera's axis, device −z, in the game rotation vector's frame: z points
 * up, and x and y are horizontal with a heading that holds for one sensor session.
 *
 * [headingDeg] is the horizontal direction in degrees in [−180, 180), counter-clockwise seen from
 * above and measured from the frame's x axis. [elevationDeg] is the angle above the horizontal.
 */
data class CameraAxis(val headingDeg: Double, val elevationDeg: Double) {
    companion object {
        /** Returns the camera axis of the orientation in [sample], whose quaternion may be of any length. */
        fun of(sample: RotationSample): CameraAxis {
            val norm = sqrt(
                sample.x.toDouble() * sample.x + sample.y.toDouble() * sample.y +
                    sample.z.toDouble() * sample.z + sample.w.toDouble() * sample.w,
            )
            val x = sample.x / norm
            val y = sample.y / norm
            val z = sample.z / norm
            val w = sample.w / norm
            // Rotates (0, 0, −1) by the unit quaternion (x, y, z, w).
            val fx = -2.0 * (x * z + w * y)
            val fy = 2.0 * (w * x - y * z)
            val fz = 2.0 * (x * x + y * y) - 1.0
            return CameraAxis(
                headingDeg = wrapDegrees(Math.toDegrees(atan2(fy, fx))),
                elevationDeg = Math.toDegrees(atan2(fz, hypot(fx, fy))),
            )
        }
    }
}

/**
 * The session's aim: the camera axis's mean [headingDeg] and [elevationDeg] over a steady window
 * that ends at [takenAtNs], in ns (elapsedRealtimeNanos base). Angles follow [CameraAxis].
 */
data class AimReference(val headingDeg: Double, val elevationDeg: Double, val takenAtNs: Long)

/**
 * Follows the back camera's axis over the newest orientation samples and keeps the newest aim
 * taken while the phone was upright and steady. Times are in ns (elapsedRealtimeNanos base).
 */
class AimTracker {
    private val window = SampleWindow<CameraAxis>()

    /** Newest aim taken while the phone was upright and steady; null before the first. */
    private var lastSteady: AimReference? = null

    /** Status after the newest sample. */
    var status = StepStatus.WAITING
        private set

    /**
     * Adds [sample] and updates [status]; ignores a sample that is not newer than the newest one or
     * whose quaternion is zero or not finite.
     */
    fun add(sample: RotationSample) {
        if (!sample.isUsable() || !window.add(sample.timeNs, CameraAxis.of(sample))) return
        status = evaluate(sample.timeNs)
    }

    /**
     * Returns the newest steady aim when it was taken at most [Steadiness.CONFIRM_GRACE_NS] before
     * the newest sample; null otherwise.
     */
    fun confirm(): AimReference? {
        val steady = lastSteady ?: return null
        val newest = window.newestTimeNs ?: return null
        return steady.takeIf { newest - it.takenAtNs <= Steadiness.CONFIRM_GRACE_NS }
    }

    /**
     * Returns the status of the window that ends at [timeNs], and stores its mean aim in
     * [lastSteady] when it is [StepStatus.READY].
     */
    private fun evaluate(timeNs: Long): StepStatus {
        val axes = window.values
        val newest = axes.last()
        if (abs(newest.elevationDeg) > UPRIGHT_LIMIT_DEG) return StepStatus.NOT_UPRIGHT
        val offsets = axes.map { wrapDegrees(it.headingDeg - newest.headingDeg) }
        val steady = offsets.all { abs(it) <= STEADY_LIMIT_DEG } &&
            axes.all { abs(it.elevationDeg) <= UPRIGHT_LIMIT_DEG }
        if (!window.covered || !steady) return StepStatus.UNSTEADY
        lastSteady = AimReference(
            headingDeg = wrapDegrees(newest.headingDeg + offsets.average()),
            elevationDeg = axes.map { it.elevationDeg }.average(),
            takenAtNs = timeNs,
        )
        return StepStatus.READY
    }

    companion object {
        /** Largest angle in degrees between the camera axis and the horizontal for an upright phone. */
        const val UPRIGHT_LIMIT_DEG = 30.0

        /** Largest heading difference in degrees from the newest sample within the steady window. */
        const val STEADY_LIMIT_DEG = 1.5
    }
}

/**
 * Live comparison of the camera axis with the aim: [headingDeg] is the camera axis's heading minus
 * the aim's, in degrees in [−180, 180) and positive to the left, or null while the phone is not
 * upright. [ageS] is the aim's age in whole seconds, and [refreshDue] is true once it reaches
 * [REFRESH_NS].
 */
data class AimReadout(val headingDeg: Double?, val ageS: Long, val refreshDue: Boolean) {
    companion object {
        /** Age in ns at which the app asks for a new aim. */
        const val REFRESH_NS = 150_000_000_000L

        /** Returns the readout of [sample] against [aim]. */
        fun of(aim: AimReference, sample: RotationSample): AimReadout {
            val axis = CameraAxis.of(sample)
            val ageNs = maxOf(sample.timeNs - aim.takenAtNs, 0L)
            return AimReadout(
                headingDeg = wrapDegrees(axis.headingDeg - aim.headingDeg)
                    .takeIf { abs(axis.elevationDeg) <= AimTracker.UPRIGHT_LIMIT_DEG },
                ageS = ageNs / 1_000_000_000L,
                refreshDue = ageNs >= REFRESH_NS,
            )
        }
    }
}
