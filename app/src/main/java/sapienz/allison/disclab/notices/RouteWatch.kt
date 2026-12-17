package sapienz.allison.disclab.notices

/** A change of the tier that the Auto route can use, which the route notification posts. */
enum class RouteNotice {
    /** The edge PC stopped answering, and the cloud computes the throws. */
    EDGE_LOST,

    /** The edge PC answers again, after the cloud computed the throws. */
    EDGE_BACK,
}

/** An event of the Auto route that can change the tier it can use. */
enum class RouteEvent {
    /** The edge PC answered: its health route, or an edge attempt with any status. */
    EDGE_ANSWERED,

    /** The edge PC couldn't be reached: its health route, or an edge attempt. */
    EDGE_UNREACHABLE,

    /** The cloud computed a throw. */
    CLOUD_COMPUTED,
}

/** The tier that the Auto route can use: the edge PC, or the cloud only. */
enum class AvailableTier {
    /** The edge PC answers. */
    EDGE,

    /** Only the cloud computes the throws. */
    CLOUD,
}

/**
 * What the Auto route knows of its tiers: the [tier] it can use, null before the first known state,
 * and whether the edge PC stopped answering since it last answered ([edgeLost]).
 */
data class RouteWatch(val tier: AvailableTier? = null, val edgeLost: Boolean = false) {
    /**
     * Returns the watch after [event], with the notice that the change posts or null. The first
     * known tier posts nothing, and the edge PC counts as lost only once the cloud computed a throw.
     */
    fun after(event: RouteEvent): Pair<RouteWatch, RouteNotice?> = when (event) {
        RouteEvent.EDGE_ANSWERED -> RouteWatch(AvailableTier.EDGE) to RouteNotice.EDGE_BACK.takeIf { tier == AvailableTier.CLOUD }
        RouteEvent.EDGE_UNREACHABLE -> copy(edgeLost = true) to null
        RouteEvent.CLOUD_COMPUTED -> when (tier) {
            AvailableTier.CLOUD -> this to null
            AvailableTier.EDGE -> if (edgeLost) RouteWatch(AvailableTier.CLOUD, edgeLost = true) to RouteNotice.EDGE_LOST else this to null
            null -> RouteWatch(AvailableTier.CLOUD, edgeLost) to null
        }
    }
}
