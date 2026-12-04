package sapienz.allison.disclab.capture

/** Figures of one stream of a recording. */
data class StreamSummary(
    val stream: MotionStream,
    /** Number of samples in the recording. */
    val samples: Int,
    /** Number of samples timestamped before the press. */
    val beforePress: Int,
    /** Number of samples timestamped after the release. */
    val afterRelease: Int,
    /** Time in ms from the first sample to the press; 0 without a sample before the press. */
    val preRollMs: Double,
    /** Time in ms from the release to the last sample; 0 without a sample after the release. */
    val tailMs: Double,
    /** Mean sampling rate in Hz; null with fewer than two samples or a zero span. */
    val rateHz: Double?,
    /** Sampling rate in Hz that the app requested; null when the requested period is not positive. */
    val requestedRateHz: Double?,
    /** Mean time in ms between consecutive samples; null with fewer than two samples. */
    val meanGapMs: Double?,
    /** Largest time in ms between consecutive samples; null with fewer than two samples. */
    val maxGapMs: Double?,
    /** True when every timestamp is greater than the one before it. */
    val increasing: Boolean,
    /** Mean delivery lag in ms; null when unknown. */
    val meanLagMs: Double?,
    /** Maximum delivery lag in ms; null when unknown. */
    val maxLagMs: Double?,
    /** Number of samples discarded because the gesture log was full. */
    val dropped: Int,
)

/** Figures of one recording. */
data class RecordingSummary(
    val recordingId: String,
    val formatVersion: Int,
    /** Size of the recording's JSON text in bytes. */
    val jsonBytes: Int,
    /** Offset in ms from the key clock to the sample clock. */
    val keyClockOffsetMs: Long,
    /** Time in ms from the press to the release. */
    val heldMs: Long,
    /** Longest span in ms kept before the press. */
    val preRollLimitMs: Long,
    /** Longest span in ms kept after the release. */
    val tailLimitMs: Long,
    /**
     * True when the release is not before the press and every stream, with at least one present,
     * has its first timestamp at or before the press and its last at or after the release.
     */
    val pressAndReleaseInsideEveryStream: Boolean,
    /** Whether the recording holds an aim. */
    val hasAim: Boolean,
    /** Whether the recording holds a grip. */
    val hasGrip: Boolean,
    val streams: List<StreamSummary>,
) {
    companion object {
        private const val NS_PER_MS = 1_000_000L

        /**
         * Returns the summary of [recording]; takes the delivery lags from [samples] and the JSON
         * size from [jsonBytes].
         */
        fun of(
            recording: ThrowRecording,
            samples: List<StreamSamples>,
            jsonBytes: Int,
        ): RecordingSummary {
            val releaseNs = recording.releaseTimeNs
            return RecordingSummary(
                recordingId = recording.recordingId,
                formatVersion = recording.formatVersion,
                jsonBytes = jsonBytes,
                keyClockOffsetMs = recording.timeBase.keyClockOffsetNs / NS_PER_MS,
                heldMs = (releaseNs - recording.pressTimeNs) / NS_PER_MS,
                preRollLimitMs = recording.preRollNs / NS_PER_MS,
                tailLimitMs = recording.tailNs / NS_PER_MS,
                pressAndReleaseInsideEveryStream = recording.pressTimeNs <= releaseNs &&
                    recording.streams.isNotEmpty() &&
                    recording.streams.all { stream ->
                        val times = stream.timestampsNs
                        times.isNotEmpty() &&
                            times.first() <= recording.pressTimeNs &&
                            times.last() >= releaseNs
                    },
                hasAim = recording.calibration.aim != null,
                hasGrip = recording.calibration.grip != null,
                streams = recording.streams.mapNotNull { stream ->
                    MotionStream.entries.firstOrNull { it.id == stream.stream }?.let { motionStream ->
                        summarize(
                            motionStream,
                            stream,
                            recording,
                            samples.firstOrNull { it.stream == motionStream },
                        )
                    }
                },
            )
        }

        private fun summarize(
            motionStream: MotionStream,
            stream: StreamRecording,
            recording: ThrowRecording,
            samples: StreamSamples?,
        ): StreamSummary {
            val times = stream.timestampsNs
            val gapsNs = times.zipWithNext { earlier, later -> later - earlier }
            val spanNs = if (times.size >= 2) times.last() - times.first() else 0L
            val preRollNs = if (times.isEmpty()) 0L else recording.pressTimeNs - times.first()
            val tailNs = if (times.isEmpty()) 0L else times.last() - recording.releaseTimeNs
            return StreamSummary(
                stream = motionStream,
                samples = times.size,
                beforePress = times.count { it < recording.pressTimeNs },
                afterRelease = times.count { it > recording.releaseTimeNs },
                preRollMs = preRollNs.coerceAtLeast(0).toMs(),
                tailMs = tailNs.coerceAtLeast(0).toMs(),
                rateHz = if (spanNs > 0) gapsNs.size * 1e9 / spanNs else null,
                requestedRateHz = stream.sensor.requestedPeriodUs.takeIf { it > 0 }?.let { 1e6 / it },
                meanGapMs = if (gapsNs.isEmpty()) null else spanNs.toMs() / gapsNs.size,
                maxGapMs = gapsNs.maxOrNull()?.toMs(),
                increasing = gapsNs.all { it > 0 },
                meanLagMs = samples?.meanLagMs,
                maxLagMs = samples?.maxLagMs,
                dropped = stream.droppedSamples,
            )
        }

        /** Returns this time in ns as ms. */
        private fun Long.toMs(): Double = this / 1e6
    }
}
