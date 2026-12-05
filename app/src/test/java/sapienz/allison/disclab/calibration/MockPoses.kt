package sapienz.allison.disclab.calibration

import sapienz.allison.disclab.capture.RotationSample
import kotlin.math.cos
import kotlin.math.sin

/** Quaternion (x, y, z, w) of a right-hand rotation by [degrees] about the unit [axis]. */
private fun rotation(axis: DoubleArray, degrees: Double): DoubleArray {
    val half = Math.toRadians(degrees) / 2
    return doubleArrayOf(axis[0] * sin(half), axis[1] * sin(half), axis[2] * sin(half), cos(half))
}

/** Product of the quaternions [a] and [b], which applies [b] first. */
private fun times(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
    a[3] * b[0] + b[3] * a[0] + a[1] * b[2] - a[2] * b[1],
    a[3] * b[1] + b[3] * a[1] + a[2] * b[0] - a[0] * b[2],
    a[3] * b[2] + b[3] * a[2] + a[0] * b[1] - a[1] * b[0],
    a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2],
)

private val X = doubleArrayOf(1.0, 0.0, 0.0)
private val Z = doubleArrayOf(0.0, 0.0, 1.0)

/**
 * Mock sample at [timeMs] of a phone held upright in portrait with its back camera at [headingDeg] and
 * [elevationDeg], turned by [rollDeg] about the camera axis.
 */
fun mockPose(headingDeg: Double, elevationDeg: Double = 0.0, timeMs: Long = 0, rollDeg: Double = 0.0): RotationSample {
    // Stands the phone up facing the frame's y axis, tilts it, turns it to the heading and rolls it about the camera axis.
    val q = times(times(rotation(Z, headingDeg - 90.0), rotation(X, 90.0 + elevationDeg)), rotation(Z, rollDeg))
    return RotationSample(timeMs * 1_000_000, q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat())
}

/**
 * Mock sample at [timeMs] of a phone tilted by [tiltDeg] about its x axis from lying flat with the
 * screen up, then turned by [yawDeg] about the vertical.
 */
fun mockOrientation(tiltDeg: Double, yawDeg: Double = 0.0, timeMs: Long = 0): RotationSample {
    val q = times(rotation(Z, yawDeg), rotation(X, tiltDeg))
    return RotationSample(timeMs * 1_000_000, q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat())
}
