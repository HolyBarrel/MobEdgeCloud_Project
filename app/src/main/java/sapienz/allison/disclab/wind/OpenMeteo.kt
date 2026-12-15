package sapienz.allison.disclab.wind

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.roundToInt

/** Open-Meteo's forecast API: the URL of the current wind at a place and the decoding of its answer. */
object OpenMeteo {
    /** The strongest wind in m/s that the throw API takes. */
    const val MAX_SPEED_MPS = 50.0

    private val json = Json { ignoreUnknownKeys = true }

    /** Returns the URL that asks for the current wind 10 m above the ground at [place], whose coordinates are rounded to 0.01 degrees. */
    fun url(place: Coordinates): String = "https://api.open-meteo.com/v1/forecast" +
        "?latitude=${rounded(place.latitude)}&longitude=${rounded(place.longitude)}" +
        "&current=wind_speed_10m,wind_direction_10m&wind_speed_unit=ms"

    /**
     * Returns the wind of the answer with the HTTP status [status] and the body [body], or null
     * unless it holds a speed in m/s from 0 to [MAX_SPEED_MPS] and the direction the wind comes from
     * in degrees from 0 to 360, with 360 taken as 0.
     */
    fun wind(status: Int, body: String): Wind? {
        if (status != 200) return null
        val current = try {
            json.decodeFromString(Answer.serializer(), body).current
        } catch (_: IllegalArgumentException) {
            return null
        }
        // A comparison with NaN is false, so it fails both ranges.
        if (current.speedMps !in 0.0..MAX_SPEED_MPS || current.fromDeg !in 0.0..360.0) return null
        return Wind(current.speedMps, if (current.fromDeg == 360.0) 0.0 else current.fromDeg)
    }

    /** Returns [degrees] with two decimals and a decimal point. */
    private fun rounded(degrees: Double) = String.format(Locale.ROOT, "%.2f", (degrees * 100).roundToInt() / 100.0)

    /** The answer's current weather. */
    @Serializable
    private class Answer(val current: Current)

    /** The wind 10 m above the ground. */
    @Serializable
    private class Current(
        @SerialName("wind_speed_10m") val speedMps: Double,
        @SerialName("wind_direction_10m") val fromDeg: Double,
    )
}
