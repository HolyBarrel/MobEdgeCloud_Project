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
    /** Mean sampling rate in Hz; null with fewer than two samples or a zero span. */
    val rateHz: Double?,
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
    /**
     * True when the release is not before the press and lies between the first and last
     * timestamps of every stream, with at least one stream present.
     */
    val releaseInsideEveryStream: Boolean,
    val streams: List<StreamSummary>,
) {
    companion object {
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
                keyClockOffsetMs = recording.timeBase.keyClockOffsetNs / 1_000_000,
                releaseInsideEveryStream = recording.pressTimeNs <= releaseNs &&
                    recording.streams.isNotEmpty() &&
                    recording.streams.all { stream ->
                        val times = stream.timestampsNs
                        times.isNotEmpty() && releaseNs in times.first()..times.last()
                    },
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
            val spanNs = if (times.size >= 2) times.last() - times.first() else 0L
            return StreamSummary(
                stream = motionStream,
                samples = times.size,
                beforePress = times.count { it < recording.pressTimeNs },
                afterRelease = times.count { it > recording.releaseTimeNs },
                rateHz = if (spanNs > 0) (times.size - 1) * 1e9 / spanNs else null,
                increasing = times.zipWithNext().all { (earlier, later) -> later > earlier },
                meanLagMs = samples?.meanLagMs,
                maxLagMs = samples?.maxLagMs,
                dropped = stream.droppedSamples,
            )
        }
    }
}
