package sapienz.allison.disclab.capture

import sapienz.allison.disclab.capture.SampleBuffer.WhenFull

/**
 * Stores the samples of [streams] in one pre-roll ring per stream between gestures and in one
 * gesture log per stream during a gesture; all times are in ns (elapsedRealtimeNanos base); not
 * thread-safe.
 */
class SampleRouter(streams: List<MotionStream>) {
    /** Buffers and delivery-lag totals of one stream. */
    private class Channel(val stream: MotionStream) {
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

    /** One channel per stream, in the order of the streams. */
    private val channels = streams.map { Channel(it) }

    /** True between [start] and [stop]. */
    private var running = false

    /** True between [beginGesture] and [finishGesture] or [discardGesture]. */
    private var recordingGesture = false

    /** Time of the last [stop]. */
    private var stoppedAtNs = 0L

    /** Number of samples received while stopped with a timestamp after the last [stop]. */
    var eventsWhileStopped = 0
        private set

    /** Clears the pre-rolls and starts storing samples; returns false when already started. */
    fun start(): Boolean {
        if (running) return false
        channels.forEach { it.preRoll.clear() }
        running = true
        return true
    }

    /** Stops storing samples at [nowNs]. */
    fun stop(nowNs: Long) {
        running = false
        stoppedAtNs = nowNs
    }

    /**
     * Stores the sample [values] of [stream] taken at [timeNs] and delivered at [deliveredAtNs], in
     * the gesture log during a gesture and in the pre-roll otherwise; ignores other streams.
     */
    fun add(stream: MotionStream, timeNs: Long, values: FloatArray, deliveredAtNs: Long) {
        val channel = channels.firstOrNull { it.stream == stream } ?: return
        when {
            // Samples taken before the stop are not counted.
            !running -> if (timeNs > stoppedAtNs) eventsWhileStopped++

            recordingGesture -> {
                channel.gesture.add(timeNs, values)
                val lagNs = deliveredAtNs - timeNs
                channel.lagSumNs += lagNs
                channel.lagMaxNs = maxOf(channel.lagMaxNs, lagNs)
                channel.lagCount++
            }

            else -> channel.preRoll.add(timeNs, values)
        }
    }

    /**
     * Starts each gesture log with the pre-roll samples taken from [RecordingBuilder.PRE_ROLL_MS]
     * before [pressTimeNs] onward and resets the delivery lags.
     */
    fun beginGesture(pressTimeNs: Long) {
        val sinceNs = pressTimeNs - RecordingBuilder.PRE_ROLL_MS * NS_PER_MS
        channels.forEach {
            it.gesture.clear()
            it.preRoll.moveTo(it.gesture, sinceNs)
            it.lagSumNs = 0
            it.lagMaxNs = 0
            it.lagCount = 0
        }
        recordingGesture = true
    }

    /** Ends the gesture and returns a copy of each gesture log, in the order of the streams. */
    fun finishGesture(): List<StreamSamples> {
        endGesture()
        return channels.map { it.samples() }
    }

    /** Ends the gesture and clears the gesture logs. */
    fun discardGesture() {
        endGesture()
        channels.forEach { it.gesture.clear() }
    }

    /** Stops storing samples in the gesture logs and refills each pre-roll with its log's newest samples. */
    private fun endGesture() {
        if (!recordingGesture) return
        recordingGesture = false
        channels.forEach { it.gesture.copyNewestTo(it.preRoll) }
    }

    private companion object {
        const val NS_PER_MS = 1_000_000L

        /** Sampling rate in Hz used to size the buffers. */
        const val MAX_EXPECTED_RATE_HZ = 500

        /** Longest accepted time in ms from a key event to the call that handles it. */
        const val KEY_DELIVERY_MS = 500L

        /** Time span in ms that a pre-roll ring holds at [MAX_EXPECTED_RATE_HZ]. */
        const val PRE_ROLL_RING_MS = RecordingBuilder.PRE_ROLL_MS + KEY_DELIVERY_MS

        /** Pre-roll capacity in samples. */
        const val PRE_ROLL_CAPACITY = (MAX_EXPECTED_RATE_HZ * PRE_ROLL_RING_MS / 1000).toInt()

        /**
         * Gesture log capacity in samples: the ring span, [CaptureMachine.MAX_HOLD_MS], the tail
         * and one more [KEY_DELIVERY_MS].
         */
        const val GESTURE_CAPACITY = (
            MAX_EXPECTED_RATE_HZ *
                (PRE_ROLL_RING_MS + CaptureMachine.MAX_HOLD_MS + RecordingBuilder.TAIL_MS + KEY_DELIVERY_MS) /
                1000
            ).toInt()
    }
}
