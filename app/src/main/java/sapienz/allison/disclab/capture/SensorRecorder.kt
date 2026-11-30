package sapienz.allison.disclab.capture

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import sapienz.allison.disclab.capture.SampleBuffer.WhenFull

/** [MotionRecorder] that receives events from [sensorManager] on a background thread. */
class SensorRecorder(private val sensorManager: SensorManager) : MotionRecorder {
    /** Buffers and delivery-lag totals of one stream. */
    private class Channel(val stream: MotionStream, val sensor: Sensor) {
        /** Most recent samples outside a gesture. */
        val preRoll = SampleBuffer(PRE_ROLL_CAPACITY, stream.width, WhenFull.OVERWRITE_OLDEST)

        /** Samples of the current or last gesture. */
        val gesture = SampleBuffer(GESTURE_CAPACITY, stream.width, WhenFull.DROP_NEWEST)

        /** Sum of delivery lags in ns since the gesture began. */
        var lagSumNs = 0L

        /** Maximum delivery lag in ns since the gesture began. */
        var lagMaxNs = 0L

        /** Number of delivery lags summed in [lagSumNs]. */
        var lagCount = 0

        /** Returns a copy of [gesture] with its delivery statistics. */
        fun samples() = StreamSamples(
            stream = stream,
            timestampsNs = gesture.copyTimes(),
            values = gesture.copyValues(),
            dropped = gesture.dropped,
            meanLagMs = if (lagCount > 0) lagSumNs / lagCount / 1e6 else null,
            maxLagMs = if (lagCount > 0) lagMaxNs / 1e6 else null,
        )
    }

    /** Each stream with its default sensor, or null when the device lacks it. */
    private val found = MotionStream.entries.map { it to sensorManager.getDefaultSensor(it.sensorType) }

    override val sensors = found.map { (stream, sensor) -> SensorInfo(stream, sensor?.details()) }

    /** Channels of the available sensors. */
    private val channels = found.mapNotNull { (stream, sensor) -> sensor?.let { Channel(stream, it) } }

    /** Thread on which sensor events are delivered. */
    private val thread = HandlerThread("DiscLab sensors").apply { start() }

    private val handler = Handler(thread.looper)

    /** Guards all mutable state of this recorder and its channels. */
    private val lock = Any()

    /** True between [start] and [stop]. */
    private var running = false

    /** True between [beginGesture] and [finishGesture] or [discardGesture]. */
    private var recordingGesture = false

    /** elapsedRealtimeNanos at the end of the last [stop]. */
    private var stoppedAtNs = 0L

    /** Number of events received while stopped with a timestamp after [stoppedAtNs]. */
    private var strayEvents = 0

    override val eventsWhileStopped: Int
        get() = synchronized(lock) { strayEvents }

    /** Copies each event's timestamp and values into its channel's pre-roll or gesture log. */
    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val lagNs = SystemClock.elapsedRealtimeNanos() - event.timestamp
            val channel = channels.firstOrNull { it.sensor.type == event.sensor.type } ?: return
            synchronized(lock) {
                when {
                    // Events sampled before stop() returned are not counted.
                    !running -> if (event.timestamp > stoppedAtNs) strayEvents++

                    recordingGesture -> {
                        channel.gesture.add(event.timestamp, event.values)
                        channel.lagSumNs += lagNs
                        channel.lagMaxNs = maxOf(channel.lagMaxNs, lagNs)
                        channel.lagCount++
                    }

                    else -> channel.preRoll.add(event.timestamp, event.values)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    /** Clears the pre-rolls and registers each available sensor at [SAMPLING_PERIOD_US]. */
    override fun start() {
        synchronized(lock) {
            if (running) return
            channels.forEach { it.preRoll.clear() }
            running = true
        }
        channels.forEach {
            sensorManager.registerListener(listener, it.sensor, SAMPLING_PERIOD_US, handler)
        }
    }

    /** Unregisters the listener, then records [stoppedAtNs]. */
    override fun stop() {
        sensorManager.unregisterListener(listener)
        synchronized(lock) {
            running = false
            stoppedAtNs = SystemClock.elapsedRealtimeNanos()
        }
    }

    override fun keyClockOffsetNs(): Long =
        KeyClock.offsetNs(SystemClock.elapsedRealtimeNanos(), SystemClock.uptimeMillis())

    /** Starts the gesture log with the pre-roll samples from the last [PRE_ROLL_SPAN_MS]. */
    override fun beginGesture() = synchronized(lock) {
        val sinceNs = SystemClock.elapsedRealtimeNanos() - PRE_ROLL_SPAN_MS * 1_000_000
        channels.forEach {
            it.gesture.clear()
            it.preRoll.moveTo(it.gesture, sinceNs)
            it.lagSumNs = 0
            it.lagMaxNs = 0
            it.lagCount = 0
        }
        recordingGesture = true
    }

    override fun finishGesture(): List<StreamSamples> = synchronized(lock) {
        recordingGesture = false
        channels.map { it.samples() }
    }

    override fun discardGesture() = synchronized(lock) {
        recordingGesture = false
        channels.forEach { it.gesture.clear() }
    }

    /** Stops streaming and quits [thread]. */
    override fun close() {
        stop()
        thread.quitSafely()
    }

    /** Returns this sensor's metadata. */
    private fun Sensor.details() = SensorDetails(
        type = stringType,
        name = name,
        vendor = vendor,
        version = version,
        resolution = resolution,
        maximumRange = maximumRange,
        minDelayUs = minDelay,
        requestedPeriodUs = SAMPLING_PERIOD_US,
    )

    private companion object {
        /** Requested sampling period in µs (200 Hz). */
        const val SAMPLING_PERIOD_US = 5_000

        /** Sampling rate in Hz used to size the buffers. */
        const val MAX_EXPECTED_RATE_HZ = 500

        /** Longest accepted time in ms from a key event to the call that handles it. */
        const val KEY_DELIVERY_MS = 500L

        /** Time span in ms of pre-roll samples moved into the gesture log. */
        const val PRE_ROLL_SPAN_MS = RecordingBuilder.PRE_ROLL_MS + KEY_DELIVERY_MS

        /** Pre-roll capacity in samples. */
        const val PRE_ROLL_CAPACITY = (MAX_EXPECTED_RATE_HZ * PRE_ROLL_SPAN_MS / 1000).toInt()

        /**
         * Gesture log capacity in samples: the pre-roll span, [CaptureMachine.MAX_HOLD_MS], the
         * tail and one more [KEY_DELIVERY_MS].
         */
        const val GESTURE_CAPACITY = (
            MAX_EXPECTED_RATE_HZ *
                (PRE_ROLL_SPAN_MS + CaptureMachine.MAX_HOLD_MS + RecordingBuilder.TAIL_MS + KEY_DELIVERY_MS) /
                1000
            ).toInt()
    }
}

/** Android sensor type constant of this stream. */
private val MotionStream.sensorType: Int
    get() = when (this) {
        MotionStream.ACCELEROMETER -> Sensor.TYPE_ACCELEROMETER
        MotionStream.GYROSCOPE -> Sensor.TYPE_GYROSCOPE
        MotionStream.GAME_ROTATION_VECTOR -> Sensor.TYPE_GAME_ROTATION_VECTOR
    }
