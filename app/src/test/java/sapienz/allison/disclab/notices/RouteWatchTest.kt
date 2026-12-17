package sapienz.allison.disclab.notices

import org.junit.Assert.assertEquals
import org.junit.Test
import sapienz.allison.disclab.notices.RouteEvent.CLOUD_COMPUTED
import sapienz.allison.disclab.notices.RouteEvent.EDGE_ANSWERED
import sapienz.allison.disclab.notices.RouteEvent.EDGE_UNREACHABLE
import sapienz.allison.disclab.notices.RouteNotice.EDGE_BACK
import sapienz.allison.disclab.notices.RouteNotice.EDGE_LOST

/** Tests when the route notification is posted. */
class RouteWatchTest {
    /** Returns the notices that [events] post, in order, from a new watch. */
    private fun notices(vararg events: RouteEvent): List<RouteNotice> {
        var watch = RouteWatch()
        val posted = mutableListOf<RouteNotice>()
        for (event in events) {
            val (next, notice) = watch.after(event)
            watch = next
            if (notice != null) posted += notice
        }
        return posted
    }

    @Test
    fun theFirstKnownTierPostsNothing() {
        assertEquals(emptyList<RouteNotice>(), notices(EDGE_ANSWERED))
        assertEquals(emptyList<RouteNotice>(), notices(CLOUD_COMPUTED))
        assertEquals(emptyList<RouteNotice>(), notices(EDGE_UNREACHABLE, CLOUD_COMPUTED))
    }

    @Test
    fun aLostEdgeIsPostedOnceTheCloudComputedAThrow() {
        assertEquals(emptyList<RouteNotice>(), notices(EDGE_ANSWERED, EDGE_UNREACHABLE))
        assertEquals(listOf(EDGE_LOST), notices(EDGE_ANSWERED, EDGE_UNREACHABLE, CLOUD_COMPUTED))
        assertEquals(listOf(EDGE_LOST), notices(EDGE_ANSWERED, EDGE_UNREACHABLE, CLOUD_COMPUTED, CLOUD_COMPUTED, EDGE_UNREACHABLE))
    }

    @Test
    fun theEdgeBackAfterTheCloudOnlyIsPostedOnce() {
        assertEquals(listOf(EDGE_LOST, EDGE_BACK), notices(EDGE_ANSWERED, EDGE_UNREACHABLE, CLOUD_COMPUTED, EDGE_ANSWERED, EDGE_ANSWERED))
        assertEquals(listOf(EDGE_BACK), notices(CLOUD_COMPUTED, EDGE_ANSWERED))
    }

    @Test
    fun anEdgeThatAnswersAgainBeforeTheCloudComputedPostsNothing() {
        assertEquals(emptyList<RouteNotice>(), notices(EDGE_ANSWERED, EDGE_UNREACHABLE, EDGE_ANSWERED, CLOUD_COMPUTED))
    }
}
