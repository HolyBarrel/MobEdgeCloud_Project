package sapienz.allison.disclab.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [ThrowClient] on OkHttp [client]. By default it has bounded timeouts: [CONNECT_TIMEOUT_S] to
 * connect, [READ_WRITE_TIMEOUT_S] between two reads or writes and [CALL_TIMEOUT_S] for the whole
 * call. Cancelling the calling coroutine cancels the call.
 */
class OkHttpThrowClient private constructor(private val client: OkHttpClient) : ThrowClient {
    constructor() : this(
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(READ_WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
            .build(),
    )

    /**
     * Returns a client on the same connections for the Auto route's edge attempts and health
     * checks, with [AUTO_EDGE_CONNECT_TIMEOUT_MS] to connect and [AUTO_EDGE_CALL_TIMEOUT_MS] for the
     * whole call and between two reads or writes.
     */
    fun forAutoEdge(): OkHttpThrowClient = OkHttpThrowClient(
        client.newBuilder()
            .connectTimeout(AUTO_EDGE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(AUTO_EDGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(AUTO_EDGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(AUTO_EDGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build(),
    )

    override suspend fun send(method: String, url: String, body: ByteArray?, token: String?): HttpReply {
        val request = Request.Builder().url(url).method(method, body?.toRequestBody(JSON))
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                    override fun onResponse(call: Call, response: Response) {
                        // Reads the whole body on OkHttp's thread before the caller resumes.
                        val reply = try {
                            response.use { HttpReply(it.code, it.body.bytes()) }
                        } catch (e: IOException) {
                            continuation.resumeWithException(e)
                            return
                        }
                        continuation.resume(reply)
                    }
                },
            )
        }
    }

    private companion object {
        /** Longest time in s to connect to the server. */
        const val CONNECT_TIMEOUT_S = 10L

        /** Longest time in s between two reads or two writes. */
        const val READ_WRITE_TIMEOUT_S = 30L

        /** Longest time in s for the whole call. */
        const val CALL_TIMEOUT_S = 30L

        /** Longest time in ms to connect to the edge PC on the Auto route. */
        const val AUTO_EDGE_CONNECT_TIMEOUT_MS = 1_000L

        /** Longest time in ms for a whole call to the edge PC on the Auto route. */
        const val AUTO_EDGE_CALL_TIMEOUT_MS = 3_000L

        /** Media type of the request body. */
        val JSON = "application/json".toMediaType()
    }
}
