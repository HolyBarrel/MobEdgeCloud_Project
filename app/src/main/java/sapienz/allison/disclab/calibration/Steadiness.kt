package sapienz.allison.disclab.calibration

import sapienz.allison.disclab.capture.RotationSample

/** Timing shared by the calibration steps; times are in ns (elapsedRealtimeNanos base). */
object Steadiness {
    /** Time over which a pose must stay steady. */
    const val WINDOW_NS = 400_000_000L

    /** Time after the newest steady window during which a confirm still takes its pose. */
    const val CONFIRM_GRACE_NS = 500_000_000L

    /** Longest time between two samples of one window. */
    const val MAX_GAP_NS = 1_000_000_000L
}

/**
 * Values of the samples of the newest [Steadiness.WINDOW_NS], oldest first; the oldest may lie
 * before the window. A gap of more than [Steadiness.MAX_GAP_NS] restarts the window.
 */
class SampleWindow<T> {
    /** Times of the samples in ns, oldest first. */
    private val times = ArrayDeque<Long>()

    private val items = ArrayDeque<T>()

    /** Values of the samples, oldest first. */
    val values: List<T> get() = items

    /** Time in ns of the newest sample; null without samples. */
    val newestTimeNs: Long? get() = times.lastOrNull()

    /** Whether the samples span the whole window. */
    val covered: Boolean get() = times.isNotEmpty() && times.first() <= times.last() - Steadiness.WINDOW_NS

    /** Adds [value] sampled at [timeNs]; returns false and ignores it when it is not newer than the newest sample. */
    fun add(timeNs: Long, value: T): Boolean {
        val newest = times.lastOrNull()
        if (newest != null && timeNs <= newest) return false
        if (newest != null && timeNs - newest > Steadiness.MAX_GAP_NS) {
            times.clear()
            items.clear()
        }
        times.addLast(timeNs)
        items.addLast(value)
        // Drops the oldest sample while the next one still lies at or before the window's start.
        val start = timeNs - Steadiness.WINDOW_NS
        while (times.size > 1 && times[1] <= start) {
            times.removeFirst()
            items.removeFirst()
        }
        return true
    }
}

/** What a calibration step reports about the phone's pose. */
enum class StepStatus {
    /** The device has no game rotation vector sensor. */
    NO_SENSOR,

    /** No orientation sample has arrived yet. */
    WAITING,

    /** The camera axis is more than [AimTracker.UPRIGHT_LIMIT_DEG] from the horizontal. */
    NOT_UPRIGHT,

    /** The pose has not stayed steady for [Steadiness.WINDOW_NS]. */
    UNSTEADY,

    /** The pose is steady. */
    READY,
}

/** The calibration steps, in their order. */
enum class StepKind { AIM, GRIP }

/**
 * State of the open calibration step: its [kind], its [number] among [count] steps, the phone's
 * [status], and whether a confirm would take the pose.
 */
data class CalibrationStep(
    val kind: StepKind,
    val number: Int,
    val count: Int,
    val status: StepStatus,
    val canConfirm: Boolean = false,
)

/** Returns true when this sample's quaternion is finite and not zero. */
internal fun RotationSample.isUsable(): Boolean {
    val squared = x * x + y * y + z * z + w * w
    return squared.isFinite() && squared > 1e-6f
}

/** Returns [degrees] as the same angle in [−180, 180). */
fun wrapDegrees(degrees: Double): Double = ((degrees + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
