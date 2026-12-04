package sapienz.allison.disclab.capture

/** Mock sensor metadata for [stream]. */
fun mockDetails(stream: MotionStream) = SensorDetails(
    type = "android.sensor.${stream.id}",
    name = "Mock ${stream.id}",
    vendor = "Mock",
    version = 1,
    resolution = 0.01f,
    maximumRange = 78f,
    minDelayUs = 2_500,
    requestedPeriodUs = 5_000,
)

/** Mock sensor list in which only [available] streams have a sensor. */
fun mockSensors(vararg available: MotionStream) =
    MotionStream.entries.map { SensorInfo(it, if (it in available) mockDetails(it) else null) }

/**
 * Mock samples of [stream] with the timestamps [timesNs]; value k of the sample at index i is
 * i + k / 10.
 */
fun mockSamples(stream: MotionStream, timesNs: List<Long>, dropped: Int = 0) = StreamSamples(
    stream = stream,
    timestampsNs = timesNs.toLongArray(),
    values = FloatArray(timesNs.size * stream.width) { (it / stream.width) + (it % stream.width) / 10f },
    dropped = dropped,
    meanLagMs = 2.0,
    maxLagMs = 4.0,
)

/** Mock samples of [stream] every [periodNs] from [fromNs] to [toNs], both included. */
fun mockSamples(stream: MotionStream, fromNs: Long, toNs: Long, periodNs: Long) =
    mockSamples(stream, (fromNs..toNs step periodNs).toList())

/** Key-down time of [mockRecording] in ms (uptimeMillis base). */
const val MOCK_PRESS_MS = 1_000L

/** Key-up time of [mockRecording] in ms (uptimeMillis base). */
const val MOCK_RELEASE_MS = 1_600L

/** Key clock offset of [mockRecording] in ns. */
const val MOCK_OFFSET_NS = 7_000_000_000L

/** Key-down time of [mockRecording] in ns on the sample clock. */
const val MOCK_PRESS_NS = 8_000_000_000L

/** Key-up time of [mockRecording] in ns on the sample clock. */
const val MOCK_RELEASE_NS = 8_600_000_000L

/** Mock recording of a throw on a device with [sensors] that delivered [samples]. */
fun mockRecording(
    sensors: List<SensorInfo>,
    samples: List<StreamSamples>,
    calibration: RecordingCalibration = RecordingCalibration(aim = null, grip = null),
) = RecordingBuilder.build(
    recordingId = "00000000-0000-4000-8000-000000000001",
    createdAtUtc = "2026-11-30T10:15:30Z",
    app = AppInfo(versionName = "1.0", versionCode = 1),
    device = DeviceInfo(manufacturer = "Mock", model = "Phone", androidRelease = "16", sdkInt = 36),
    pressTimeMs = MOCK_PRESS_MS,
    releaseTimeMs = MOCK_RELEASE_MS,
    keyClockOffsetNs = MOCK_OFFSET_NS,
    sensors = sensors,
    samples = samples,
    calibration = calibration,
)

/** Mock calibration: an aim taken 5 s and a grip taken 2 s before the mock press. */
val MOCK_CALIBRATION = RecordingCalibration(
    aim = AimRecord(headingDeg = 91.5, elevationDeg = -2.25, takenAtNs = MOCK_PRESS_NS - 5_000_000_000),
    grip = GripRecord(x = 0.5, y = -0.5, z = 0.5, w = 0.5, takenAtNs = MOCK_PRESS_NS - 2_000_000_000),
)
