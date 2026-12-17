package sapienz.allison.disclab

import sapienz.allison.disclab.notices.Notifier
import sapienz.allison.disclab.notices.RouteNotice

/**
 * Mock [Notifier] that keeps the notices it posts in [routeNotices], the counts of saved waiting throws
 * in [savedCounts], and the strokes and the par of the finished holes in [finishedHoles].
 */
class FakeNotifier : Notifier {
    /** The route notices posted, in order. */
    val routeNotices = mutableListOf<RouteNotice>()

    /** The counts of the saves notifications posted, in order. */
    val savedCounts = mutableListOf<Int>()

    /** The strokes and the par of the finished holes posted, in order. */
    val finishedHoles = mutableListOf<Pair<Int, Int>>()

    override fun routeChanged(notice: RouteNotice) {
        routeNotices += notice
    }

    override fun waitingSavesSaved(count: Int) {
        savedCounts += count
    }

    override fun holeFinished(strokes: Int, par: Int) {
        finishedHoles += strokes to par
    }
}
