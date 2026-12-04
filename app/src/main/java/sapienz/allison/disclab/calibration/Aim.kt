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

/** What the aim step reports about the phone's pose. */
enum class AimStatus {
    /** The device has no game rotation vector sensor. */
    NO_SENSOR,

    /** No orientation sample has arrived yet. */
    WAITING,

    /** The camera axis is more than [AimTracker.UPRIGHT_LIMIT_DEG] from the horizontal. */
    NOT_UPRIGHT,

    /** The camera axis has not stayed upright and steady for [AimTracker.STEADY_WINDOW_NS]. */
    UNSTEADY,

    /** The camera axis is upright and steady. */
    READY,
}

/** State of the open aim step: the phone's [status], and whether a confirm would set the aim. */
data class AimStep(val status: AimStatus, val canConfirm: Boolean = false)

/**
 * Follows the back camera's axis over the newest orientation samples and keeps the newest aim
 * taken while the phone was upright and steady. Times are in ns (elapsedRealtimeNanos base).
 */
class AimTracker {
    /** Times of the samples in the window, oldest first; the oldest may lie before the window. */
    private val times = ArrayDeque<Long>()

    /** Camera axes of the samples in [times]. */
    private val axes = ArrayDeque<CameraAxis>()

    /** Newest aim taken while the phone was upright and steady; null before the first. */
    private var lastSteady: AimReference? = null

    /** Status after the newest sample. */
    var status = AimStatus.WAITING
        private set

    /**
     * Adds [sample] and updates [status]; ignores a sample that is not newer than the newest one,
     * and restarts the window after a gap longer than [MAX_GAP_NS].
     */
    fun add(sample: RotationSample) {
        val newest = times.lastOrNull()
        if (newest != null && sample.timeNs <= newest) return
        if (newest != null && sample.timeNs - newest > MAX_GAP_NS) {
            times.clear()
            axes.clear()
        }
        times.addLast(sample.timeNs)
        axes.addLast(CameraAxis.of(sample))
        // Drops the oldest sample while the next one still lies at or before the window's start.
        val start = sample.timeNs - STEADY_WINDOW_NS
        while (times.size > 1 && times[1] <= start) {
            times.removeFirst()
            axes.removeFirst()
        }
        status = evaluate()
    }

    /**
     * Returns the newest steady aim when it was taken at most [CONFIRM_GRACE_NS] before the newest
     * sample; null otherwise.
     */
    fun confirm(): AimReference? {
        val steady = lastSteady ?: return null
        val newest = times.lastOrNull() ?: return null
        return steady.takeIf { newest - it.takenAtNs <= CONFIRM_GRACE_NS }
    }

    /** Returns the status of the window and stores its mean aim in [lastSteady] when it is [AimStatus.READY]. */
    private fun evaluate(): AimStatus {
        val newest = axes.last()
        if (abs(newest.elevationDeg) > UPRIGHT_LIMIT_DEG) return AimStatus.NOT_UPRIGHT
        val covered = times.first() <= times.last() - STEADY_WINDOW_NS
        val offsets = axes.map { wrapDegrees(it.headingDeg - newest.headingDeg) }
        val steady = offsets.all { abs(it) <= STEADY_LIMIT_DEG } &&
            axes.all { abs(it.elevationDeg) <= UPRIGHT_LIMIT_DEG }
        if (!covered || !steady) return AimStatus.UNSTEADY
        lastSteady = AimReference(
            headingDeg = wrapDegrees(newest.headingDeg + offsets.average()),
            elevationDeg = axes.map { it.elevationDeg }.average(),
            takenAtNs = times.last(),
        )
        return AimStatus.READY
    }

    companion object {
        /** Largest angle in degrees between the camera axis and the horizontal for an upright phone. */
        const val UPRIGHT_LIMIT_DEG = 30.0

        /** Time in ns over which the heading must stay steady. */
        const val STEADY_WINDOW_NS = 400_000_000L

        /** Largest heading difference in degrees from the newest sample within the steady window. */
        const val STEADY_LIMIT_DEG = 1.5

        /** Time in ns after the newest steady window during which a confirm still takes its aim. */
        const val CONFIRM_GRACE_NS = 500_000_000L

        /** Longest time in ns between two samples of one window. */
        const val MAX_GAP_NS = 1_000_000_000L
    }
}

/** Returns [degrees] as the same angle in [−180, 180). */
fun wrapDegrees(degrees: Double): Double = ((degrees + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
