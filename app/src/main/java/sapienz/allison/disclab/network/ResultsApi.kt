package sapienz.allison.disclab.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import sapienz.allison.disclab.hole.Hole
import sapienz.allison.disclab.hole.HoleThrow
import java.net.URLEncoder

/** The results routes of the API: the save body of an accepted throw, the routes' URLs and the decoding of their answers. */
object ResultsApi {
    /** Path of the results routes. */
    const val PATH = "/v1/results"

    /** Number of saved throws that a list asks for. */
    const val LIST_LIMIT = 50

    private val json = Json { ignoreUnknownKeys = true }

    /** The mode of a throw on the driving range. */
    const val MODE_RANGE = "range"

    /** The mode of a throw in a round on a hole. */
    const val MODE_HOLE = "hole"

    /** Longest part in characters of an answer's body that a description quotes. */
    private const val QUOTED_CHARS = 120

    /** Returns the URL of the result [throwId] on the server at [baseUrl], such as "http://host:port". */
    fun resultUrl(baseUrl: String, throwId: String): String =
        baseUrl.trimEnd('/') + PATH + "/" + URLEncoder.encode(throwId, "UTF-8").replace("+", "%20")

    /** Returns the URL of the newest [limit] results on the server at [baseUrl]. */
    fun listUrl(baseUrl: String, limit: Int = LIST_LIMIT): String = baseUrl.trimEnd('/') + PATH + "?limit=" + limit

    /** Returns true when [body] is the server's answer that the save of [throwId] is stored. */
    fun isStored(body: String, throwId: String): Boolean = try {
        val answer = json.decodeFromString(StoredAnswer.serializer(), body)
        answer.apiVersion == ThrowApi.VERSION && answer.throwId == throwId && answer.stored
    } catch (_: IllegalArgumentException) {
        false
    }

    /** Returns the summaries of the list answer [body] in their order, or null when it isn't a list of API version 1. */
    fun decodeList(body: String): List<SavedSummary>? = try {
        json.decodeFromString(ListAnswer.serializer(), body).takeIf { it.apiVersion == ThrowApi.VERSION }?.results
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Returns the saved throw [throwId] from the save body [body] that the server stored, or null when
     * it is another throw's, its power mode, route or hole is unknown, or its result isn't a computed
     * answer.
     */
    fun decodeSaved(body: String, throwId: String): SavedThrow? = try {
        val saved = json.decodeFromString(SaveBodyJson.serializer(), body)
        val mode = PowerMode.entries.firstOrNull { it.name.lowercase() == saved.powerMode }
        val route = Route.entries.firstOrNull { it.name.lowercase() == saved.client.route }
        val answer = ThrowApi.decode(200, saved.result.toString(), throwId)
        val hole = saved.hole?.toThrow()
        if (saved.throwId != throwId || mode == null || route == null || answer !is Answer.Computed) {
            null
        } else if ((saved.mode == MODE_HOLE) != (hole != null)) {
            null
        } else {
            val client = saved.client
            SavedThrow(
                answer.result,
                SaveClient(client.appVersion, route, client.roundTripMs, client.releaseToResultMs, client.requestBytes, client.responseBytes),
                mode,
                hole,
            )
        }
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Returns the save body of the throw [throwId] of the session [sessionId] in the power mode
     * [mode], with the phone's figures [client], what it did on a hole ([hole], null on the range) and
     * the throw API's answer [answerJson] copied verbatim as `result`.
     */
    fun saveBody(
        throwId: String,
        sessionId: String,
        mode: PowerMode,
        client: SaveClient,
        answerJson: String,
        hole: HoleThrow? = null,
    ): String =
        buildString(answerJson.length + 700) {
            append("{\"throwId\":").append(JsonPrimitive(throwId))
            append(",\"sessionId\":").append(JsonPrimitive(sessionId))
            append(",\"mode\":").append(JsonPrimitive(if (hole == null) MODE_RANGE else MODE_HOLE))
            append(",\"powerMode\":").append(JsonPrimitive(mode.name.lowercase()))
            append(",\"client\":{\"appVersion\":").append(JsonPrimitive(client.appVersion))
            append(",\"route\":").append(JsonPrimitive(client.route.name.lowercase()))
            append(",\"roundTripMs\":").append(JsonPrimitive(client.roundTripMs))
            append(",\"releaseToResultMs\":").append(JsonPrimitive(client.releaseToResultMs))
            append(",\"requestBytes\":").append(client.requestBytes)
            append(",\"responseBytes\":").append(client.responseBytes).append('}')
            if (hole != null) append(",\"hole\":").append(json.encodeToString(HoleJson.serializer(), HoleJson.of(hole)))
            append(",\"result\":").append(answerJson).append('}')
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

/**
 * One saved throw in the list of the results routes: its [throwId], its [mode], the [powerMode] and
 * the [tier] in lower case, the flight's [distanceM] and [flightTimeS], the time [createdAt] it was
 * stored (ISO 8601, UTC), and for a throw on a hole its place in the round ([hole]).
 */
@Serializable
data class SavedSummary(
    val throwId: String,
    val mode: String,
    val powerMode: String,
    val tier: String,
    val distanceM: Double,
    val flightTimeS: Double,
    val createdAt: String,
    val hole: SavedHole? = null,
)

/**
 * The place of a saved throw in its round: the round's ID [roundId], the throw's number [throwNumber]
 * in it, from 1, the round's [strokes] after the throw, the hole's [par], and whether the throw
 * [completed] the hole.
 */
@Serializable
data class SavedHole(val roundId: String, val throwNumber: Int, val strokes: Int, val par: Int, val completed: Boolean)

/**
 * A saved throw read back: its computed [result], the phone's figures [client] when it was thrown,
 * its power [mode], and what it did on a [hole], null for a throw on the range.
 */
data class SavedThrow(val result: ThrowResult, val client: SaveClient, val mode: PowerMode, val hole: HoleThrow? = null)

/** The answer to a stored save. */
@Serializable
private class StoredAnswer(val apiVersion: Int, val throwId: String, val stored: Boolean)

/** The list answer of the results routes. */
@Serializable
private class ListAnswer(val apiVersion: Int, val results: List<SavedSummary>)

/** A stored save body, with the answer of the throw API as [result]. */
@Serializable
private class SaveBodyJson(
    val throwId: String,
    val mode: String,
    val powerMode: String,
    val client: SaveClientJson,
    val hole: HoleJson? = null,
    val result: JsonObject,
)

/** What a throw did on a hole, as a save body holds it: [HoleThrow] with its hole's ID, version and par. */
@Serializable
private class HoleJson(
    val roundId: String,
    val holeId: String,
    val holeVersion: Int,
    val throwNumber: Int,
    val lieBeforeM: GroundPoint,
    val lieAfterM: GroundPoint,
    val penalty: Boolean,
    val tapIn: Boolean,
    val hitTimeS: Double?,
    val completed: Boolean,
    val strokes: Int,
    val par: Int,
) {
    /** Returns the throw on this build's hole; throws [IllegalArgumentException] when the build has no such hole. */
    fun toThrow(): HoleThrow {
        val hole = requireNotNull(Hole.find(holeId, holeVersion)) { "no hole $holeId of version $holeVersion" }
        return HoleThrow(roundId, hole, throwNumber, lieBeforeM, lieAfterM, penalty, tapIn, hitTimeS, completed, strokes)
    }

    companion object {
        /** Returns [played] as a save body holds it. */
        fun of(played: HoleThrow) = HoleJson(
            roundId = played.roundId,
            holeId = played.hole.id,
            holeVersion = played.hole.version,
            throwNumber = played.number,
            lieBeforeM = played.lieBeforeM,
            lieAfterM = played.lieAfterM,
            penalty = played.penalty,
            tapIn = played.tapIn,
            hitTimeS = played.hitTimeS,
            completed = played.completed,
            strokes = played.strokes,
            par = played.hole.par,
        )
    }
}

/** The phone's figures in a stored save body. */
@Serializable
private class SaveClientJson(
    val appVersion: String,
    val route: String,
    val roundTripMs: Double,
    val releaseToResultMs: Double? = null,
    val requestBytes: Int,
    val responseBytes: Int,
)
