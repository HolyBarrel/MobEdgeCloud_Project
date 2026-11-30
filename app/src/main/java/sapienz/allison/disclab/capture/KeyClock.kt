package sapienz.allison.disclab.capture

/**
 * Converts key event times in ms (uptimeMillis base) to the sample clock in ns
 * (elapsedRealtimeNanos base).
 */
object KeyClock {
    private const val NS_PER_MS = 1_000_000L

    /**
     * Returns the offset in ns from the key clock to the sample clock, given simultaneous readings
     * [elapsedRealtimeNs] in ns and [uptimeMs] in ms.
     */
    fun offsetNs(elapsedRealtimeNs: Long, uptimeMs: Long): Long =
        elapsedRealtimeNs - uptimeMs * NS_PER_MS

    /** Returns the key time [keyTimeMs] on the sample clock in ns, using [offsetNs]. */
    fun toSampleClockNs(keyTimeMs: Long, offsetNs: Long): Long = keyTimeMs * NS_PER_MS + offsetNs
}
