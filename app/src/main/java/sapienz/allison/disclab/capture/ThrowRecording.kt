package sapienz.allison.disclab.capture

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * One captured throw in recording format [formatVersion]; all times are in ns on the clock that
 * [timeBase] names.
 */
@Serializable
data class ThrowRecording(
    val formatVersion: Int,
    /** UUID of this recording. */
    val recordingId: String,
    /** Wall-clock creation time in UTC, ISO 8601. */
    val createdAtUtc: String,
    val app: AppInfo,
    val device: DeviceInfo,
    val timeBase: TimeBase,
    /** Key-down time in ns. */
    val pressTimeNs: Long,
    /** Key-up time in ns. */
    val releaseTimeNs: Long,
    /** Longest span in ns kept before [pressTimeNs]. */
    val preRollNs: Long,
    /** Longest span in ns kept after [releaseTimeNs]. */
    val tailNs: Long,
    /** One entry per stream the device has. */
    val streams: List<StreamRecording>,
    /** [MotionStream.id] of each stream the device lacks. */
    val missingStreams: List<String>,
    /** Calibration data; null in format 1. */
    val calibration: JsonObject?,
) {
    companion object {
        /** Format version written by this app. */
        const val FORMAT_VERSION = 1
    }
}

/** Version of the app that made a recording. */
@Serializable
data class AppInfo(val versionName: String, val versionCode: Long)

/** Device that made a recording; [androidRelease] and [sdkInt] are its Android version. */
@Serializable
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
)

/** Clocks of a recording. */
@Serializable
data class TimeBase(
    /** Clock of every time in the recording. */
    val clock: String,
    /** Unit of every time in the recording. */
    val unit: String,
    /** Clock that stamped the key events. */
    val keyClock: String,
    /** Offset in ns that was added to the key times, sampled when the press was handled. */
    val keyClockOffsetNs: Long,
) {
    companion object {
        /** Returns the time base of format 1 with [keyClockOffsetNs]. */
        fun of(keyClockOffsetNs: Long) = TimeBase(
            clock = "android.os.SystemClock.elapsedRealtimeNanos",
            unit = "ns",
            keyClock = "android.os.SystemClock.uptimeMillis",
            keyClockOffsetNs = keyClockOffsetNs,
        )
    }
}

/** Samples of one stream in a recording, oldest first. */
@Serializable
data class StreamRecording(
    /** [MotionStream.id] of the stream. */
    val stream: String,
    /** Unit of the values. */
    val unit: String,
    /** Names of the values of one sample, in order. */
    val components: List<String>,
    val sensor: SensorDetails,
    /** Number of samples discarded because the gesture log was full. */
    val droppedSamples: Int,
    /** One timestamp per sample in ns. */
    val timestampsNs: List<Long>,
    /** One list per sample, ordered as [components]; null stands for a non-finite value. */
    val values: List<List<Float?>>,
)

/** JSON encoding of [ThrowRecording]. */
object RecordingJson {
    /** Returns [recording] as JSON text. */
    fun encode(recording: ThrowRecording): String =
        Json.encodeToString(ThrowRecording.serializer(), recording)

    /**
     * Returns the recording in [text]; throws when a field is missing, unknown or mistyped, or
     * when the format version is not [ThrowRecording.FORMAT_VERSION].
     */
    fun decode(text: String): ThrowRecording {
        val recording = Json.decodeFromString(ThrowRecording.serializer(), text)
        require(recording.formatVersion == ThrowRecording.FORMAT_VERSION) {
            "unsupported format version ${recording.formatVersion}"
        }
        return recording
    }
}
