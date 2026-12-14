package sapienz.allison.disclab

import sapienz.allison.disclab.notices.Notifier
import sapienz.allison.disclab.notices.RouteNotice

/** Mock [Notifier] that keeps the notices it posts in [routeNotices] and the counts of saved waiting throws in [savedCounts]. */
class FakeNotifier : Notifier {
    /** The route notices posted, in order. */
    val routeNotices = mutableListOf<RouteNotice>()

    /** The counts of the saves notifications posted, in order. */
    val savedCounts = mutableListOf<Int>()

    override fun routeChanged(notice: RouteNotice) {
        routeNotices += notice
    }

    override fun waitingSavesSaved(count: Int) {
        savedCounts += count
    }
}
