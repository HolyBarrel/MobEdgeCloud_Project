package sapienz.allison.disclab.capture

/** Builds a [ThrowRecording] from one gesture's key times and samples. */
object RecordingBuilder {
    /** Longest span in ms kept before the press. */
    const val PRE_ROLL_MS = 500L

    /** Longest span in ms kept after the release. */
    const val TAIL_MS = 200L

    private const val NS_PER_MS = 1_000_000L

    /**
     * Returns the recording of a throw pressed at [pressTimeMs] and released at [releaseTimeMs],
     * both key times in ms (uptimeMillis base) that [keyClockOffsetNs] converts to the sample
     * clock.
     *
     * Keeps the samples of [samples] timestamped from [PRE_ROLL_MS] before the press to [TAIL_MS]
     * after the release, lists the streams that [sensors] marks as missing, and records
     * [calibration].
     */
    fun build(
        recordingId: String,
        createdAtUtc: String,
        app: AppInfo,
        device: DeviceInfo,
        pressTimeMs: Long,
        releaseTimeMs: Long,
        keyClockOffsetNs: Long,
        sensors: List<SensorInfo>,
        samples: List<StreamSamples>,
        calibration: RecordingCalibration,
    ): ThrowRecording {
        val pressTimeNs = KeyClock.toSampleClockNs(pressTimeMs, keyClockOffsetNs)
        val releaseTimeNs = KeyClock.toSampleClockNs(releaseTimeMs, keyClockOffsetNs)
        val preRollNs = PRE_ROLL_MS * NS_PER_MS
        val tailNs = TAIL_MS * NS_PER_MS
        val window = (pressTimeNs - preRollNs)..(releaseTimeNs + tailNs)
        return ThrowRecording(
            formatVersion = ThrowRecording.FORMAT_VERSION,
            recordingId = recordingId,
            createdAtUtc = createdAtUtc,
            app = app,
            device = device,
            timeBase = TimeBase.of(keyClockOffsetNs),
            pressTimeNs = pressTimeNs,
            releaseTimeNs = releaseTimeNs,
            preRollNs = preRollNs,
            tailNs = tailNs,
            streams = sensors.mapNotNull { (stream, details) ->
                details?.let { stream.record(it, samples.firstOrNull { s -> s.stream == stream }, window) }
            },
            missingStreams = sensors.filter { it.details == null }.map { it.stream.id },
            calibration = calibration,
        )
    }

    /** Returns this stream's entry with the samples of [samples] timestamped inside [window]. */
    private fun MotionStream.record(
        details: SensorDetails,
        samples: StreamSamples?,
        window: LongRange,
    ): StreamRecording {
        val timestampsNs = ArrayList<Long>()
        val values = ArrayList<List<Float?>>()
        if (samples != null) {
            for (index in samples.timestampsNs.indices) {
                val timeNs = samples.timestampsNs[index]
                if (timeNs !in window) continue
                timestampsNs += timeNs
                values += List(width) { axis ->
                    samples.values[index * width + axis].takeIf { it.isFinite() }
                }
            }
        }
        return StreamRecording(
            stream = id,
            unit = unit,
            components = components,
            sensor = details,
            droppedSamples = samples?.dropped ?: 0,
            timestampsNs = timestampsNs,
            values = values,
        )
    }
}
