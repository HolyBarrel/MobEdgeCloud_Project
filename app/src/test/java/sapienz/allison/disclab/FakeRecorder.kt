package sapienz.allison.disclab

import sapienz.allison.disclab.capture.MotionRecorder
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.SensorDetails
import sapienz.allison.disclab.capture.SensorInfo
import sapienz.allison.disclab.capture.StreamStats

/** Mock [MotionRecorder] that logs calls in [calls] and returns [stats] from [finishGesture]. */
class FakeRecorder : MotionRecorder {
    override val deviceModel = "Test Phone"

    override val sensors = listOf(
        SensorInfo(
            MotionStream.ACCELEROMETER,
            SensorDetails("android.sensor.accelerometer", "Fake accel", "Mock", 1, 0.01f, 78f, 5_000, 5_000),
        ),
        SensorInfo(MotionStream.GYROSCOPE, details = null),
        SensorInfo(MotionStream.GAME_ROTATION_VECTOR, details = null),
    )

    override var eventsWhileStopped = 0

    val stats = listOf(StreamStats(MotionStream.ACCELEROMETER, 120, 200.0, 2.0, 4.0, dropped = 0))

    /** Names of the called methods, in call order. */
    val calls = mutableListOf<String>()

    override fun start() { calls += "start" }

    override fun stop() { calls += "stop" }

    override fun beginGesture() { calls += "begin" }

    override fun finishGesture(): List<StreamStats> {
        calls += "finish"
        return stats
    }

    override fun discardGesture() { calls += "discard" }

    override fun close() { calls += "close" }
}
