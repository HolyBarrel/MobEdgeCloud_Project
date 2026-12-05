package sapienz.allison.disclab

import sapienz.allison.disclab.capture.MotionRecorder
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RotationSample
import sapienz.allison.disclab.capture.StreamSamples
import sapienz.allison.disclab.capture.mockSensors

/**
 * Mock [MotionRecorder] with the sensors of [streams], an accelerometer only by default; logs calls
 * in [calls] and returns [samples] from [finishGesture], [offsetNs] from [keyClockOffsetNs] and
 * [rotation] from [latestRotation].
 */
class FakeRecorder(
    vararg streams: MotionStream = arrayOf(MotionStream.ACCELEROMETER),
) : MotionRecorder {
    override val sensors = mockSensors(*streams)

    /** Sample returned by [latestRotation]. */
    var rotation: RotationSample? = null

    override var eventsWhileStopped = 0

    /** Offset in ns from the key clock to the sample clock. */
    var offsetNs = 0L

    /** Samples of the gesture log. */
    var samples = emptyList<StreamSamples>()

    /** Names of the called methods, in call order. */
    val calls = mutableListOf<String>()

    override fun start() { calls += "start" }

    override fun stop() { calls += "stop" }

    override fun latestRotation() = rotation

    override fun keyClockOffsetNs(): Long {
        calls += "offset"
        return offsetNs
    }

    /** Press time in ns passed to the last [beginGesture]; null before the first. */
    var beginPressTimeNs: Long? = null
        private set

    override fun beginGesture(pressTimeNs: Long) {
        calls += "begin"
        beginPressTimeNs = pressTimeNs
    }

    override fun finishGesture(): List<StreamSamples> {
        calls += "finish"
        return samples
    }

    override fun discardGesture() { calls += "discard" }

    override fun close() { calls += "close" }
}
