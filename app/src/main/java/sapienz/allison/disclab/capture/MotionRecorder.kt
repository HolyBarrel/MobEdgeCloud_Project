package sapienz.allison.disclab.capture

import kotlinx.serialization.Serializable

/**
 * Motion sensor stream in device axes (x right, y up, z out of the screen, natural orientation);
 * [id] names the stream in recordings, [unit] is the unit of its values and [components] names
 * the values of one sample in order.
 */
enum class MotionStream(val id: String, val unit: String, val components: List<String>) {
    /** `TYPE_ACCELEROMETER`: x, y, z in m/s², gravity included. */
    ACCELEROMETER("accelerometer", "m/s^2", listOf("x", "y", "z")),

    /** `TYPE_GYROSCOPE`: angular rate about x, y, z in rad/s. */
    GYROSCOPE("gyroscope", "rad/s", listOf("x", "y", "z")),

    /** `TYPE_GAME_ROTATION_VECTOR`: orientation quaternion x, y, z, w, unitless. */
    GAME_ROTATION_VECTOR("game_rotation_vector", "unitless", listOf("x", "y", "z", "w")),
    ;

    /** Number of values per sample. */
    val width: Int get() = components.size
}

/** Metadata of one sensor. */
@Serializable
data class SensorDetails(
    /** `Sensor.getStringType()`. */
    val type: String,
    val name: String,
    val vendor: String,
    val version: Int,
    /** Resolution in the stream's units; null when the sensor reports a value that isn't finite. */
    val resolution: Float?,
    /** Maximum range in the stream's units; null when the sensor reports a value that isn't finite. */
    val maximumRange: Float?,
    /** Shortest supported sampling period in µs; 0 for on-change sensors. */
    val minDelayUs: Int,
    /** Requested sampling period in µs. */
    val requestedPeriodUs: Int,
) {
    companion object {
        /** Returns the metadata of a sensor, with null for a [resolution] or [maximumRange] that isn't finite. */
        fun of(
            type: String,
            name: String,
            vendor: String,
            version: Int,
            resolution: Float,
            maximumRange: Float,
            minDelayUs: Int,
            requestedPeriodUs: Int,
        ) = SensorDetails(
            type = type,
            name = name,
            vendor = vendor,
            version = version,
            resolution = resolution.takeIf { it.isFinite() },
            maximumRange = maximumRange.takeIf { it.isFinite() },
            minDelayUs = minDelayUs,
            requestedPeriodUs = requestedPeriodUs,
        )
    }
}

/** A [stream] and its sensor's [details], or null [details] when the device lacks the sensor. */
data class SensorInfo(val stream: MotionStream, val details: SensorDetails?)

/** Samples of one stream over one gesture, oldest first, with their delivery statistics. */
class StreamSamples(
    val stream: MotionStream,
    /** One timestamp per sample in ns (elapsedRealtimeNanos base). */
    val timestampsNs: LongArray,
    /** [MotionStream.width] values per sample. */
    val values: FloatArray,
    /** Number of samples discarded because the gesture log was full. */
    val dropped: Int,
    /**
     * Mean delivery lag in ms (elapsedRealtimeNanos at delivery minus the sample timestamp) over
     * the samples delivered after the gesture began; null without such samples.
     */
    val meanLagMs: Double?,
    /** Maximum delivery lag in ms; null without samples delivered after the gesture began. */
    val maxLagMs: Double?,
)

/**
 * One game rotation vector sample: its timestamp [timeNs] in ns (elapsedRealtimeNanos base) and
 * its quaternion [x], [y], [z], [w].
 */
data class RotationSample(val timeNs: Long, val x: Float, val y: Float, val z: Float, val w: Float)

/**
 * Records motion sensor samples while started and keeps the samples of one gesture; sample
 * timestamps are in ns (elapsedRealtimeNanos base).
 */
interface MotionRecorder {
    /** One entry per [MotionStream], in declaration order. */
    val sensors: List<SensorInfo>

    /** Number of sensor events sampled while stopped. */
    val eventsWhileStopped: Int

    /** Starts streaming every available sensor into the pre-roll. */
    fun start()

    /** Stops streaming. */
    fun stop()

    /** Returns the newest game rotation vector sample since [start]; null before the first and without the sensor. */
    fun latestRotation(): RotationSample?

    /** Returns the current offset in ns from the key clock (uptimeMillis) to the sample clock. */
    fun keyClockOffsetNs(): Long

    /**
     * Moves the pre-roll samples taken from [RecordingBuilder.PRE_ROLL_MS] before [pressTimeNs]
     * onward into the gesture log and appends new samples to the log; [pressTimeNs] is in ns
     * (elapsedRealtimeNanos base).
     */
    fun beginGesture(pressTimeNs: Long)

    /**
     * Stops appending to the gesture log, refills the pre-roll with the log's newest samples and
     * returns the log's samples, one entry per available stream.
     */
    fun finishGesture(): List<StreamSamples>

    /** Stops appending to the gesture log, refills the pre-roll with its newest samples and clears it. */
    fun discardGesture()

    /** Stops streaming and releases the recorder's resources. */
    fun close()
}
