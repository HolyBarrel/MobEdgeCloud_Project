package sapienz.allison.disclab.capture

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

/**
 * [MotionRecorder] that receives events from [sensorManager] on a background thread and stores
 * them in a [SampleRouter].
 */
class SensorRecorder(private val sensorManager: SensorManager) : MotionRecorder {
    /** Each stream with its default sensor, or null when the device lacks it. */
    private val found = MotionStream.entries.map { it to sensorManager.getDefaultSensor(it.sensorType) }

    override val sensors = found.map { (stream, sensor) -> SensorInfo(stream, sensor?.details()) }

    /** Available sensors with their streams. */
    private val available = found.mapNotNull { (stream, sensor) -> sensor?.let { stream to it } }

    /** Streams of the available sensors by Android sensor type. */
    private val streamsByType = available.associate { (stream, sensor) -> sensor.type to stream }

    /** Samples of the available streams; guarded by [lock]. */
    private val router = SampleRouter(available.map { (stream, _) -> stream })

    /** Thread on which sensor events are delivered. */
    private val thread = HandlerThread("DiscLab sensors").apply { start() }

    private val handler = Handler(thread.looper)

    /** Guards [router]. */
    private val lock = Any()

    /** Newest game rotation vector sample since [start]; null before the first. */
    @Volatile
    private var newestRotation: RotationSample? = null

    override val eventsWhileStopped: Int
        get() = synchronized(lock) { router.eventsWhileStopped }

    /** Passes each event's stream, timestamp, values and delivery time to [router]. */
    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val deliveredAtNs = SystemClock.elapsedRealtimeNanos()
            val stream = streamsByType[event.sensor.type] ?: return
            synchronized(lock) { router.add(stream, event.timestamp, event.values, deliveredAtNs) }
            if (stream == MotionStream.GAME_ROTATION_VECTOR) {
                val v = event.values
                newestRotation = RotationSample(event.timestamp, v[0], v[1], v[2], v[3])
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    /** Clears the pre-rolls and registers each available sensor at [SAMPLING_PERIOD_US]. */
    override fun start() {
        if (!synchronized(lock) { router.start() }) return
        newestRotation = null
        available.forEach { (_, sensor) ->
            sensorManager.registerListener(listener, sensor, SAMPLING_PERIOD_US, handler)
        }
    }

    /** Unregisters the listener, then stops [router] at the current time. */
    override fun stop() {
        sensorManager.unregisterListener(listener)
        newestRotation = null
        synchronized(lock) { router.stop(SystemClock.elapsedRealtimeNanos()) }
    }

    override fun latestRotation(): RotationSample? = newestRotation

    override fun keyClockOffsetNs(): Long =
        KeyClock.offsetNs(SystemClock.elapsedRealtimeNanos(), SystemClock.uptimeMillis())

    override fun beginGesture(pressTimeNs: Long) = synchronized(lock) { router.beginGesture(pressTimeNs) }

    override fun finishGesture(): List<StreamSamples> = synchronized(lock) { router.finishGesture() }

    override fun discardGesture() = synchronized(lock) { router.discardGesture() }

    /** Stops streaming and quits [thread]. */
    override fun close() {
        stop()
        thread.quitSafely()
    }

    /** Returns this sensor's metadata. */
    private fun Sensor.details() = SensorDetails.of(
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
    }
}

/** Android sensor type constant of this stream. */
private val MotionStream.sensorType: Int
    get() = when (this) {
        MotionStream.ACCELEROMETER -> Sensor.TYPE_ACCELEROMETER
        MotionStream.GYROSCOPE -> Sensor.TYPE_GYROSCOPE
        MotionStream.GAME_ROTATION_VECTOR -> Sensor.TYPE_GAME_ROTATION_VECTOR
    }
