package sapienz.allison.disclab.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests [KeyClock]; clock readings are arbitrary values. */
class KeyClockTest {
    @Test
    fun theOffsetIsZeroWhenBothClocksAgree() {
        assertEquals(0L, KeyClock.offsetNs(elapsedRealtimeNs = 5_000_000_000, uptimeMs = 5_000))
    }

    @Test
    fun theOffsetIsTheTimeTheSampleClockIsAhead() {
        // The device slept for 90 s, which only the sample clock counted.
        val offsetNs = KeyClock.offsetNs(elapsedRealtimeNs = 100_000_123_456, uptimeMs = 10_000)

        assertEquals(90_000_123_456, offsetNs)
    }

    @Test
    fun aKeyTimeConvertsToNanosecondsPlusTheOffset() {
        assertEquals(1_234_000_000L, KeyClock.toSampleClockNs(keyTimeMs = 1_234, offsetNs = 0))
        assertEquals(91_234_000_789L, KeyClock.toSampleClockNs(keyTimeMs = 1_234, offsetNs = 90_000_000_789))
    }

    @Test
    fun aKeyTimeAtTheClockReadingConvertsToTheSampleClockReading() {
        val offsetNs = KeyClock.offsetNs(elapsedRealtimeNs = 143_500_000_000_000, uptimeMs = 143_004_828)

        assertEquals(143_500_000_000_000, KeyClock.toSampleClockNs(143_004_828, offsetNs))
    }

    @Test
    fun conversionKeepsTheTimeBetweenTwoKeyEvents() {
        val offsetNs = 90_000_000_789L
        val pressNs = KeyClock.toSampleClockNs(143_004_828, offsetNs)
        val releaseNs = KeyClock.toSampleClockNs(143_006_228, offsetNs)

        assertEquals(1_400_000_000L, releaseNs - pressNs)
    }
}
