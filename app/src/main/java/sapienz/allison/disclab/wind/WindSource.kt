package sapienz.allison.disclab.wind

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

/** The phone's location, or why there is none. */
sealed interface Fix {
    /** The phone is at [place], found by the GPS receiver when [fromGps] and by the network otherwise. */
    class At(val place: Coordinates, val fromGps: Boolean) : Fix

    /** There is no location for [reason]. */
    data class None(val reason: NoWind) : Fix
}

/** Finds the phone's location. */
fun interface Locator {
    /** Returns the phone's location, or the reason that there is none. */
    suspend fun locate(): Fix
}

/** Longest time in ms that [gpsFirst] waits for the GPS receiver. */
const val GPS_LIMIT_MS = 10_000L

/**
 * Returns the place that [gps] finds within [GPS_LIMIT_MS], or else the one that [network] finds,
 * which is looked for at the same time. Each returns null when it finds none.
 */
suspend fun gpsFirst(gps: suspend () -> Coordinates?, network: suspend () -> Coordinates?): Fix = coroutineScope {
    val fallback = async { network() }
    val place = withTimeoutOrNull(GPS_LIMIT_MS) { gps() }
    if (place != null) {
        fallback.cancel()
        Fix.At(place, fromGps = true)
    } else {
        fallback.await()?.let { Fix.At(it, fromGps = false) } ?: Fix.None(NoWind.NO_FIX)
    }
}

/** The current wind where the phone is, or why there is none. */
sealed interface WindResult {
    /** The current wind is [wind], at a place that the GPS receiver found when [fromGps]. */
    data class Found(val wind: Wind, val fromGps: Boolean = false) : WindResult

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
            when (val fix = locator.locate()) {
                is Fix.None -> WindResult.None(fix.reason)
                is Fix.At -> {
                    late = NoWind.TIMEOUT
                    windAt(fix)
                }
            }
        } ?: WindResult.None(late)
    }

    /** Asks for the current wind at the place of [fix]. */
    private suspend fun windAt(fix: Fix.At): WindResult = try {
        val reply = client.send("GET", OpenMeteo.url(fix.place), body = null, token = null)
        OpenMeteo.wind(reply.status, reply.body.decodeToString())?.let { WindResult.Found(it, fix.fromGps) } ?: WindResult.None(NoWind.BAD_ANSWER)
    } catch (_: IOException) {
        WindResult.None(NoWind.NO_NETWORK)
    }

    companion object {
        /** Time in ms that the location and the request have together. */
        const val TIME_LIMIT_MS = 15_000L
    }
}
