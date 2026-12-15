package sapienz.allison.disclab.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import sapienz.allison.disclab.wind.Wind
import java.io.IOException

/**
 * Version [VERSION] of the throw API: the request body of a throw on the driving range or a hole and
 * the decoding of its answer. Speeds are in m/s, angles in degrees and durations in ms.
 */
object ThrowApi {
    /** Version of the API. */
    const val VERSION = 1

    /** Path of the throw endpoint. */
    const val PATH = "/v1/throws"

    /** Path of the health route, which answers without a token. */
    const val HEALTH_PATH = "/v1/health"

    /** The tier in the health answer of an edge PC. */
    const val EDGE_TIER = "edge"

    /** Where the effective release lies, as a fraction of the way from the swing's speed peak to the key-up: the peak. */
    const val ALPHA = 0.0

    /** The Enhanced knots: pairs of the phone's peak speed and the disc's release speed. */
    val ENHANCED_KNOTS = listOf(2.0 to 15.0, 3.0 to 19.0, 4.5 to 22.0, 6.0 to 24.0)

    /** The Realistic knots: the identity, so the disc's release speed is the phone's peak speed up to 50 m/s. */
    val REALISTIC_KNOTS = listOf(0.0 to 0.0, 50.0 to 50.0)

    /** The Approach knots: 2.5 times the phone's peak speed, up to 15 m/s. */
    val APPROACH_KNOTS = listOf(0.0 to 0.0, 6.0 to 15.0)

    /** The range's tee, which is the origin of the course's frame. */
    private val ORIGIN = GroundPoint(0.0, 0.0)

    /** The disc's launch angle as a fraction of the phone's. */
    const val LAUNCH_SCALE = 0.4

    /** The lowest and the highest launch angle of the disc in degrees. */
    val LAUNCH_LIMITS_DEG = -5.0 to 20.0

    /** The disc's bank as a fraction of the phone's bank against the grip. */
    const val BANK_SCALE = 0.5

    /** Height of the release above the ground in m. */
    const val RELEASE_HEIGHT_M = 1.0

    /** [ReleaseResult.stillWindow] of a phone that rested before the press only. */
    const val STILL_IN_PRE_ROLL = "preRoll"

    /** [ReleaseResult.stillWindow] of a clipped throw that never rested and starts at its calmest moment. */
    const val CALMEST = "calmest"

    /** Longest part in characters of an unreadable answer that a message quotes. */
    private const val QUOTED_CHARS = 200

    private val answerJson = Json { ignoreUnknownKeys = true }

    /**
     * Returns the request body of the throw [throwId] with the recording's JSON text
     * [recordingJson] copied verbatim, [ALPHA], the angle mapping ([LAUNCH_SCALE], [LAUNCH_LIMITS_DEG]
     * and [BANK_SCALE]), the knots of the power mode [mode], the launch and the [wind], left out in
     * calm air. The disc is released [RELEASE_HEIGHT_M] above [fromM], and the aim stands for the
     * heading [headingDeg] in degrees, counterclockwise from the x axis; on the range they are the
     * origin and 0.
     */
    fun requestBody(
        throwId: String,
        recordingJson: String,
        mode: PowerMode,
        wind: Wind? = null,
        fromM: GroundPoint = ORIGIN,
        headingDeg: Double = 0.0,
    ): String {
        val knots = mode.knots.joinToString(",") { (peak, virtual) -> "[$peak,$virtual]" }
        return buildString(recordingJson.length + 256) {
            append("{\"throwId\":").append(JsonPrimitive(throwId))
            append(",\"recording\":").append(recordingJson)
            append(",\"release\":{\"alpha\":").append(ALPHA)
            append(",\"launchScale\":").append(LAUNCH_SCALE)
            append(",\"launchLimitsDeg\":[").append(LAUNCH_LIMITS_DEG.first).append(',').append(LAUNCH_LIMITS_DEG.second)
            append("],\"bankScale\":").append(BANK_SCALE).append('}')
            append(",\"power\":{\"knots\":[").append(knots).append("]}")
            append(",\"launch\":{\"teeM\":[").append(fromM.xM).append(',').append(fromM.yM)
            append("],\"forwardHeadingDeg\":").append(headingDeg)
            append(",\"releaseHeightM\":").append(RELEASE_HEIGHT_M).append('}')
            if (wind != null) append(",\"wind\":{\"speedMps\":${wind.speedMps},\"fromDeg\":${wind.fromDeg}}")
            append('}')
        }
    }

    /** Returns true when the HTTP status [status] and the body [body] are an edge PC's health answer of version [VERSION]. */
    fun isEdgeHealth(status: Int, body: String): Boolean = try {
        status == 200 && answerJson.decodeFromString(HealthAnswer.serializer(), body)
            .let { it.apiVersion == VERSION && it.tier == EDGE_TIER }
    } catch (_: IllegalArgumentException) {
        false
    }

    /** Returns the answer with the HTTP status [status] and the body [body] to the request of the throw [throwId]. */
    fun decode(status: Int, body: String, throwId: String): Answer = try {
        if (status == 200) {
            val result = answerJson.decodeFromString(ThrowResult.serializer(), body)
            when {
                result.apiVersion != VERSION -> Answer.Unreadable("HTTP 200 with API version ${result.apiVersion}")
                result.throwId != throwId -> Answer.Unreadable("HTTP 200 for the throw ${result.throwId}")
                else -> Answer.Computed(result)
            }
        } else {
            val error = answerJson.decodeFromString(ErrorAnswer.serializer(), body).error
            Answer.Refused(status, error.kind, error.reason)
        }
    } catch (e: IllegalArgumentException) {
        Answer.Unreadable("HTTP $status: ${(e.message ?: body).take(QUOTED_CHARS)}")
    }
}

/** How the phone's peak speed becomes the disc's release speed: through the [knots] of peak and release speeds in m/s. */
enum class PowerMode(val knots: List<Pair<Double, Double>>) {
    /** The peak speed amplified through [ThrowApi.ENHANCED_KNOTS]. */
    ENHANCED(ThrowApi.ENHANCED_KNOTS),

    /** The peak speed as it is, through [ThrowApi.REALISTIC_KNOTS]. */
    REALISTIC(ThrowApi.REALISTIC_KNOTS),

    /** The peak speed amplified less, through [ThrowApi.APPROACH_KNOTS], for the short throws on a hole. */
    APPROACH(ThrowApi.APPROACH_KNOTS),
}

/** A decoded answer of the throw API. */
sealed interface Answer {
    /** The throw was computed as [result]. */
    data class Computed(val result: ThrowResult) : Answer

    /** The server refused the throw with the HTTP status [status] and the error [kind] for [reason]. */
    data class Refused(val status: Int, val kind: String, val reason: String) : Answer

    /** The answer can't be used, as [message] says. */
    data class Unreadable(val message: String) : Answer
}

/** A computed throw: the [release] of the virtual disc, its [flight] and the server's [timings]. */
@Serializable
data class ThrowResult(
    val apiVersion: Int,
    val throwId: String,
    /** Where the throw was computed, such as "edge". */
    val tier: String,
    val release: ReleaseResult,
    val flight: FlightResult,
    val timings: ServerTimings,
)

/** The release of the virtual disc. */
@Serializable
data class ReleaseResult(
    /** Where the effective release lies between the speed peak (0) and the key-up (1). */
    val alpha: Double,
    /** The phone's largest speed before the key-up in m/s. */
    val peakSpeedMps: Double,
    /** The disc's release speed in m/s. */
    val virtualSpeedMps: Double,
    /** The throw's horizontal direction against the aim in degrees, positive to the left. */
    val directionVsAimDeg: Double,
    /** The phone's angle above the horizontal at the release in degrees. */
    val launchAngleDeg: Double,
    /** The phone's tilt about the launch direction against the grip in degrees, positive with the right edge down. */
    val bankVsGripDeg: Double,
    /** The disc's launch angle in degrees, mapped from the phone's. */
    val discLaunchAngleDeg: Double,
    /** The disc's bank in degrees, mapped from the phone's. */
    val discBankDeg: Double,
    /** The disc's spin in rad/s, positive counterclockwise seen from above. */
    val spinRadS: Double,
    /** Number of accelerometer samples at the sensor's range limit before the key-up; a throw with any is clipped and takes [peakSpeedMps] from [peakTurnRadS]. */
    val clippedSamples: Int = 0,
    /** The phone's largest angular speed between the press and the key-up in rad/s. */
    val peakTurnRadS: Double = 0.0,
    /** Where the phone rested before the swing: "hold", [ThrowApi.STILL_IN_PRE_ROLL] or [ThrowApi.CALMEST]. */
    val stillWindow: String = "hold",
)

/** The flight from the release to the first ground contact; decoding fails for [samples] that are empty or out of time order. */
@Serializable
data class FlightResult(
    /** Horizontal distance from the release point to the landing in m. */
    val distanceM: Double,
    /** Time from the release to the landing in s. */
    val flightTimeS: Double,
    /** Largest height above the ground in m. */
    val maxHeightM: Double,
    /** The trajectory from the release to the landing, in time order. */
    val samples: List<FlightSample>,
    /** The wind that the disc flew in; null in calm air. */
    val wind: Wind? = null,
    /** The same throw without its wind; null in calm air. */
    val calm: CalmFlight? = null,
    /** Time in ms between two points of [calm]'s path. */
    val sampleIntervalMs: Int = 20,
) {
    init {
        require(samples.isNotEmpty()) { "the flight has no samples" }
        require(samples.zipWithNext().all { (a, b) -> a.timeS <= b.timeS }) { "the flight's sample times decrease" }
    }
}

/** A throw's flight without its wind: its distance [distanceM] in m and its path [pathM] over the ground, from the release to the landing. */
@Serializable
data class CalmFlight(val distanceM: Double, val pathM: List<GroundPoint>)

/** A point [xM], [yM] on the ground in m in the course's frame. */
@Serializable(with = GroundPointSerializer::class)
data class GroundPoint(val xM: Double, val yM: Double)

/** Reads and writes a [GroundPoint] as the JSON array [x, y]. */
object GroundPointSerializer : KSerializer<GroundPoint> {
    private val values = ListSerializer(Double.serializer())

    override val descriptor: SerialDescriptor = SerialDescriptor("GroundPoint", values.descriptor)

    override fun deserialize(decoder: Decoder): GroundPoint {
        val point = decoder.decodeSerializableValue(values)
        require(point.size == 2) { "a ground point has 2 values, not ${point.size}" }
        return GroundPoint(point[0], point[1])
    }

    override fun serialize(encoder: Encoder, value: GroundPoint) =
        encoder.encodeSerializableValue(values, listOf(value.xM, value.yM))
}

/**
 * A point of a flight: the time [timeS] in s from the release and the position [xM], [yM], [zM]
 * in m in the course's frame (x forward, y to the left, z up, the tee at the origin).
 */
@Serializable(with = FlightSampleSerializer::class)
data class FlightSample(val timeS: Double, val xM: Double, val yM: Double, val zM: Double)

/** Reads and writes a [FlightSample] as the JSON array [t, x, y, z]. */
object FlightSampleSerializer : KSerializer<FlightSample> {
    private val values = ListSerializer(Double.serializer())

    override val descriptor: SerialDescriptor = SerialDescriptor("FlightSample", values.descriptor)

    override fun deserialize(decoder: Decoder): FlightSample {
        val sample = decoder.decodeSerializableValue(values)
        require(sample.size == 4) { "a flight sample has 4 values, not ${sample.size}" }
        return FlightSample(sample[0], sample[1], sample[2], sample[3])
    }

    override fun serialize(encoder: Encoder, value: FlightSample) =
        encoder.encodeSerializableValue(values, listOf(value.timeS, value.xM, value.yM, value.zM))
}

/** The server's durations in ms on its own clock: the motion analysis, the flight, and the total from the request's whole body to the end of the flight. */
@Serializable
data class ServerTimings(val motionMs: Double, val flightMs: Double, val totalMs: Double)

/** An error answer of the throw API. */
@Serializable
private data class ErrorAnswer(val error: ErrorDetails)

/** The [kind] and the [reason] of an error answer. */
@Serializable
private data class ErrorDetails(val kind: String, val reason: String)

/** The HTTP answer to a request: its [status] code and its [body] as received. */
class HttpReply(val status: Int, val body: ByteArray)

/** Sends JSON requests over HTTP: the throws, the saves, the reads and the sign-in. */
fun interface ThrowClient {
    /**
     * Sends a request with the HTTP [method] to [url], with the JSON [body] when it isn't null and
     * [token] as its Bearer token when it isn't null, and returns the answer; throws [IOException]
     * when the connection fails or times out, and [IllegalArgumentException] when [url] is not an
     * HTTP URL.
     */
    suspend fun send(method: String, url: String, body: ByteArray?, token: String?): HttpReply

    /** Posts the JSON [body] to [url], as [send] does. */
    suspend fun post(url: String, body: ByteArray, token: String?): HttpReply = send("POST", url, body, token)
}

/** The health answer of a server: its API version and its tier. */
@Serializable
private class HealthAnswer(val apiVersion: Int, val tier: String)

/** The edge PC's [host] and [port]. */
data class EdgeAddress(val host: String, val port: Int) {
    /** URL of the throw endpoint. */
    val throwsUrl: String get() = "$baseUrl${ThrowApi.PATH}"

    /** URL of the health route. */
    val healthUrl: String get() = "$baseUrl${ThrowApi.HEALTH_PATH}"

    /** URL of the server, "http://host:port". */
    val baseUrl: String get() = "http://$host:$port"

    /** Returns the address as "host:port". */
    override fun toString() = "$host:$port"

    companion object {
        /** Port of the throw API when an address names none. */
        const val DEFAULT_PORT = 8000

        /** A host of dot-separated letters, digits and hyphens, and an optional port of 1 to 5 digits. */
        private val PATTERN = Regex("([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*)(?::([0-9]{1,5}))?")

        /**
         * Returns the address in [text], "host" or "host:port" with surrounding blanks ignored and
         * [DEFAULT_PORT] without a port; null when [text] is not one or its port is outside 1–65535.
         */
        fun parse(text: String): EdgeAddress? {
            val match = PATTERN.matchEntire(text.trim()) ?: return null
            val port = match.groupValues[2].ifEmpty { null }?.toInt() ?: DEFAULT_PORT
            return if (port in 1..65_535) EdgeAddress(match.groupValues[1], port) else null
        }
    }
}
