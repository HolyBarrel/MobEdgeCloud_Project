package sapienz.allison.disclab.capture

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.capture.SampleBuffer.WhenFull

/** Tests [SampleBuffer]; timestamps are arbitrary ns values. */
class SampleBufferTest {
    private fun SampleBuffer.times() = (0 until size).map { timeAt(it) }

    private fun SampleBuffer.addAll(vararg times: Long) =
        times.forEach { add(it, floatArrayOf(it.toFloat(), -it.toFloat(), 0f)) }

    @Test
    fun ringWrapsAroundAndKeepsTheNewestInOrder() {
        val ring = SampleBuffer(capacity = 3, width = 3, WhenFull.OVERWRITE_OLDEST)
        ring.addAll(1, 2, 3, 4, 5)

        assertEquals(3, ring.size)
        assertEquals(listOf(3L, 4L, 5L), ring.times())
        assertEquals(4f, ring.valueAt(1, axis = 0))
        assertEquals(-5f, ring.valueAt(2, axis = 1))
        assertEquals(0, ring.dropped)
    }

    @Test
    fun logStopsAtItsCapacityAndCountsTheDrops() {
        val log = SampleBuffer(capacity = 3, width = 3, WhenFull.DROP_NEWEST)
        log.addAll(1, 2, 3, 4, 5)

        assertEquals(3, log.size)
        assertEquals(listOf(1L, 2L, 3L), log.times())
        assertEquals(2, log.dropped)
    }

    @Test
    fun movingAWrappedRingKeepsTimeOrderAndEmptiesIt() {
        val ring = SampleBuffer(capacity = 3, width = 3, WhenFull.OVERWRITE_OLDEST)
        val log = SampleBuffer(capacity = 10, width = 3, WhenFull.DROP_NEWEST)
        ring.addAll(1, 2, 3, 4)
        log.addAll(0)

        ring.moveTo(log)
        log.addAll(5)

        assertEquals(0, ring.size)
        assertEquals(listOf(0L, 2L, 3L, 4L, 5L), log.times())
        assertEquals(-3f, log.valueAt(2, axis = 1))
    }

    @Test
    fun movingSkipsSamplesBeforeTheCutoff() {
        val ring = SampleBuffer(capacity = 5, width = 3, WhenFull.OVERWRITE_OLDEST)
        val log = SampleBuffer(capacity = 10, width = 3, WhenFull.DROP_NEWEST)
        ring.addAll(1, 2, 3, 4)

        ring.moveTo(log, sinceNs = 3)

        assertEquals(0, ring.size)
        assertEquals(listOf(3L, 4L), log.times())
    }

    @Test
    fun copyingKeepsTheNewestSamplesThatFitAndLeavesTheSource() {
        val log = SampleBuffer(capacity = 10, width = 3, WhenFull.DROP_NEWEST)
        val target = SampleBuffer(capacity = 3, width = 3, WhenFull.DROP_NEWEST)
        log.addAll(1, 2, 3, 4, 5)

        log.copyNewestTo(target)

        assertEquals(listOf(3L, 4L, 5L), target.times())
        assertEquals(-4f, target.valueAt(1, axis = 1))
        assertEquals(0, target.dropped)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), log.times())
    }

    @Test
    fun extraValuesAreIgnoredAndMissingOnesAreNaN() {
        val buffer = SampleBuffer(capacity = 2, width = 4, WhenFull.DROP_NEWEST)
        buffer.add(1, floatArrayOf(1f, 2f, 3f))
        buffer.add(2, floatArrayOf(1f, 2f, 3f, 4f, 5f))

        assertTrue(buffer.valueAt(0, axis = 3).isNaN())
        assertEquals(4f, buffer.valueAt(1, axis = 3))
    }

    @Test
    fun clearEmptiesTheBufferAndResetsTheDrops() {
        val log = SampleBuffer(capacity = 1, width = 3, WhenFull.DROP_NEWEST)
        log.addAll(1, 2)
        log.clear()

        assertEquals(0, log.size)
        assertEquals(0, log.dropped)
        log.addAll(7)
        assertEquals(listOf(7L), log.times())
    }

    @Test
    fun copiesOfAWrappedRingAreInTimeOrder() {
        val ring = SampleBuffer(capacity = 3, width = 3, WhenFull.OVERWRITE_OLDEST)
        ring.addAll(1, 2, 3, 4)

        assertArrayEquals(longArrayOf(2, 3, 4), ring.copyTimes())
        assertArrayEquals(
            floatArrayOf(2f, -2f, 0f, 3f, -3f, 0f, 4f, -4f, 0f),
            ring.copyValues(),
            0f,
        )
    }

    @Test
    fun copiesOfAnEmptyBufferAreEmpty() {
        val log = SampleBuffer(capacity = 3, width = 3, WhenFull.DROP_NEWEST)

        assertEquals(0, log.copyTimes().size)
        assertEquals(0, log.copyValues().size)
    }
}
