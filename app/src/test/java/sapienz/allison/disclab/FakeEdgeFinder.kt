package sapienz.allison.disclab

import kotlinx.coroutines.CompletableDeferred
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.EdgeFinder
import java.io.IOException

/**
 * Mock [EdgeFinder] that counts its searches in [searches] and answers each with [found], throws
 * [failure] when it is set, or waits for [pending] when it is set.
 */
class FakeEdgeFinder(var found: EdgeAddress? = null) : EdgeFinder {
    /** Number of searches started. */
    var searches = 0
        private set

    var failure: IOException? = null

    var pending: CompletableDeferred<EdgeAddress?>? = null

    override suspend fun find(): EdgeAddress? {
        searches++
        failure?.let { throw it }
        return pending?.await() ?: found
    }
}
