package sapienz.allison.disclab

import sapienz.allison.disclab.network.TokenSource

/**
 * Mock [TokenSource] for "user-1" that returns "token-N", where N counts the renewals from 1, or
 * throws [failure] when it is set. Each call is added to [calls] as its renew flag.
 */
class FakeTokens(var failure: Exception? = null) : TokenSource {
    /** The renew flag of each call, in order. */
    val calls = mutableListOf<Boolean>()

    private var issued = 1

    override var userId: String? = null
        private set

    override suspend fun token(renew: Boolean): String {
        calls += renew
        failure?.let { throw it }
        if (renew) issued++
        userId = "user-1"
        return "token-$issued"
    }
}
