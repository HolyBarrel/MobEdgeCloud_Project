package sapienz.allison.disclab.capture

/**
 * Fixed-capacity buffer of samples, each a timestamp in ns plus [width] float values, stored in
 * preallocated arrays; not thread-safe.
 */
class SampleBuffer(val capacity: Int, val width: Int, private val whenFull: WhenFull) {
    /** Behavior of [add] when the buffer is full. */
    enum class WhenFull {
        /** Replaces the oldest sample. */
        OVERWRITE_OLDEST,

        /** Discards the new sample and increments [dropped]. */
        DROP_NEWEST,
    }

    init {
        require(capacity > 0 && width > 0) { "capacity and width must be positive" }
    }

    /** Sample timestamps, indexed by array slot. */
    private val times = LongArray(capacity)

    /** Sample values, [width] per array slot. */
    private val values = FloatArray(capacity * width)

    /** Array slot of the oldest sample. */
    private var head = 0

    /** Number of stored samples. */
    var size = 0
        private set

    /** Number of samples discarded by [WhenFull.DROP_NEWEST]. */
    var dropped = 0
        private set

    /**
     * Appends [length] values of [src] starting at [offset], with timestamp [timeNs]; stores NaN
     * for values missing up to [width] and ignores values beyond it.
     */
    fun add(timeNs: Long, src: FloatArray, offset: Int = 0, length: Int = src.size - offset) {
        val slot: Int
        if (size < capacity) {
            slot = (head + size) % capacity
            size++
        } else if (whenFull == WhenFull.OVERWRITE_OLDEST) {
            slot = head
            head = (head + 1) % capacity
        } else {
            dropped++
            return
        }
        times[slot] = timeNs
        val base = slot * width
        for (axis in 0 until width) {
            values[base + axis] = if (axis < length) src[offset + axis] else Float.NaN
        }
    }

    /** Returns the timestamp of sample [index], oldest first. */
    fun timeAt(index: Int): Long = times[slotOf(index)]

    /** Returns value [axis] of sample [index], oldest first. */
    fun valueAt(index: Int, axis: Int): Float = values[slotOf(index) * width + axis]

    /**
     * Appends the samples timestamped at or after [sinceNs] to [target] in time order, then clears
     * this buffer.
     */
    fun moveTo(target: SampleBuffer, sinceNs: Long = Long.MIN_VALUE) {
        for (index in 0 until size) {
            val slot = slotOf(index)
            if (times[slot] >= sinceNs) target.add(times[slot], values, slot * width, width)
        }
        clear()
    }

    /** Appends copies of the newest samples, at most [target]'s capacity, to [target] in time order. */
    fun copyNewestTo(target: SampleBuffer) {
        for (index in maxOf(0, size - target.capacity) until size) {
            val slot = slotOf(index)
            target.add(times[slot], values, slot * width, width)
        }
    }

    /** Removes all samples and resets [dropped]. */
    fun clear() {
        head = 0
        size = 0
        dropped = 0
    }

    /** Returns a copy of the timestamps of all samples, oldest first. */
    fun copyTimes(): LongArray = LongArray(size) { times[slotOf(it)] }

    /** Returns a copy of the values of all samples, oldest first, [width] per sample. */
    fun copyValues(): FloatArray {
        val copy = FloatArray(size * width)
        for (index in 0 until size) {
            val from = slotOf(index) * width
            values.copyInto(copy, index * width, from, from + width)
        }
        return copy
    }

    /** Returns the array slot of sample [index]; throws when [index] is out of range. */
    private fun slotOf(index: Int): Int {
        if (index !in 0 until size) throw IndexOutOfBoundsException("index $index, size $size")
        return (head + index) % capacity
    }
}
