package sapienz.allison.disclab.wind

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests [WindSession] with a mock [WindSource] that answers when the test says. */
@OptIn(ExperimentalCoroutinesApi::class)
class WindSessionTest {
    private val breeze = Wind(4.2, 315.0)

    /** The pending answers of the mock source, in the order they were asked for. */
    private val lookups = mutableListOf<CompletableDeferred<WindResult>>()

    private val source = WindSource { CompletableDeferred<WindResult>().also { lookups += it }.await() }

    @Test
    fun theWindIsLookedUpOnceAndStaysTheSameWhenItIsTurnedOffAndOn() = runTest {
        val session = WindSession(source, backgroundScope)
        assertEquals(WindState(), session.state.value)

        session.turnOn()
        session.turnOn()
        runCurrent()
        assertEquals(WindState(searching = true), session.state.value)
        assertNull(session.state.value.inForce)
        lookups.single().complete(WindResult.Found(breeze, fromGps = true))
        runCurrent()
        assertEquals(breeze, session.state.value.inForce)

        session.turnOff()
        assertNull(session.state.value.inForce)
        assertEquals(WindState(wind = breeze, fromGps = true), session.state.value)
        session.turnOn()
        runCurrent()

        assertEquals(WindState(on = true, wind = breeze, fromGps = true), session.state.value)
        assertEquals(1, lookups.size)
    }

    @Test
    fun aRaisedWindKeepsItsDirectionAndItsMeasuredSpeedUntilItIsPutBack() = runTest {
        val session = WindSession(source, backgroundScope)
        session.turnOn()
        runCurrent()
        lookups.single().complete(WindResult.Found(breeze))
        runCurrent()
        assertEquals(listOf(5.0, 10.0), session.state.value.raises)

        session.raiseTo(10.0)
        assertEquals(Wind(10.0, 315.0, measuredMps = 4.2), session.state.value.inForce)
        session.turnOff()
        assertNull(session.state.value.inForce)
        session.turnOn()
        assertEquals(Wind(10.0, 315.0, measuredMps = 4.2), session.state.value.inForce)

        session.raiseTo(null)
        assertEquals(breeze, session.state.value.inForce)
        assertEquals(1, lookups.size)
    }

    @Test
    fun aLookupThatFindsNoneSaysWhyAndTurningTheWindOnAgainLooksItUpAgain() = runTest {
        val session = WindSession(source, backgroundScope)
        session.turnOn()
        runCurrent()
        lookups[0].complete(WindResult.None(NoWind.NO_NETWORK))
        runCurrent()
        assertEquals(WindState(reason = NoWind.NO_NETWORK), session.state.value)

        session.turnOn()
        runCurrent()
        lookups[1].complete(WindResult.Found(breeze))
        runCurrent()

        assertEquals(WindState(on = true, wind = breeze), session.state.value)
    }

    @Test
    fun anAnswerAfterTheWindWasTurnedOffIsIgnored() = runTest {
        val session = WindSession(source, backgroundScope)
        session.turnOn()
        runCurrent()

        session.turnOff()
        lookups.single().complete(WindResult.Found(breeze))
        runCurrent()

        assertEquals(WindState(), session.state.value)
    }

    @Test
    fun aRefusedPermissionLeavesTheAirCalmAndSaysSo() = runTest {
        val session = WindSession(source, backgroundScope)

        session.turnOff(NoWind.REFUSED)

        assertEquals(WindState(reason = NoWind.REFUSED), session.state.value)
        assertEquals(0, lookups.size)
    }
}
