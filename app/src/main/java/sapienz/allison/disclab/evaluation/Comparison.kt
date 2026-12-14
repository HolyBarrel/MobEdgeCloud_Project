package sapienz.allison.disclab.evaluation

import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.network.ThrowResult
import kotlin.math.hypot

/** The developer's label of the throw that a comparison run replays. */
enum class ThrowLabel {
    /** A gentle throw. */
    GENTLE,

    /** A throw of medium power. */
    NEUTRAL,

    /** A throw at full power. */
    HARD,
}

/** Where a request of a comparison run stands against the run's sample. */
enum class RunState {
    /** The run's first cloud request, sent after an idle period, outside the sample. */
    AFTER_IDLE,

    /** A route's warm-up request, outside the sample. */
    WARMUP,

    /** A request of one of the sample's pairs. */
    WARM,
}

/**
 * One request of a comparison run: its [route], its [pair] from 1 and its [order] in the pair, both
 * null outside the sample, and its [state].
 */
data class PlannedRequest(val route: Route, val pair: Int?, val order: Int?, val state: RunState)

/** The order of a comparison run's requests and the check that its flights are the same. */
object Comparison {
    /** Number of pairs in a run's sample. */
    const val PAIRS = 10

    /**
     * Returns a run's requests in the order they are sent, one at a time: the first cloud request
     * after an idle period when [afterIdle] is true, a warm-up on the edge PC and one on the cloud,
     * then [pairs] pairs in the order [pairRoutes] gives.
     */
    fun schedule(afterIdle: Boolean, pairs: Int = PAIRS): List<PlannedRequest> = buildList {
        if (afterIdle) add(PlannedRequest(Route.CLOUD, pair = null, order = null, RunState.AFTER_IDLE))
        add(PlannedRequest(Route.EDGE, pair = null, order = null, RunState.WARMUP))
        add(PlannedRequest(Route.CLOUD, pair = null, order = null, RunState.WARMUP))
        for (pair in 1..pairs) {
            pairRoutes(pair).forEachIndexed { index, route -> add(PlannedRequest(route, pair, index + 1, RunState.WARM)) }
        }
    }

    /** Returns the two routes of the pair [pair] in their order: the edge PC first in odd pairs and the cloud first in even pairs. */
    fun pairRoutes(pair: Int): List<Route> = if (pair % 2 == 1) listOf(Route.EDGE, Route.CLOUD) else listOf(Route.CLOUD, Route.EDGE)

    /** Returns true when [a] and [b] hold the same release and flight, whatever their tiers and timings. */
    fun sameFlight(a: ThrowResult, b: ThrowResult): Boolean = a.copy(tier = b.tier, timings = b.timings) == b

    /** Returns the horizontal distance in m between the landings of [a] and [b]. */
    fun landingGapM(a: ThrowResult, b: ThrowResult): Double {
        val first = a.flight.samples.last()
        val second = b.flight.samples.last()
        return hypot(first.xM - second.xM, first.yM - second.yM)
    }
}
