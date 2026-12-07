package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import sapienz.allison.disclab.network.PowerMode

/** Tests [RangeStats] on mock throw IDs and distances. */
class RangeStatsTest {
    @Test
    fun withoutThrowsAModeHasNoAttemptsAndNoDistances() {
        assertEquals(ModeStats(attempts = 0, lastM = null, bestM = null), RangeStats().of(PowerMode.ENHANCED))
    }

    @Test
    fun eachThrowIsAnAttemptWhoseDistanceIsTheLastAndTheBestStays() {
        val stats = RangeStats()
            .with("throw-1", PowerMode.ENHANCED, 54.5)
            .with("throw-2", PowerMode.ENHANCED, 64.5)
            .with("throw-3", PowerMode.ENHANCED, 24.7)

        assertEquals(ModeStats(attempts = 3, lastM = 24.7, bestM = 64.5), stats.of(PowerMode.ENHANCED))
    }

    @Test
    fun eachPowerModeKeepsItsOwnStatistics() {
        val stats = RangeStats()
            .with("throw-1", PowerMode.ENHANCED, 54.5)
            .with("throw-2", PowerMode.REALISTIC, 3.2)
            .with("throw-3", PowerMode.ENHANCED, 44.4)

        assertEquals(ModeStats(attempts = 2, lastM = 44.4, bestM = 54.5), stats.of(PowerMode.ENHANCED))
        assertEquals(ModeStats(attempts = 1, lastM = 3.2, bestM = 3.2), stats.of(PowerMode.REALISTIC))
    }

    @Test
    fun aThrowIdCountsOnce() {
        val once = RangeStats().with("throw-1", PowerMode.ENHANCED, 54.5)

        val again = once.with("throw-1", PowerMode.ENHANCED, 70.0)

        assertSame(once, again)
        assertEquals(ModeStats(attempts = 1, lastM = 54.5, bestM = 54.5), again.of(PowerMode.ENHANCED))
    }
}
