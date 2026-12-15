package sapienz.allison.disclab.wind

import kotlinx.coroutines.withTimeoutOrNull
import sapienz.allison.disclab.network.ThrowClient
import java.io.IOException

/** A place on the earth in degrees; it has no text form, so it can't end up in a message or a log. */
class Coordinates(val latitude: Double, val longitude: Double)

/** Why the session has no wind. */
enum class NoWind {
    /** The player refused the location permission. */
    REFUSED,

    /** The phone's location is switched off. */
    LOCATION_OFF,

    /** The phone found no location, or none in time. */
    NO_FIX,

    /** Open-Meteo can't be reached. */
    NO_NETWORK,

    /** Open-Meteo didn't answer in time. */
    TIMEOUT,

    /** Open-Meteo's answer holds no usable wind. */
    BAD_ANSWER,
}

/** The phone's approximate location, or why there is none. */
sealed interface Fix {
    /** The phone is at [place]. */
    class At(val place: Coordinates) : Fix

    /** There is no location for [reason]. */
    data class None(val reason: NoWind) : Fix
}

/** Finds the phone's approximate location. */
fun interface Locator {
    /** Returns the phone's approximate location, or the reason that there is none. */
    suspend fun approximate(): Fix
}

/** The current wind where the phone is, or why there is none. */
sealed interface WindResult {
    /** The current wind is [wind]. */
    data class Found(val wind: Wind) : WindResult

    /** There is no wind for [reason]. */
    data class None(val reason: NoWind) : WindResult
}

/** Finds the current wind where the phone is. */
fun interface WindSource {
    /** Returns the current wind where the phone is, or the reason that there is none. */
    suspend fun current(): WindResult
}

/**
 * [WindSource] that asks Open-Meteo through [client] for the wind at [locator]'s place. The location
 * and the request have [TIME_LIMIT_MS] together, and a later answer is dropped.
 */
class OpenMeteoWindSource(private val locator: Locator, private val client: ThrowClient) : WindSource {
    override suspend fun current(): WindResult {
        var late = NoWind.NO_FIX
        return withTimeoutOrNull(TIME_LIMIT_MS) {
            when (val fix = locator.approximate()) {
                is Fix.None -> WindResult.None(fix.reason)
                is Fix.At -> {
                    late = NoWind.TIMEOUT
                    windAt(fix.place)
                }
            }
        } ?: WindResult.None(late)
    }

    /** Asks for the current wind at [place]. */
    private suspend fun windAt(place: Coordinates): WindResult = try {
        val reply = client.send("GET", OpenMeteo.url(place), body = null, token = null)
        OpenMeteo.wind(reply.status, reply.body.decodeToString())?.let { WindResult.Found(it) } ?: WindResult.None(NoWind.BAD_ANSWER)
    } catch (_: IOException) {
        WindResult.None(NoWind.NO_NETWORK)
    }

    companion object {
        /** Time in ms that the location and the request have together. */
        const val TIME_LIMIT_MS = 5_000L
    }
}
