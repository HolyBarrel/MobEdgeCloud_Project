package sapienz.allison.disclab.hole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode

/** Tests [Round]'s rules on the bundled flat hole, whose basket stands at (55, 0), and [HoleState]'s power mode. */
class RoundTest {
    private val start = Round("round-1", Hole.FLAT_55)

    /** Returns a mock flight from this round's lie that passes over the basket's height and lands at ([xM], [yM]). */
    private fun Round.landingAt(xM: Double, yM: Double) = FlightResult(
        distanceM = 0.0,
        flightTimeS = 2.0,
        maxHeightM = 6.0,
        samples = listOf(FlightSample(0.0, lieM.xM, lieM.yM, 1.0), FlightSample(1.0, xM, yM, 6.0), FlightSample(2.0, xM, yM, 0.0)),
    )

    /** Returns a mock flight from this round's lie at 1 m height straight through the basket's center; from the tee it ends 10 m behind it. */
    private fun Round.throughTheBasket() = FlightResult(
        distanceM = 0.0,
        flightTimeS = 1.0,
        maxHeightM = 1.0,
        samples = listOf(
            FlightSample(0.0, lieM.xM, lieM.yM, 1.0),
            FlightSample(1.0, lieM.xM + (55.0 - lieM.xM) * 65.0 / 55.0, lieM.yM * (1.0 - 65.0 / 55.0), 1.0),
        ),
    )

    @Test
    fun aLandingInBoundsAddsAStrokeAndIsTheNextLie() {
        val round = start.with("t-1", start.landingAt(40.0, 5.0))

        val played = round.last!!
        assertEquals(GroundPoint(0.0, 0.0), played.lieBeforeM)
        assertEquals(GroundPoint(40.0, 5.0), played.lieAfterM)
        assertEquals(GroundPoint(40.0, 5.0), round.lieM)
        assertEquals(listOf(1, 1), listOf(played.number, round.strokes))
        assertFalse(played.penalty || played.tapIn || played.completed)
        assertNull(played.hitTimeS)
        assertFalse(round.completed)
    }

    @Test
    fun aDirectHitCompletesTheHoleWithoutATapIn() {
        val round = start.with("t-1", start.throughTheBasket())

        val played = round.last!!
        // The disc enters the basket 54.25 m along the 65 m that it flies in 1 s.
        assertEquals(54.25 / 65.0, played.hitTimeS!!, 1e-12)
        assertEquals(1, round.strokes)
        assertTrue(round.completed)
        assertFalse(played.tapIn || played.penalty)
        assertEquals(Hole.FLAT_55.basketM, round.lieM)
        assertEquals(-2, played.toPar)
    }

    @Test
    fun aLandingWithinTwoMetersIsTappedInForOneMoreStroke() {
        val tapped = start.with("t-1", start.landingAt(53.0, 0.0))
        val missed = start.with("t-1", start.landingAt(52.99, 0.0))

        assertTrue(tapped.completed && tapped.last!!.tapIn)
        assertEquals(2, tapped.strokes)
        assertNull(tapped.last!!.hitTimeS)
        assertEquals(Hole.FLAT_55.basketM, tapped.lieM)
        assertFalse(missed.completed || missed.last!!.tapIn)
        assertEquals(1, missed.strokes)
    }

    @Test
    fun outOfBoundsCostsAPenaltyAndTheNextThrowIsFromThePreviousLie() {
        val first = start.with("t-1", start.landingAt(40.0, 5.0))
        val second = first.with("t-2", first.landingAt(50.0, 30.5))

        val played = second.last!!
        assertTrue(played.penalty)
        assertEquals(3, second.strokes)
        assertEquals(GroundPoint(40.0, 5.0), played.lieBeforeM)
        assertEquals(GroundPoint(40.0, 5.0), second.lieM)
        assertFalse(second.completed)
        // A landing on the edge is in bounds.
        assertFalse(first.with("t-2", first.landingAt(50.0, 30.0)).last!!.penalty)
    }

    @Test
    fun aRoundIsScoredThrowByThrowAgainstPar() {
        val first = start.with("t-1", start.landingAt(40.0, 5.0))
        val second = first.with("t-2", first.landingAt(50.0, 31.0))
        val third = second.with("t-3", second.landingAt(51.0, 1.0))
        val fourth = third.with("t-4", third.throughTheBasket())

        assertEquals(listOf(1, 2, 3, 4), fourth.throws.values.map { it.number })
        assertEquals(listOf(1, 3, 4, 5), fourth.throws.values.map { it.strokes })
        assertEquals(listOf("t-1", "t-2", "t-3", "t-4"), fourth.throws.keys.toList())
        assertEquals(2, fourth.last!!.toPar)
        assertTrue(fourth.completed)
    }

    @Test
    fun aThrowIdCountsOnceAndACompleteHoleTakesNoMoreThrows() {
        val first = start.with("t-1", start.landingAt(40.0, 5.0))
        val done = first.with("t-2", first.throughTheBasket())

        assertSame(first, first.with("t-1", first.landingAt(20.0, 0.0)))
        assertSame(done, done.with("t-3", done.landingAt(20.0, 0.0)))
    }

    @Test
    fun thePowerIsTheSuggestedOneUnlessThePlayerChoosesAnother() {
        val fromTheTee = HoleState(playing = true, round = start)
        val near = HoleState(playing = true, round = start.with("t-1", start.landingAt(50.0, 0.0)))

        assertEquals(PowerMode.ENHANCED, fromTheTee.power)
        assertEquals(PowerMode.REALISTIC, near.power)
        assertEquals(PowerMode.APPROACH, near.copy(chosenPower = PowerMode.APPROACH).power)
        assertEquals(PowerMode.REALISTIC, near.copy(chosenPower = PowerMode.APPROACH).suggestedPower)
        assertNull(HoleState().power)
    }
}
