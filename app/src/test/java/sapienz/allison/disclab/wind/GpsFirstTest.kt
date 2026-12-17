package sapienz.allison.disclab.wind

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests [gpsFirst] with mock searches and virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class GpsFirstTest {
    private val satellites = Coordinates(41.8967, 12.4964)

    private val tower = Coordinates(41.90, 12.50)

    @Test
    fun aGpsLocationInTimeIsUsedAndEndsTheNetworksSearch() = runTest {
        var ended = false
        val fix = gpsFirst(
            gps = { delay(GPS_LIMIT_MS - 1); satellites },
            network = { try { awaitCancellation() } finally { ended = true } },
        ) as Fix.At

        assertSame(satellites, fix.place)
        assertTrue(fix.fromGps)
        assertTrue(ended)
        assertEquals(GPS_LIMIT_MS - 1, currentTime)
    }

    @Test
    fun aGpsThatFindsNothingInTimeGivesWayToTheNetworksLocation() = runTest {
        val fix = gpsFirst(gps = { awaitCancellation() }, network = { delay(2_000); tower }) as Fix.At

        assertSame(tower, fix.place)
        assertFalse(fix.fromGps)
        assertEquals(GPS_LIMIT_MS, currentTime)
    }

    @Test
    fun withoutTheGpsReceiverTheNetworksLocationIsUsedAtOnce() = runTest {
        val fix = gpsFirst(gps = { null }, network = { delay(2_000); tower }) as Fix.At

        assertSame(tower, fix.place)
        assertFalse(fix.fromGps)
        assertEquals(2_000, currentTime)
    }

    @Test
    fun withoutEitherThereIsNoLocation() = runTest {
        assertEquals(Fix.None(NoWind.NO_FIX), gpsFirst(gps = { null }, network = { null }))
    }
}
