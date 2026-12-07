package sapienz.allison.disclab

import kotlinx.coroutines.CompletableDeferred
import sapienz.allison.disclab.network.HttpReply
import sapienz.allison.disclab.network.ThrowClient
import java.io.IOException

/** Mock [ThrowClient] that logs each request in [requests] and holds it until [answer] or [fail]. */
class FakeThrowClient : ThrowClient {
    /** The [url] and the [body] of one request. */
    class Request(val url: String, val body: ByteArray)

    /** The requests, in the order they were sent. */
    val requests = mutableListOf<Request>()

    private val replies = mutableListOf<CompletableDeferred<HttpReply>>()

    override suspend fun post(url: String, body: ByteArray): HttpReply {
        val reply = CompletableDeferred<HttpReply>()
        requests += Request(url, body)
        replies += reply
        return reply.await()
    }

    /** Answers the request at [index] with the HTTP status [status] and the body [body]. */
    fun answer(index: Int, status: Int, body: String) {
        replies[index].complete(HttpReply(status, body.encodeToByteArray()))
    }

    /** Fails the request at [index] with [error]. */
    fun fail(index: Int, error: IOException) {
        replies[index].completeExceptionally(error)
    }
}
