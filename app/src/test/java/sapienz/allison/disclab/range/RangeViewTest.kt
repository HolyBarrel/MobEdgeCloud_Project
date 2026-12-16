package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.GroundPoint
import kotlin.math.abs

/** Tests [RangeView] on a canvas of 1000 by 1600 px and mock flights. */
class RangeViewTest {
    /** A mock flight 30 m ahead and 8 m to the left, released at 1 m. */
    private val leftThrow = Trajectory(
        listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(0.6, 15.0, 4.0, 2.0), FlightSample(1.2, 30.0, 8.0, 0.0)),
    )

    private val view = RangeView(1000f, 1600f, leftThrow)

    @Test
    fun theForwardLineRunsUpTheMiddle() {
        val tee = view.toScreen(0.0, 0.0)
        val ahead = view.toScreen(25.0, 0.0)

        assertEquals(500f, tee.x, 1e-3f)
        assertEquals(500f, ahead.x, 1e-3f)
        assertTrue(ahead.y < tee.y)
    }

    @Test
    fun aThrowToTheLeftIsDrawnToTheLeftAndOneToTheRightToTheRight() {
        val left = view.toScreen(30.0, 8.0)
        val right = view.toScreen(30.0, -8.0)

        assertTrue(left.x < 500f)
        assertTrue(right.x > 500f)
        assertEquals(500f - left.x, right.x - 500f, 1e-3f)
    }

    @Test
    fun aMeterIsTheSameLengthInBothDirections() {
        val tee = view.toScreen(0.0, 0.0)

        assertEquals(view.pxPerM, tee.y - view.toScreen(1.0, 0.0).y, 1e-3f)
        assertEquals(view.pxPerM, tee.x - view.toScreen(0.0, 1.0).x, 1e-3f)
    }

    @Test
    fun theWholeFlightAndItsMarginFitTheCanvas() {
        for (sample in leftThrow.samples) {
            val point = view.toScreen(sample.xM, sample.yM)
            assertTrue(point.x in 0f..1000f && point.y in 0f..1600f)
        }
        // The margin of 2 m beyond the sides of the flight fits, and so does the margin behind the tee.
        assertTrue(view.sideM >= 8.0 + RangeView.MARGIN_M - 1e-9)
        assertEquals(-RangeView.MARGIN_M, view.bottomM, 1e-9)
        assertTrue(view.topM >= 30.0 + RangeView.MARGIN_M - 1e-9)
    }

    @Test
    fun theFlightAndItsMarginStayBelowATopInset() {
        val straight = Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(3.0, 60.0, 1.0, 0.0)))
        val inset = RangeView(1000f, 1600f, straight, topInsetPx = 200f)

        assertEquals(200f, inset.toScreen(60.0 + RangeView.MARGIN_M, 0.0).y, 1e-3f)
        assertEquals(1600f, inset.toScreen(-RangeView.MARGIN_M, 0.0).y, 1e-3f)
        assertTrue(inset.pxPerM < RangeView(1000f, 1600f, straight).pxPerM)
        // The grid goes on above the flight's area, up to the canvas's top edge.
        assertEquals(0f, inset.toScreen(inset.topM, 0.0).y, 1e-3f)
        assertTrue(inset.topM > 60.0 + RangeView.MARGIN_M)
    }

    @Test
    fun aFlightThatTheWidthLimitsKeepsItsScaleWithATopInset() {
        val sideways = Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(1.5, 30.0, 40.0, 0.0)))

        assertEquals(1000f / 44f, RangeView(1000f, 1600f, sideways).pxPerM, 1e-4f)
        assertEquals(1000f / 44f, RangeView(1000f, 1600f, sideways, topInsetPx = 200f).pxPerM, 1e-4f)
    }

    @Test
    fun aShortFlightStillShowsTwentyMetersAhead() {
        val short = RangeView(1000f, 1600f, Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(0.4, 3.0, 0.0, 0.0))))

        assertTrue(short.topM >= RangeView.MIN_AHEAD_M + RangeView.MARGIN_M - 1e-9)
    }

    @Test
    fun theGridLinesLieEveryTenMetersInsideTheCanvas() {
        assertEquals((0..view.topM.toInt() / 10).map { it * 10.0 }, view.gridAcrossM())
        assertTrue(view.gridAlongM().containsAll(listOf(-10.0, 10.0)))
        assertTrue(view.gridAlongM().none { it == 0.0 || abs(it) > view.sideM })
    }

    @Test
    fun thePathWithoutTheWindFitsTheCanvasBesideTheFlight() {
        val calm = Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 0.0), FlightSample(1.4, 40.0, -25.0, 0.0)))
        val both = RangeView(1000f, 1600f, leftThrow, calm = calm)

        for (point in (leftThrow.samples + calm.samples).map { both.toScreen(it.xM, it.yM) }) {
            assertTrue(point.x in 0f..1000f && point.y in 0f..1600f)
        }
        assertEquals(1000f / 37f, both.pxPerM, 1e-4f)
        assertTrue(view.pxPerM > both.pxPerM)
    }

    @Test
    fun aThrowFarToOneSideMovesTheForwardLineAndUsesTheWholeCanvas() {
        val right = RangeView(1000f, 1600f, Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(2.0, 40.0, -44.0, 0.0))))

        assertEquals(1000f / 48f, right.pxPerM, 1e-4f)
        // The tee and the landing lie one margin from the canvas's sides.
        assertEquals(RangeView.MARGIN_M * right.pxPerM, right.toScreen(0.0, 0.0).x.toDouble(), 1e-2)
        assertEquals(1000f - RangeView.MARGIN_M.toFloat() * right.pxPerM, right.toScreen(40.0, -44.0).x, 1e-2f)
    }

    @Test
    fun onAHoleTheViewFitsTheFlightAndTheBasketInPlaceOfTheRange() {
        // A short putt from 5 m before the basket shows those meters, not the 50 m back to the tee.
        val putt = Trajectory(listOf(FlightSample(0.0, 50.0, 1.0, 1.0), FlightSample(0.5, 53.0, 0.5, 0.0)))
        val near = RangeView(1000f, 1600f, putt, basketM = GroundPoint(55.0, 0.0))

        assertEquals(48.0, near.bottomM, 1e-9)
        assertEquals(1000f / 14f, near.pxPerM, 1e-4f)
        assertTrue(near.topM >= 57.0)
        // A throw from behind the basket shows both ends too.
        val back = Trajectory(listOf(FlightSample(0.0, 80.0, 0.0, 1.0), FlightSample(1.0, 70.0, 3.0, 0.0)))
        val behind = RangeView(1000f, 1600f, back, basketM = GroundPoint(55.0, 0.0))
        assertEquals(53.0, behind.bottomM, 1e-9)
        assertTrue(behind.topM >= 82.0)
    }

    @Test
    fun onAHoleTheViewMovesSidewaysOnlyAsFarAsTheThrowNeeds() {
        val basket = GroundPoint(55.0, 0.0)
        // The height limits the scale of a drive from the tee, so the tee's line stays in the middle.
        val drive = RangeView(1000f, 1600f, Trajectory(listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(2.0, 48.0, 6.0, 0.0))), basketM = basket)
        assertEquals(0.0, drive.middleM, 1e-9)
        assertEquals(500f, drive.toScreen(0.0, 0.0).x, 1e-3f)

        // The width limits one that lands 46 m to the left, and the 50 m it needs fill the canvas.
        val out = RangeView(1000f, 1600f, Trajectory(listOf(FlightSample(0.0, 36.0, 6.0, 1.0), FlightSample(3.0, 70.0, 46.0, 0.0))), basketM = basket)
        assertEquals(1000f / 50f, out.pxPerM, 1e-4f)
        assertEquals(960f, out.toScreen(55.0, 0.0).x, 1e-2f)
        assertEquals(40f, out.toScreen(70.0, 46.0).x, 1e-2f)
        assertTrue(out.gridAlongM().containsAll(listOf(10.0, 20.0, 30.0, 40.0)))
        assertTrue(out.gridAlongM().none { it < -2.0 })
    }
}
