package sapienz.allison.disclab.wind

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.FakeThrowClient
import java.net.UnknownHostException

/** Tests [OpenMeteoWindSource] with a [FakeThrowClient], mock locations and virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenMeteoWindSourceTest {
    private val rome = Fix.At(Coordinates(41.8967, 12.4964), fromGps = true)

    private val breeze = """{"current":{"wind_speed_10m":4.2,"wind_direction_10m":315}}"""

    @Test
    fun theWindIsAskedForOnceAtThePhonesPlaceWithoutATokenOrABody() = runTest {
        val client = FakeThrowClient()
        val wind = async { OpenMeteoWindSource({ rome }, client).current() }
        runCurrent()

        val request = client.requests.single()
        assertEquals("GET", request.method)
        assertTrue(request.url, request.url.startsWith("https://api.open-meteo.com/v1/forecast?latitude=41.90&longitude=12.50&"))
        assertNull(request.token)
        assertEquals(0, request.body.size)
        client.answer(0, 200, breeze)

        assertEquals(WindResult.Found(Wind(4.2, 315.0), fromGps = true), wind.await())
        assertEquals(1, client.requests.size)
    }

    @Test
    fun withoutALocationNothingIsSentAndTheReasonIsKept() = runTest {
        for (reason in listOf(NoWind.REFUSED, NoWind.LOCATION_OFF, NoWind.NO_FIX)) {
            val client = FakeThrowClient()

            assertEquals(WindResult.None(reason), OpenMeteoWindSource({ Fix.None(reason) }, client).current())
            assertTrue(client.requests.isEmpty())
        }
    }

    @Test
    fun theLocationAndTheRequestHaveFifteenSecondsTogether() = runTest {
        val never = FakeThrowClient()
        assertEquals(WindResult.None(NoWind.NO_FIX), OpenMeteoWindSource({ awaitCancellation() }, never).current())
        assertEquals(15_000, currentTime)
        assertTrue(never.requests.isEmpty())

        val slow = FakeThrowClient()
        val source = OpenMeteoWindSource({ delay(GPS_LIMIT_MS); rome }, slow)
        assertEquals(WindResult.None(NoWind.TIMEOUT), source.current())
        assertEquals(30_000, currentTime)
        assertEquals(1, slow.requests.size)
    }

    @Test
    fun noNetworkOrAnUnusableAnswerLeavesTheAirCalm() = runTest {
        val offline = FakeThrowClient()
        val lost = async { OpenMeteoWindSource({ rome }, offline).current() }
        runCurrent()
        offline.fail(0, UnknownHostException("api.open-meteo.com"))
        assertEquals(WindResult.None(NoWind.NO_NETWORK), lost.await())

        val broken = FakeThrowClient()
        val unusable = async { OpenMeteoWindSource({ rome }, broken).current() }
        runCurrent()
        broken.answer(0, 429, "Too many requests")
        assertEquals(WindResult.None(NoWind.BAD_ANSWER), unusable.await())
    }
}
