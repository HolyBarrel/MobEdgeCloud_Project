package sapienz.allison.disclab.wind

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Returns true when the app may read the phone's location, at least the approximate one. */
fun Context.mayLocate(): Boolean = holds(Manifest.permission.ACCESS_COARSE_LOCATION)

/** Returns true when the app may read the phone's precise location, which the GPS receiver needs. */
fun Context.mayUseGps(): Boolean = holds(Manifest.permission.ACCESS_FINE_LOCATION)

/** Returns true when the app holds [permission]. */
private fun Context.holds(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/**
 * [Locator] on Android's location service in [context]: the GPS receiver first, when the app may read
 * the precise location, and the network otherwise, as [gpsFirst] chooses. Cancelling the calling
 * coroutine cancels the requests.
 */
class AndroidLocator(private val context: Context) : Locator {
    override suspend fun locate(): Fix {
        if (!context.mayLocate()) return Fix.None(NoWind.REFUSED)
        val manager = context.getSystemService(LocationManager::class.java) ?: return Fix.None(NoWind.NO_FIX)
        if (!LocationManagerCompat.isLocationEnabled(manager)) return Fix.None(NoWind.LOCATION_OFF)
        val gps = if (context.mayUseGps()) listOf(LocationManager.GPS_PROVIDER) else emptyList()
        return try {
            gpsFirst(gps = { place(manager, gps) }, network = { place(manager, networkProviders()) })
        } catch (_: SecurityException) {
            // The permission was withdrawn after the check.
            Fix.None(NoWind.REFUSED)
        }
    }

    /**
     * Returns the newest location of [providers] that is at most [MAX_AGE_MS] old, or else a new one
     * from the first of them that finds it; null when none does or all are off.
     */
    // The permission is checked before the location service is asked.
    @SuppressLint("MissingPermission")
    private suspend fun place(manager: LocationManager, providers: List<String>): Coordinates? {
        val enabled = providers.filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        val recent = enabled.mapNotNull(manager::getLastKnownLocation).minByOrNull(::ageMs)?.takeIf { ageMs(it) <= MAX_AGE_MS }
        val location = recent ?: enabled.firstNotNullOfOrNull { request(manager, it) }
        return location?.let { Coordinates(it.latitude, it.longitude) }
    }

    /** Returns the providers besides the GPS receiver, which the approximate permission allows, the preferred first. */
    private fun networkProviders(): List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
    } else {
        listOf(LocationManager.NETWORK_PROVIDER)
    }

    /** Asks [provider] for the phone's current location; null when it finds none. */
    @SuppressLint("MissingPermission")
    private suspend fun request(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                if (continuation.isActive) continuation.resume(it)
            }
        }

    /** Returns the time in ms since [location] was found, on the phone's monotonic clock. */
    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    private companion object {
        /** Largest age in ms of a location that is used without asking for a new one. */
        const val MAX_AGE_MS = 15 * 60_000L
    }
}
