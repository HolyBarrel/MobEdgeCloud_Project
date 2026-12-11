package sapienz.allison.disclab.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/** The results routes of the API: the save body of an accepted throw and the routes' URLs. */
object ResultsApi {
    /** Path of the results routes. */
    const val PATH = "/v1/results"

    /** The mode of a throw on the driving range. */
    const val MODE_RANGE = "range"

    /** Longest part in characters of an answer's body that a description quotes. */
    private const val QUOTED_CHARS = 120

    /** Returns the URL of the result [throwId] on the server at [baseUrl], such as "http://host:port". */
    fun resultUrl(baseUrl: String, throwId: String): String =
        baseUrl.trimEnd('/') + PATH + "/" + URLEncoder.encode(throwId, "UTF-8").replace("+", "%20")

    /**
     * Returns the save body of the throw [throwId] of the session [sessionId] in the power mode
     * [mode], with the phone's figures [client] and the throw API's answer [answerJson] copied
     * verbatim as `result`.
     */
    fun saveBody(throwId: String, sessionId: String, mode: PowerMode, client: SaveClient, answerJson: String): String =
        buildString(answerJson.length + 400) {
            append("{\"throwId\":").append(JsonPrimitive(throwId))
            append(",\"sessionId\":").append(JsonPrimitive(sessionId))
            append(",\"mode\":").append(JsonPrimitive(MODE_RANGE))
            append(",\"powerMode\":").append(JsonPrimitive(mode.name.lowercase()))
            append(",\"client\":{\"appVersion\":").append(JsonPrimitive(client.appVersion))
            append(",\"route\":").append(JsonPrimitive(client.route.name.lowercase()))
            append(",\"roundTripMs\":").append(JsonPrimitive(client.roundTripMs))
            append(",\"releaseToResultMs\":").append(JsonPrimitive(client.releaseToResultMs))
            append(",\"requestBytes\":").append(client.requestBytes)
            append(",\"responseBytes\":").append(client.responseBytes)
            append("},\"result\":").append(answerJson).append('}')
        }

    /** Returns the HTTP [status] with the error kind and reason of the answer [body], or the start of the body when it is no error answer. */
    fun describe(status: Int, body: String): String {
        val error = try {
            (Json.parseToJsonElement(body) as? JsonObject)?.get("error")?.jsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
        val kind = error?.get("kind")?.jsonPrimitive?.contentOrNull
        val reason = error?.get("reason")?.jsonPrimitive?.contentOrNull
        return if (kind != null) "HTTP $status $kind: ${reason.orEmpty()}" else "HTTP $status ${body.trim().take(QUOTED_CHARS)}".trimEnd()
    }
}

/**
 * The phone's figures of a saved throw: the app's [appVersion], the [route] that computed it, the
 * request's round trip [roundTripMs], the time [releaseToResultMs] from the key-up to the result in
 * ms (null for a recording read from a file), and the sizes [requestBytes] and [responseBytes].
 */
data class SaveClient(
    val appVersion: String,
    val route: Route,
    val roundTripMs: Double,
    val releaseToResultMs: Double?,
    val requestBytes: Int,
    val responseBytes: Int,
)
